using TravelMate.Api.DTOs.Media;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Tải ảnh lên Cloudinary và trả về đường dẫn HTTPS.</summary>
public interface ICloudinaryService
{
    Task<MediaUploadResponse> UploadImageAsync(
        IFormFile file,
        string ownerUid,
        string folder,
        CancellationToken cancellationToken = default);

    Task<bool> DeleteImageAsync(string publicId, CancellationToken cancellationToken = default);
}
