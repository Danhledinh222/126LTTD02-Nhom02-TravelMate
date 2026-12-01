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
public sealed class AdminUsersController(AdminUserService users) : ControllerBase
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
}
