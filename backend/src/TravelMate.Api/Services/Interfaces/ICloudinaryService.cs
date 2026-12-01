using TravelMate.Api.DTOs.Media;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Dịch vụ tải lên và xóa ảnh trên Cloudinary.</summary>
public interface ICloudinaryService
{
    Task<MediaUploadResponse> UploadImageAsync(
        IFormFile file,
        string ownerUid,
        string folder,
        CancellationToken cancellationToken = default);

    Task<bool> DeleteImageAsync(string publicId, CancellationToken cancellationToken = default);

    Task DeleteOwnedImagesByUrlAsync(
        string ownerUid,
        IEnumerable<string?> imageUrls,
        string? requiredFolder = null,
        CancellationToken cancellationToken = default);

    Task DeleteOwnedPublicIdsAsync(
        string ownerUid,
        IEnumerable<string> publicIds,
        CancellationToken cancellationToken = default);
}
