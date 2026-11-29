using Microsoft.AspNetCore.Http;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Tests.Fakes;

internal sealed class FakeCloudinaryService : ICloudinaryService
{
    public sealed record DeleteBatchCall(string OwnerUid, IReadOnlyList<string> PublicIds, bool WasTokenCancelled);

    public List<DeleteBatchCall> DeleteBatchCalls { get; } = [];
    public List<string> DeletedPublicIds { get; } = [];
    public Exception? ExceptionToThrow { get; set; }

    public Task<MediaUploadResponse> UploadImageAsync(
        IFormFile file,
        string ownerUid,
        string folder,
        CancellationToken cancellationToken = default) =>
        throw new NotSupportedException("Upload is not used in unit tests.");

    public Task<bool> DeleteImageAsync(string publicId, CancellationToken cancellationToken = default)
    {
        if (ExceptionToThrow is not null)
            throw ExceptionToThrow;

        DeletedPublicIds.Add(publicId);
        return Task.FromResult(true);
    }

    public Task DeleteOwnedImagesByUrlAsync(
        string ownerUid,
        IEnumerable<string?> imageUrls,
        string? requiredFolder = null,
        CancellationToken cancellationToken = default) =>
        throw new NotSupportedException("Use IMediaCleanupService in tests.");

    public Task DeleteOwnedPublicIdsAsync(
        string ownerUid,
        IEnumerable<string> publicIds,
        CancellationToken cancellationToken = default)
    {
        if (ExceptionToThrow is not null)
            throw ExceptionToThrow;

        var ids = publicIds.Distinct(StringComparer.Ordinal).ToList();
        DeleteBatchCalls.Add(new DeleteBatchCall(ownerUid, ids, cancellationToken.IsCancellationRequested));
        DeletedPublicIds.AddRange(ids);
        return Task.CompletedTask;
    }
}
