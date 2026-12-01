using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using TravelMate.Api.DTOs.Planner;
using TravelMate.Api.Services;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/planner")]
[AllowAnonymous]
public sealed class PlannerController(PlannerService planner) : ControllerBase
{
    /// <summary>Đề xuất lịch trình từ các địa điểm đã xác minh. Không tạo hoặc lưu chuyến đi.</summary>
    [HttpPost("generate")]
    [EnableRateLimiting(PlannerService.RatePolicy)]
    [RequestSizeLimit(4096)]
    [Consumes("application/json")]
    [ProducesResponseType(typeof(PlannerResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status422UnprocessableEntity)]
    [ProducesResponseType(StatusCodes.Status429TooManyRequests)]
    [ProducesResponseType(StatusCodes.Status502BadGateway)]
    [ProducesResponseType(StatusCodes.Status503ServiceUnavailable)]
    [ProducesResponseType(StatusCodes.Status504GatewayTimeout)]
    public async Task<ActionResult<PlannerResponse>> Generate([FromBody] GeneratePlanRequest request,
        CancellationToken cancellationToken) => Ok(await planner.GenerateAsync(request, cancellationToken));
}
