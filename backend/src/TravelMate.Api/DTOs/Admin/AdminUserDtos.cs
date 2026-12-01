using System.ComponentModel.DataAnnotations;
using TravelMate.Api.DTOs.Places;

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

public sealed class AdminUserListRequest
{
    [StringLength(256)]
    public string? Q { get; init; }

    [StringLength(16)]
    public string? Role { get; init; }

    [StringLength(16)]
    public string? Status { get; init; }

    [Range(1, PlacePageRequest.MaxPage)]
    public int? Page { get; init; }

    [Range(1, PlacePageRequest.MaxPageSize)]
    public int? PageSize { get; init; }
}

public sealed class UpdateAdminUserProfileRequest
{
    public string? Name { get; init; }
    public string? Location { get; init; }

    [Required]
    public string? Version { get; init; }
}

public sealed class UpdateAdminUserRoleRequest
{
    [Required]
    public string? Role { get; init; }

    public bool? ConfirmAdmin { get; init; }

    [Required]
    public string? Version { get; init; }
}

public sealed class UpdateAdminUserStatusRequest
{
    [Required]
    public string? Status { get; init; }

    [Required]
    public string? Version { get; init; }
}

public sealed record AdminManagedUserResponse(
    string Uid,
    string Email,
    string Name,
    string? Location,
    string Role,
    string Status,
    string Version);

public sealed record AdminManagedUserPageResponse(
    IReadOnlyList<AdminManagedUserResponse> Items,
    int Page,
    int PageSize,
    bool HasMore);
