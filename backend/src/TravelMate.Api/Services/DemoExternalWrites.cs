using FirebaseAdmin.Auth;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

// A Demo host does not construct the Firebase Admin SDK client or discover ADC.
internal sealed class DemoDisabledFirebaseProvisioner : IFirebaseUserProvisioner
{
    private static AppServiceException Disabled() => new(StatusCodes.Status503ServiceUnavailable,
        "Không thể tạo hoặc xóa tài khoản Firebase", "Chế độ TravelMate Demo không thay đổi tài khoản Firebase.");

    public Task CreateAsync(UserRecordArgs args, CancellationToken cancellationToken) =>
        Task.FromException(Disabled());

    public Task DeleteCreatedAsync(string uid, CancellationToken cancellationToken) =>
        Task.FromException(Disabled());
}

// All Cloudinary mutations are disabled independently of configuration and authorization.
internal sealed class DemoDisabledCloudinaryService : ICloudinaryService
{
    private static AppServiceException Disabled() => new(StatusCodes.Status503ServiceUnavailable,
        "Không thể tải lên hoặc xóa ảnh", "Chế độ TravelMate Demo không thay đổi ảnh trên Cloudinary.");

    public Task<MediaUploadResponse> UploadImageAsync(IFormFile file, string ownerUid, string folder,
        CancellationToken cancellationToken = default) => Task.FromException<MediaUploadResponse>(Disabled());

    public Task<bool> DeleteImageAsync(string publicId, CancellationToken cancellationToken = default) =>
        Task.FromException<bool>(Disabled());

    // Best-effort cleanup must not turn a successful SQL update into an error.
    public Task DeleteOwnedImagesByUrlAsync(string ownerUid, IEnumerable<string?> imageUrls,
        string? requiredFolder = null, CancellationToken cancellationToken = default) => Task.CompletedTask;

    public Task DeleteOwnedPublicIdsAsync(string ownerUid, IEnumerable<string> publicIds,
        CancellationToken cancellationToken = default) => Task.CompletedTask;
}
