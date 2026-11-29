using System.Text.Json.Serialization;

namespace TravelMate.Api.DTOs.Auth;

/// <summary>Yêu cầu đồng bộ tài khoản từ Firebase ID token hiện tại; AvatarUrl cũ bị bỏ qua.</summary>
public sealed record LoginRequest(string? Name = null, string? AvatarUrl = null);

/// <summary>Yêu cầu cập nhật hồ sơ của người dùng hiện tại.</summary>
public sealed class UpdateProfileRequest
{
    private readonly string? _avatarUrl;
    private readonly bool _hasAvatarUrl;

    public string Name { get; init; } = string.Empty;
    public string? Location { get; init; }

    /// <summary>Bỏ qua để giữ ảnh hiện tại; truyền null để xóa.</summary>
    public string? AvatarUrl
    {
        get => _avatarUrl;
        init
        {
            _avatarUrl = value;
            _hasAvatarUrl = true;
        }
    }

    [JsonIgnore]
    public bool HasAvatarUrl => _hasAvatarUrl;
}

/// <summary>Thông tin người dùng trả về cho client.</summary>
public sealed record UserResponse(
    string Uid,
    string Email,
    string Name,
    string Role,
    string? Location,
    string? AvatarUrl,
    bool IsLocked
);
