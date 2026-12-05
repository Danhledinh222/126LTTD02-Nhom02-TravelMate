using CloudinaryDotNet;
using CloudinaryDotNet.Actions;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Helpers;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Tải và xóa ảnh thực tế trên Cloudinary.</summary>
public sealed class CloudinaryService(
    IConfiguration configuration,
    ILogger<CloudinaryService> logger) : ICloudinaryService
{
    private const long MaxFileSizeBytes = 10 * 1024 * 1024; // 10 MB

    private static readonly HashSet<string> AllowedExtensions =
        new(StringComparer.OrdinalIgnoreCase) { ".jpg", ".jpeg", ".png", ".webp" };

    public static readonly IReadOnlySet<string> AllowedFolders =
        new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "trips", "stops", "journals", "avatars", CloudinaryAssetHelper.PlacesFolder };

    public async Task<MediaUploadResponse> UploadImageAsync(
        IFormFile file,
        string ownerUid,
        string folder,
        CancellationToken cancellationToken = default)
    {
        if (file is null || file.Length == 0)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Thiếu tệp", "Vui lòng chọn một ảnh để tải lên.");

        if (file.Length > MaxFileSizeBytes)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Ảnh quá lớn", "Kích thước ảnh tối đa là 10 MB.");

        var ext = Path.GetExtension(file.FileName);
        if (string.IsNullOrWhiteSpace(ext) || !AllowedExtensions.Contains(ext))
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Định dạng không hỗ trợ", "Chỉ hỗ trợ ảnh .jpg, .jpeg, .png hoặc .webp.");

        await using var stream = file.OpenReadStream();
        if (!await HasValidImageSignatureAsync(stream, ext, cancellationToken))
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Tệp ảnh không hợp lệ", "Nội dung tệp không khớp định dạng ảnh JPEG, PNG hoặc WebP.");

        var normalizedFolder = AllowedFolders.Contains(folder) ? folder.ToLowerInvariant() : "trips";
        var rootFolder       = CloudinaryAssetHelper.GetRootFolder(configuration);
        var targetFolder     = $"{rootFolder}/{normalizedFolder}/{ownerUid}";

        var cloudinary = CreateClient();

        var uploadParams = new ImageUploadParams
        {
            File           = new FileDescription(file.FileName, stream),
            Folder         = targetFolder,
            UseFilename    = false,
            UniqueFilename = true,
            Overwrite      = false
        };

        var result = await cloudinary.UploadAsync(uploadParams, cancellationToken);
        if (result.Error is not null || result.SecureUrl is null)
        {
            throw new AppServiceException(
                StatusCodes.Status502BadGateway,
                "Lỗi tải ảnh lên Cloudinary",
                result.Error?.Message ?? "Không nhận được URL trả về từ Cloudinary.");
        }

        return new MediaUploadResponse(
            Url: result.SecureUrl.ToString(),
            PublicId: result.PublicId,
            Width: result.Width,
            Height: result.Height,
            Format: result.Format ?? ext.TrimStart('.'),
            Bytes: result.Bytes
        );
    }

    public async Task<bool> DeleteImageAsync(string publicId, CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(publicId))
            return false;

        cancellationToken.ThrowIfCancellationRequested();
        var cloudinary = CreateClient();
        var result     = await cloudinary.DestroyAsync(new DeletionParams(publicId.Trim()) { Invalidate = true });
        if (result.Error is not null)
        {
            throw new AppServiceException(
                StatusCodes.Status502BadGateway,
                "Lỗi xóa ảnh trên Cloudinary",
                result.Error.Message ?? "Không thể xóa ảnh trên Cloudinary.");
        }

        return string.Equals(result.Result, "ok", StringComparison.OrdinalIgnoreCase);
    }

    public Task DeleteOwnedImagesByUrlAsync(
        string ownerUid,
        IEnumerable<string?> imageUrls,
        string? requiredFolder = null,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(ownerUid) || imageUrls is null)
            return Task.CompletedTask;

        var publicIds = imageUrls
            .Select(url => CloudinaryAssetHelper.TryGetOwnedPublicId(url, configuration, ownerUid, requiredFolder))
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => id!)
            .Distinct(StringComparer.Ordinal)
            .ToList();

        return DeleteOwnedPublicIdsAsync(ownerUid, publicIds, cancellationToken);
    }

    public async Task DeleteOwnedPublicIdsAsync(
        string ownerUid,
        IEnumerable<string> publicIds,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(ownerUid) || publicIds is null)
            return;

        var rootFolder = CloudinaryAssetHelper.GetRootFolder(configuration);
        var ownedIds = publicIds
            .Where(id => CloudinaryAssetHelper.IsOwnedPublicId(id, rootFolder, ownerUid))
            .Distinct(StringComparer.Ordinal)
            .ToList();

        if (ownedIds.Count == 0)
            return;

        Cloudinary cloudinary;
        try
        {
            cloudinary = CreateClient();
        }
        catch (AppServiceException ex) when (ex.StatusCode == StatusCodes.Status503ServiceUnavailable)
        {
            logger.LogWarning("Bỏ qua xóa {Count} ảnh Cloudinary vì chưa cấu hình thông tin kết nối Cloudinary.", ownedIds.Count);
            return;
        }

        foreach (var publicId in ownedIds)
        {
            if (cancellationToken.IsCancellationRequested)
            {
                logger.LogWarning("Dừng dọn ảnh Cloudinary cho {Uid} do hết thời gian chờ nội bộ.", ownerUid);
                break;
            }

            try
            {
                var result = await cloudinary.DestroyAsync(new DeletionParams(publicId) { Invalidate = true });
                if (result.Error is not null)
                {
                    logger.LogWarning(
                        "Không thể xóa ảnh Cloudinary {PublicId} của {Uid}: {Error}",
                        publicId, ownerUid, result.Error.Message);
                }
                else if (string.Equals(result.Result, "not found", StringComparison.OrdinalIgnoreCase))
                {
                    logger.LogDebug("Ảnh Cloudinary {PublicId} của {Uid} không còn tồn tại khi dọn dẹp.", publicId, ownerUid);
                }
                else
                {
                    logger.LogInformation("Đã dọn ảnh Cloudinary {PublicId} của {Uid}: {Result}", publicId, ownerUid, result.Result);
                }
            }
            catch (OperationCanceledException ex)
            {
                logger.LogWarning(ex, "Tác vụ dọn ảnh Cloudinary {PublicId} của {Uid} bị hủy bởi timeout nội bộ.", publicId, ownerUid);
                break;
            }
            catch (Exception ex)
            {
                logger.LogWarning(ex, "Lỗi khi dọn ảnh Cloudinary {PublicId} của {Uid}", publicId, ownerUid);
            }
        }
    }

    private static async Task<bool> HasValidImageSignatureAsync(
        Stream stream,
        string ext,
        CancellationToken cancellationToken)
    {
        if (!stream.CanSeek)
            return false;

        var header = new byte[12];
        var read   = await stream.ReadAsync(header.AsMemory(0, header.Length), cancellationToken);
        stream.Position = 0;

        return ext.ToLowerInvariant() switch
        {
            ".jpg" or ".jpeg" => read >= 3 && header[0] == 0xFF && header[1] == 0xD8 && header[2] == 0xFF,
            ".png" => read >= 8
                      && header[0] == 0x89 && header[1] == 0x50 && header[2] == 0x4E && header[3] == 0x47
                      && header[4] == 0x0D && header[5] == 0x0A && header[6] == 0x1A && header[7] == 0x0A,
            ".webp" => read >= 12
                       && header[0] == (byte)'R' && header[1] == (byte)'I' && header[2] == (byte)'F' && header[3] == (byte)'F'
                       && header[8] == (byte)'W' && header[9] == (byte)'E' && header[10] == (byte)'B' && header[11] == (byte)'P',
            _ => false
        };
    }

    private Cloudinary CreateClient()
    {
        var cloudName = configuration["Cloudinary:CloudName"]?.Trim();
        var apiKey    = configuration["Cloudinary:ApiKey"]?.Trim();
        var apiSecret = configuration["Cloudinary:ApiSecret"]?.Trim();

        if (string.IsNullOrWhiteSpace(cloudName) ||
            string.IsNullOrWhiteSpace(apiKey) ||
            string.IsNullOrWhiteSpace(apiSecret))
        {
            throw new AppServiceException(
                StatusCodes.Status503ServiceUnavailable,
                "Chưa cấu hình Cloudinary",
                "Thiếu Cloudinary:CloudName, ApiKey hoặc ApiSecret trong cấu hình cục bộ.");
        }

        var account = new Account(cloudName, apiKey, apiSecret);
        return new Cloudinary(account)
        {
            Api =
            {
                Secure = true,
                Timeout = 10_000
            }
        };
    }
}
