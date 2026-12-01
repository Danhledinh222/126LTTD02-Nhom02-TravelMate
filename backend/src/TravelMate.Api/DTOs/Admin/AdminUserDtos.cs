namespace TravelMate.Api.DTOs.Admin;

/// <summary>Thông tin tài khoản mới do quản trị viên tạo.</summary>
public sealed class CreateAdminUserRequest
{
    public string? Email { get; init; }
    public string? Password { get; init; }
    public string? Name { get; init; }
    public string? Role { get; init; }
}

public sealed record CreateAdminUserResponse(string Uid, string Email, string Name, string Role);
