namespace TravelMate.Api.Services.Interfaces;

public enum ManualMediaDeleteResult
{
    Deleted,
    NotFound,
    StillReferenced
}

/// <summary>Dọn dẹp có điều kiện các ảnh Cloudinary không còn được tham chiếu sau khi SQL Server đã lưu thành công.</summary>
public interface IMediaCleanupService
{
    Task CleanupUnreferencedAssetsAsync(
        string ownerUid,
        IEnumerable<string?> candidateUrls,
        string? requiredFolder = null);

    Task<T> ExecuteWithAssetLocksAsync<T>(
        IEnumerable<string?> candidateUrls,
        Func<Task<T>> action,
        CancellationToken cancellationToken = default);

    Task<ManualMediaDeleteResult> DeleteOwnedAssetIfUnreferencedAsync(
        string ownerUid,
        string publicId,
        CancellationToken cancellationToken = default);
}
