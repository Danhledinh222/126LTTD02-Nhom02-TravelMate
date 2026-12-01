using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Authorization;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/admin/overview")]
[Authorize(Policy = AdminRequirement.PolicyName)]
[ResponseCache(Location = ResponseCacheLocation.None, NoStore = true)]
public sealed class AdminOverviewController(IAdminOverviewService adminOverviewService) : ControllerBase
{
    /// <summary>Lấy số liệu tổng quan thực tế cho bảng điều khiển quản trị.</summary>
    [HttpGet]
    [ProducesResponseType(typeof(AdminOverviewResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<AdminOverviewResponse>> GetOverview(CancellationToken cancellationToken)
    {
        var overview = await adminOverviewService.GetOverviewAsync(cancellationToken);
        return Ok(overview);
    }
}
