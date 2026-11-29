using CloudinaryDotNet;
using CloudinaryDotNet.Actions;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Tải và xóa ảnh thực tế trên Cloudinary.</summary>
public sealed class CloudinaryService(IConfiguration configuration) : ICloudinaryService
{
    private const long MaxFileSizeBytes = 10 * 1024 * 1024; // 10 MB

    private static readonly HashSet<string> AllowedExtensions =
        new(StringComparer.OrdinalIgnoreCase) { ".jpg", ".jpeg", ".png", ".webp" };

    public static readonly IReadOnlySet<string> AllowedFolders =
        new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "trips", "stops", "journals", "avatars" };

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
        var prefix           = configuration["Cloudinary:FolderPrefix"]?.Trim().Trim('/');
        var rootFolder       = string.IsNullOrWhiteSpace(prefix) ? "travelmate" : prefix;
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
        var result     = await cloudinary.DestroyAsync(new DeletionParams(publicId.Trim()));
        if (result.Error is not null)
        {
            throw new AppServiceException(
                StatusCodes.Status502BadGateway,
                "Lỗi xóa ảnh trên Cloudinary",
                result.Error.Message ?? "Không thể xóa ảnh trên Cloudinary.");
        }

        return string.Equals(result.Result, "ok", StringComparison.OrdinalIgnoreCase);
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
        return new Cloudinary(account) { Api = { Secure = true } };
    }
}
