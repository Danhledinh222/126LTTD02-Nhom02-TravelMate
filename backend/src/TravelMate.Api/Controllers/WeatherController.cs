using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.DTOs.Weather;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/[controller]")]
[AllowAnonymous]
public sealed class WeatherController(IWeatherService weatherService) : ControllerBase
{
    /// <summary>Lấy thời tiết hiện tại qua máy chủ theo mã địa điểm danh mục hoặc tọa độ trong JSON body.</summary>
    [HttpPost("current")]
    [ProducesResponseType(typeof(CurrentWeatherResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status502BadGateway)]
    [ProducesResponseType(StatusCodes.Status503ServiceUnavailable)]
    [ProducesResponseType(StatusCodes.Status504GatewayTimeout)]
    public async Task<ActionResult<CurrentWeatherResponse>> GetCurrent(
        [FromBody] WeatherLookupRequest request,
        CancellationToken cancellationToken)
    {
        var result = await weatherService.GetCurrentAsync(request, cancellationToken);
        return Ok(result);
    }

    /// <summary>Lấy dự báo thời tiết 5 ngày (mốc 3 giờ) qua máy chủ theo mã địa điểm danh mục hoặc tọa độ trong JSON body.</summary>
    [HttpPost("forecast")]
    [ProducesResponseType(typeof(ForecastWeatherResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status502BadGateway)]
    [ProducesResponseType(StatusCodes.Status503ServiceUnavailable)]
    [ProducesResponseType(StatusCodes.Status504GatewayTimeout)]
    public async Task<ActionResult<ForecastWeatherResponse>> GetForecast(
        [FromBody] WeatherLookupRequest request,
        CancellationToken cancellationToken)
    {
        var result = await weatherService.GetForecastAsync(request, cancellationToken);
        return Ok(result);
    }
}
