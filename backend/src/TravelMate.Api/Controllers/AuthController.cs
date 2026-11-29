using System.Security.Claims;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.Mvc.ModelBinding;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/[controller]")]
[Authorize]
public sealed class AuthController(IAuthService authService) : ControllerBase
{
    /// <summary>Đồng bộ hoặc tạo mới tài khoản trên SQL Server từ Firebase ID token hiện tại.</summary>
    [HttpPost("login")]
    [ProducesResponseType(typeof(UserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<UserResponse>> LoginOrRegister(
        [FromBody(EmptyBodyBehavior = EmptyBodyBehavior.Allow)] LoginRequest? request,
        CancellationToken cancellationToken)
    {
        var uid        = User.GetRequiredUid();
        var email      = User.GetEmail();
        var name       = User.GetDisplayName();
        var pictureUrl = User.FindFirstValue("picture");

        var user = await authService.SyncCurrentUserAsync(uid, email, name, pictureUrl, request, cancellationToken);
        return Ok(user);
    }

    /// <summary>Lấy thông tin tài khoản hiện tại.</summary>
    [HttpGet("me")]
    [ProducesResponseType(typeof(UserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<UserResponse>> Me(CancellationToken cancellationToken)
    {
        var uid  = User.GetRequiredUid();
        var user = await authService.GetMeAsync(uid, cancellationToken);
        return Ok(user);
    }

    /// <summary>Cập nhật tên hiển thị và ảnh đại diện của tài khoản hiện tại.</summary>
    [HttpPut("me")]
    [ProducesResponseType(typeof(UserResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<UserResponse>> UpdateMe(
        [FromBody] UpdateProfileRequest request,
        CancellationToken cancellationToken)
    {
        var uid  = User.GetRequiredUid();
        var user = await authService.UpdateProfileAsync(uid, request, cancellationToken);
        return Ok(user);
    }
}
