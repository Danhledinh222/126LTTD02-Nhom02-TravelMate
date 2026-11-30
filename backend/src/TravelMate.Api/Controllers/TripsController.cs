using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Trips;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/[controller]")]
[Authorize]
public sealed class TripsController(ITripService tripService) : ControllerBase
{
    /// <summary>Lấy danh sách tóm tắt chuyến đi của người dùng hiện tại.</summary>
    [HttpGet]
    [ProducesResponseType(typeof(List<TripSummaryResponse>), StatusCodes.Status200OK)]
    public async Task<ActionResult<List<TripSummaryResponse>>> GetAll(CancellationToken cancellationToken)
    {
        var uid   = User.GetRequiredUid();
        var trips = await tripService.GetAllAsync(uid, cancellationToken);
        return Ok(trips);
    }

    /// <summary>Lấy chi tiết một chuyến đi (bao gồm điểm dừng và chi tiêu).</summary>
    [HttpGet("{id:guid}")]
    [ProducesResponseType(typeof(TripResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<TripResponse>> GetById(Guid id, CancellationToken cancellationToken)
    {
        var uid  = User.GetRequiredUid();
        var trip = await tripService.GetByIdAsync(uid, id, cancellationToken);
        return Ok(trip);
    }

    /// <summary>Tạo chuyến đi mới.</summary>
    [HttpPost]
    [ProducesResponseType(typeof(TripResponse), StatusCodes.Status201Created)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public async Task<ActionResult<TripResponse>> Create(
        [FromBody] UpsertTripRequest request,
        CancellationToken cancellationToken)
    {
        var uid  = User.GetRequiredUid();
        var trip = await tripService.CreateAsync(uid, request, cancellationToken);
        return CreatedAtAction(nameof(GetById), new { id = trip.Id }, trip);
    }

    /// <summary>Cập nhật toàn bộ nội dung chuyến đi (full replace).</summary>
    /// <remarks>Với điểm dừng giữ cùng ID, bỏ qua cả latitude và longitude để giữ tọa độ dự kiến;
    /// gửi cả hai dưới dạng null để xóa. Điểm dừng bị bỏ khỏi danh sách vẫn bị xóa.</remarks>
    [HttpPut("{id:guid}")]
    [ProducesResponseType(typeof(TripResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<TripResponse>> Update(
        Guid id,
        [FromBody] UpsertTripRequest request,
        CancellationToken cancellationToken)
    {
        var uid  = User.GetRequiredUid();
        var trip = await tripService.UpdateAsync(uid, id, request, cancellationToken);
        return Ok(trip);
    }

    /// <summary>Xóa chuyến đi.</summary>
    [HttpDelete("{id:guid}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<IActionResult> Delete(Guid id, CancellationToken cancellationToken)
    {
        var uid = User.GetRequiredUid();
        await tripService.DeleteAsync(uid, id, cancellationToken);
        return NoContent();
    }
}
