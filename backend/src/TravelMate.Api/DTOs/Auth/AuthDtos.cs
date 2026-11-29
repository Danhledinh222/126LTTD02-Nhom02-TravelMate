namespace TravelMate.Api.DTOs.Auth;

/// <summary>Yêu cầu đồng bộ tài khoản từ Firebase ID token hiện tại.</summary>
public sealed record LoginRequest(string? Name = null, string? AvatarUrl = null);

/// <summary>Thông tin người dùng trả về cho client.</summary>
public sealed record UserResponse(
    string Uid,
    string Email,
    string Name,
    string Role,
    string? AvatarUrl,
    bool IsLocked
);
