using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Authorization;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Services;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/admin/places")]
[Authorize(Policy = AdminRequirement.PolicyName)]
[ResponseCache(Location = ResponseCacheLocation.None, NoStore = true)]
public sealed class AdminPlacesController(AdminPlaceService adminPlaces) : ControllerBase
{
    /// <summary>Liệt kê và lọc danh mục địa điểm quản trị, bao gồm cả địa điểm đang ẩn.</summary>
    [HttpGet]
    [ProducesResponseType(typeof(AdminPlacePageResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<AdminPlacePageResponse>> GetPlaces(
        [FromQuery] AdminPlaceListRequest request,
        CancellationToken cancellationToken)
    {
        var result = await adminPlaces.GetPlacesAsync(request, cancellationToken);
        return Ok(result);
    }

    /// <summary>Lấy chi tiết một địa điểm theo mã, kể cả khi địa điểm đang ẩn.</summary>
    [HttpGet("{id}")]
    [ProducesResponseType(typeof(AdminPlaceResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<AdminPlaceResponse>> GetById(
        string id,
        CancellationToken cancellationToken)
    {
        var place = await adminPlaces.GetByIdAsync(id, cancellationToken);
        return Ok(place);
    }

    /// <summary>Tạo mới một địa điểm đã xác minh trong danh mục.</summary>
    [HttpPost]
    [ProducesResponseType(typeof(AdminPlaceResponse), StatusCodes.Status201Created)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminPlaceResponse>> Create(
        [FromBody] CreateAdminPlaceRequest request,
        CancellationToken cancellationToken)
    {
        var created = await adminPlaces.CreateAsync(request, cancellationToken);
        return CreatedAtAction(nameof(GetById), new { id = created.Id }, created);
    }

    /// <summary>Cập nhật thông tin địa điểm theo cơ chế kiểm soát đồng thời lạc quan.</summary>
    [HttpPut("{id}")]
    [ProducesResponseType(typeof(AdminPlaceResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminPlaceResponse>> Update(
        string id,
        [FromBody] UpdateAdminPlaceRequest request,
        CancellationToken cancellationToken)
    {
        var updated = await adminPlaces.UpdateAsync(id, request, cancellationToken);
        return Ok(updated);
    }

    /// <summary>Ẩn hoặc khôi phục hiển thị địa điểm mà không xóa cứng khỏi cơ sở dữ liệu.</summary>
    [HttpPut("{id}/visibility")]
    [ProducesResponseType(typeof(AdminPlaceResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminPlaceResponse>> SetVisibility(
        string id,
        [FromBody] SetAdminPlaceVisibilityRequest request,
        CancellationToken cancellationToken)
    {
        var updated = await adminPlaces.SetVisibilityAsync(id, request, cancellationToken);
        return Ok(updated);
    }
}
