using System.ComponentModel.DataAnnotations;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Explore;
using TravelMate.Api.Services;

namespace TravelMate.Api.Controllers;

[ApiController]
[AllowAnonymous]
[Route("api/explore")]
public sealed class ExploreController(TravelMateDbContext db) : ControllerBase
{
    /// <summary>Bộ sưu tập, điểm nổi bật và trải nghiệm biên tập từ danh mục công khai.</summary>
    [HttpGet("editorial")]
    [ProducesResponseType(typeof(ExploreEditorialResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public Task<ExploreEditorialResponse> GetEditorial(
        [FromQuery, StringLength(100)] string? regionId,
        [FromQuery, StringLength(64)] string? category,
        CancellationToken cancellationToken) =>
        ExploreEditorial.LoadAsync(db, regionId, category, cancellationToken);

    /// <summary>Lịch trình biên tập theo tâm trạng, với các điểm dừng còn công khai theo thứ tự.</summary>
    [HttpGet("editorial/moods/{mood}")]
    [ProducesResponseType(typeof(ExploreMoodResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<ExploreMoodResponse>> GetMood(string mood, CancellationToken cancellationToken)
    {
        var result = await ExploreEditorial.LoadMoodAsync(db, mood, cancellationToken);
        return result is null ? NotFound() : Ok(result);
    }
}
