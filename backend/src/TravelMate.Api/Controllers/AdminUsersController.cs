using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Authorization;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Services;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/admin/users")]
[Authorize(Policy = AdminRequirement.PolicyName)]
[ResponseCache(Location = ResponseCacheLocation.None, NoStore = true)]
[ProducesResponseType(StatusCodes.Status400BadRequest)]
[ProducesResponseType(StatusCodes.Status401Unauthorized)]
[ProducesResponseType(StatusCodes.Status403Forbidden)]
public sealed class AdminUsersController(AdminUserService users, AdminUserManagementService accounts) : ControllerBase
{
    /// <summary>Tạo tài khoản Firebase và hồ sơ SQL mới. Không sửa tài khoản hiện có.</summary>
    [HttpPost]
    [ProducesResponseType(typeof(CreateAdminUserResponse), StatusCodes.Status201Created)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    [ProducesResponseType(StatusCodes.Status503ServiceUnavailable)]
    public async Task<ActionResult<CreateAdminUserResponse>> Create(
        [FromBody] CreateAdminUserRequest request, CancellationToken cancellationToken)
    {
        var account = await users.CreateAsync(User.GetRequiredUid(), request, cancellationToken);
        return StatusCode(StatusCodes.Status201Created, account);
    }

    /// <summary>Liệt kê và lọc tài khoản người dùng trong SQL (bao gồm tài khoản đã xóa mềm khi status=all).</summary>
    [HttpGet]
    [ProducesResponseType(typeof(AdminManagedUserPageResponse), StatusCodes.Status200OK)]
    public async Task<ActionResult<AdminManagedUserPageResponse>> List(
        [FromQuery] AdminUserListRequest request, CancellationToken cancellationToken) =>
        Ok(await accounts.ListAsync(request, cancellationToken));

    /// <summary>Lấy thông tin quản trị của một tài khoản theo UID chính xác.</summary>
    [HttpGet("{uid}")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public Task<ActionResult<AdminManagedUserResponse>> GetByUid(string uid, CancellationToken cancellationToken) =>
        GetByExactUid(uid, cancellationToken);

    /// <summary>Lấy thông tin quản trị theo query UID chính xác (hỗ trợ UID chứa dấu gạch chéo hoặc dấu chấm).</summary>
    [HttpGet("by-uid/exact")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<AdminManagedUserResponse>> GetByExactUid(
        [FromQuery] string uid, CancellationToken cancellationToken) =>
        Ok(await accounts.GetByUidAsync(uid, cancellationToken));

    /// <summary>Cập nhật hồ sơ SQL (tên, địa điểm) của người dùng; không thay đổi Firebase.</summary>
    [HttpPut("{uid}")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public Task<ActionResult<AdminManagedUserResponse>> UpdateProfile(
        string uid, [FromBody] UpdateAdminUserProfileRequest request, CancellationToken cancellationToken) =>
        UpdateProfileByExactUid(uid, request, cancellationToken);

    /// <summary>Cập nhật hồ sơ SQL theo query UID chính xác.</summary>
    [HttpPut("by-uid/exact")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminManagedUserResponse>> UpdateProfileByExactUid(
        [FromQuery] string uid, [FromBody] UpdateAdminUserProfileRequest request, CancellationToken cancellationToken) =>
        Ok(await accounts.UpdateProfileAsync(User.GetRequiredUid(), uid, request, cancellationToken));

    /// <summary>Cập nhật vai trò người dùng (user hoặc admin với confirmAdmin=true).</summary>
    [HttpPut("{uid}/role")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public Task<ActionResult<AdminManagedUserResponse>> UpdateRole(
        string uid, [FromBody] UpdateAdminUserRoleRequest request, CancellationToken cancellationToken) =>
        UpdateRoleByExactUid(uid, request, cancellationToken);

    /// <summary>Cập nhật vai trò theo query UID chính xác.</summary>
    [HttpPut("by-uid/exact/role")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminManagedUserResponse>> UpdateRoleByExactUid(
        [FromQuery] string uid, [FromBody] UpdateAdminUserRoleRequest request, CancellationToken cancellationToken) =>
        Ok(await accounts.UpdateRoleAsync(User.GetRequiredUid(), uid, request, cancellationToken));

    /// <summary>Cập nhật trạng thái active, locked hoặc deleted (khôi phục deleted chỉ về locked).</summary>
    [HttpPut("{uid}/status")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public Task<ActionResult<AdminManagedUserResponse>> UpdateStatus(
        string uid, [FromBody] UpdateAdminUserStatusRequest request, CancellationToken cancellationToken) =>
        UpdateStatusByExactUid(uid, request, cancellationToken);

    /// <summary>Cập nhật trạng thái theo query UID chính xác.</summary>
    [HttpPut("by-uid/exact/status")]
    [ProducesResponseType(typeof(AdminManagedUserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminManagedUserResponse>> UpdateStatusByExactUid(
        [FromQuery] string uid, [FromBody] UpdateAdminUserStatusRequest request, CancellationToken cancellationToken) =>
        Ok(await accounts.UpdateStatusAsync(User.GetRequiredUid(), uid, request, cancellationToken));
}
