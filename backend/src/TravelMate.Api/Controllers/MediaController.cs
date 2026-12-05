using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Helpers;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/[controller]")]
[Authorize]
public sealed class MediaController(
    ICloudinaryService cloudinaryService,
    IMediaCleanupService mediaCleanupService,
    IConfiguration configuration) : ControllerBase
{
    /// <summary>Tải ảnh chuyến đi/điểm dừng lên Cloudinary và trả về URL công khai.</summary>
    [HttpPost("images")]
    [Consumes("multipart/form-data")]
    [ProducesResponseType(typeof(MediaUploadResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status502BadGateway)]
    [ProducesResponseType(StatusCodes.Status503ServiceUnavailable)]
    public async Task<ActionResult<MediaUploadResponse>> UploadImage(
        IFormFile file,
        [FromQuery] string folder = "trips",
        CancellationToken cancellationToken = default)
    {
        if (string.Equals(folder?.Trim(), CloudinaryAssetHelper.PlacesFolder, StringComparison.OrdinalIgnoreCase))
            return Forbid();

        var uid    = User.GetRequiredUid();
        var result = await cloudinaryService.UploadImageAsync(file, uid, folder ?? "trips", cancellationToken);
        return Ok(result);
    }

    /// <summary>Xóa ảnh trên Cloudinary thuộc tài khoản hiện tại nếu không còn được tham chiếu.</summary>
    [HttpDelete("images")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<IActionResult> DeleteImage(
        [FromQuery] string publicId,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(publicId))
            return BadRequest(new { error = "Thiếu publicId." });

        var uid        = User.GetRequiredUid();
        var rootFolder = CloudinaryAssetHelper.GetRootFolder(configuration);
        var trimmedId  = publicId.Trim();

        if (!CloudinaryAssetHelper.IsOwnedPublicId(trimmedId, rootFolder, uid)
            || CloudinaryAssetHelper.IsOwnedPublicId(trimmedId, rootFolder, uid, CloudinaryAssetHelper.PlacesFolder))
            return Forbid();

        var result = await mediaCleanupService.DeleteOwnedAssetIfUnreferencedAsync(uid, trimmedId, cancellationToken);
        return result switch
        {
            ManualMediaDeleteResult.Deleted         => NoContent(),
            ManualMediaDeleteResult.StillReferenced => Conflict(new { error = "Ảnh đang được sử dụng và không thể xóa." }),
            _                                       => NotFound(new { error = "Không tìm thấy ảnh trên Cloudinary." })
        };
    }
}
