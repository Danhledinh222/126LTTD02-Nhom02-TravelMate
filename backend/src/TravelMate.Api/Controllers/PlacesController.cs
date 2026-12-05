using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.DTOs.Places;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/[controller]")]
[AllowAnonymous]
public sealed class PlacesController(IPlaceService placeService) : ControllerBase
{
    /// <summary>Tìm kiếm và lọc danh mục địa điểm công khai theo khu vực, danh mục hoặc từ khóa.</summary>
    [HttpGet]
    [ProducesResponseType(typeof(PlacePageResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public async Task<ActionResult<PlacePageResponse>> GetPlaces(
        [FromQuery] DiscoveryPlaceListRequest request,
        CancellationToken cancellationToken)
    {
        var result = await placeService.GetPlacesAsync(request, cancellationToken);
        return Ok(result);
    }

    /// <summary>Lấy danh sách khu vực có địa điểm trong danh mục công khai.</summary>
    [HttpGet("regions")]
    [ProducesResponseType(typeof(IReadOnlyList<PlaceRegionResponse>), StatusCodes.Status200OK)]
    public async Task<ActionResult<IReadOnlyList<PlaceRegionResponse>>> GetRegions(
        CancellationToken cancellationToken)
    {
        var regions = await placeService.GetRegionsAsync(cancellationToken);
        return Ok(regions);
    }

    [HttpGet("{id}/related")]
    public async Task<ActionResult<PlacePageResponse>> GetRelated(string id, CancellationToken ct) =>
        Ok(await placeService.GetRelatedAsync(id, ct));

    /// <summary>Lấy chi tiết một địa điểm công khai theo mã.</summary>
    [HttpGet("{id}")]
    [ProducesResponseType(typeof(PlaceResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<PlaceResponse>> GetById(
        string id,
        CancellationToken cancellationToken)
    {
        var place = await placeService.GetByIdAsync(id, cancellationToken);
        return Ok(place);
    }

    /// <summary>Tìm địa điểm gần tọa độ truyền trong JSON body; không ghi log hay lưu tọa độ truy vấn.</summary>
    [HttpPost("nearby")]
    [ProducesResponseType(typeof(PlacePageResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public async Task<ActionResult<PlacePageResponse>> GetNearby(
        [FromBody] NearbyPlacesRequest request,
        CancellationToken cancellationToken)
    {
        var result = await placeService.GetNearbyAsync(request, cancellationToken);
        return Ok(result);
    }
}
