using TravelMate.Api.DTOs.Auth;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Nghiệp vụ xác thực và đồng bộ hồ sơ người dùng.</summary>
public interface IAuthService
{
    Task<UserResponse> SyncCurrentUserAsync(
        string uid,
        string email,
        string displayName,
        string? pictureUrl,
        LoginRequest? request,
        CancellationToken cancellationToken = default);

    Task<UserResponse> GetMeAsync(string uid, CancellationToken cancellationToken = default);

    Task<UserResponse> UpdateProfileAsync(string uid, UpdateProfileRequest request, CancellationToken cancellationToken = default);
}
