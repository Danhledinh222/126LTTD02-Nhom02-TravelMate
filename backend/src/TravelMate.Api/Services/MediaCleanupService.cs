using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Data;
using TravelMate.Api.Helpers;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>
/// Kiểm tra tham chiếu ảnh trên toàn bộ Users/Trips/TripStops/Places sau khi SQL đã lưu
/// và dọn best-effort các ảnh Cloudinary thuộc quyền sở hữu của người dùng không còn được sử dụng.
/// </summary>
public sealed class MediaCleanupService(
    TravelMateDbContext db,
    ICloudinaryService cloudinaryService,
    IConfiguration configuration,
    ILogger<MediaCleanupService> logger) : IMediaCleanupService
{
    private static readonly TimeSpan CleanupTimeout = TimeSpan.FromSeconds(15);
    private static readonly SemaphoreSlim[] AssetStripes =
        Enumerable.Range(0, 64).Select(_ => new SemaphoreSlim(1, 1)).ToArray();

    public async Task CleanupUnreferencedAssetsAsync(
        string ownerUid,
        IEnumerable<string?> candidateUrls,
        string? requiredFolder = null)
    {
        if (string.IsNullOrWhiteSpace(ownerUid) || candidateUrls is null)
            return;

        var candidateIds = candidateUrls
            .Select(url => CloudinaryAssetHelper.TryGetOwnedPublicId(url, configuration, ownerUid, requiredFolder))
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => id!)
            .Distinct(StringComparer.Ordinal)
            .ToList();

        if (candidateIds.Count == 0)
            return;

        try
        {
            // Tách khỏi CancellationToken của HTTP request để client ngắt kết nối sau SQL không làm dở việc dọn ảnh.
            using var cleanupCts = new CancellationTokenSource(CleanupTimeout);
            var ct = cleanupCts.Token;

            await ExecuteWithPublicIdLocksAsync(candidateIds, async () =>
            {
                var stillReferencedIds = await GetReferencedPublicIdsForOwnerAsync(ownerUid, ct);

                var unreferencedIds = candidateIds
                    .Where(id => !stillReferencedIds.Contains(id))
                    .ToList();

                if (unreferencedIds.Count == 0)
                {
                    logger.LogDebug(
                        "Bỏ qua dọn {Count} ảnh Cloudinary của {Uid} vì vẫn còn tham chiếu trong dữ liệu.",
                        candidateIds.Count, ownerUid);
                    return 0;
                }

                await cloudinaryService.DeleteOwnedPublicIdsAsync(ownerUid, unreferencedIds, ct);
                return 0;
            }, ct);
        }
        catch (Exception ex)
        {
            logger.LogWarning(ex, "Không thể hoàn tất dọn ảnh Cloudinary sau khi cập nhật SQL cho {Uid}.", ownerUid);
        }
    }

    public Task<T> ExecuteWithAssetLocksAsync<T>(
        IEnumerable<string?> candidateUrls,
        Func<Task<T>> action,
        CancellationToken cancellationToken = default)
    {
        if (candidateUrls is null)
            return action();

        var publicIds = candidateUrls
            .Select(url => CloudinaryAssetHelper.TryGetReferencedPublicId(url, configuration))
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => id!)
            .Distinct(StringComparer.Ordinal)
            .ToList();

        return publicIds.Count == 0
            ? action()
            : ExecuteWithPublicIdLocksAsync(publicIds, action, cancellationToken);
    }

    public async Task<ManualMediaDeleteResult> DeleteOwnedAssetIfUnreferencedAsync(
        string ownerUid,
        string publicId,
        CancellationToken cancellationToken = default)
    {
        var rootFolder = CloudinaryAssetHelper.GetRootFolder(configuration);
        if (!CloudinaryAssetHelper.IsOwnedPublicId(publicId, rootFolder, ownerUid))
            throw new InvalidOperationException("PublicId does not belong to the specified owner.");

        return await ExecuteWithPublicIdLocksAsync([publicId], async () =>
        {
            var stillReferencedIds = await GetReferencedPublicIdsForOwnerAsync(ownerUid, cancellationToken);
            if (stillReferencedIds.Contains(publicId))
                return ManualMediaDeleteResult.StillReferenced;

            var deleted = await cloudinaryService.DeleteImageAsync(publicId, cancellationToken);
            return deleted ? ManualMediaDeleteResult.Deleted : ManualMediaDeleteResult.NotFound;
        }, cancellationToken);
    }

    private async Task<HashSet<string>> GetReferencedPublicIdsForOwnerAsync(string ownerUid, CancellationToken ct)
    {
        var referencedUrls = new List<string>();

        // The parser recognizes percent-encoded delivery paths too. Do not filter
        // those out before parsing just because the raw URL lacks the owner UID.
        referencedUrls.AddRange(await db.Users
            .AsNoTracking()
            .Where(u => u.AvatarUrl != null && (u.AvatarUrl.Contains(ownerUid) || u.AvatarUrl.Contains("%")))
            .Select(u => u.AvatarUrl!)
            .ToListAsync(ct));

        referencedUrls.AddRange(await db.Trips
            .AsNoTracking()
            .Where(t => t.CoverImageUrl != null && (t.CoverImageUrl.Contains(ownerUid) || t.CoverImageUrl.Contains("%")))
            .Select(t => t.CoverImageUrl!)
            .ToListAsync(ct));

        referencedUrls.AddRange(await db.TripStops
            .AsNoTracking()
            .Where(s => s.ImageUrl != null && (s.ImageUrl.Contains(ownerUid) || s.ImageUrl.Contains("%")))
            .Select(s => s.ImageUrl!)
            .ToListAsync(ct));

        referencedUrls.AddRange(await db.Places
            .AsNoTracking()
            .Where(p => p.ImageUrl != null && (p.ImageUrl.Contains(ownerUid) || p.ImageUrl.Contains("%")))
            .Select(p => p.ImageUrl!)
            .ToListAsync(ct));

        return referencedUrls
            .Select(url => CloudinaryAssetHelper.TryGetReferencedPublicId(url, configuration))
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => id!)
            .ToHashSet(StringComparer.Ordinal);
    }

    private static async Task<T> ExecuteWithPublicIdLocksAsync<T>(
        IEnumerable<string> publicIds,
        Func<Task<T>> action,
        CancellationToken cancellationToken)
    {
        var stripeIndices = publicIds
            .Select(id => (int)((uint)StringComparer.Ordinal.GetHashCode(id) % (uint)AssetStripes.Length))
            .Distinct()
            .OrderBy(index => index)
            .ToList();

        var acquired = new List<SemaphoreSlim>(stripeIndices.Count);
        try
        {
            foreach (var index in stripeIndices)
            {
                var gate = AssetStripes[index];
                await gate.WaitAsync(cancellationToken);
                acquired.Add(gate);
            }

            return await action();
        }
        finally
        {
            for (var i = acquired.Count - 1; i >= 0; i--)
                acquired[i].Release();
        }
    }
}
