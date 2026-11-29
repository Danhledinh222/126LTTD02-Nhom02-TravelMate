using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/[controller]")]
[Authorize]
public sealed class MediaController(
    ICloudinaryService cloudinaryService,
    IConfiguration configuration) : ControllerBase
{
    /// <summary>Tải ảnh chuyến đi/điểm dừng lên Cloudinary và trả về URL công khai.</summary>
    [HttpPost("images")]
    [Consumes("multipart/form-data")]
    [ProducesResponseType(typeof(MediaUploadResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status502BadGateway)]
    [ProducesResponseType(StatusCodes.Status503ServiceUnavailable)]
    public async Task<ActionResult<MediaUploadResponse>> UploadImage(
        IFormFile file,
        [FromQuery] string folder = "trips",
        CancellationToken cancellationToken = default)
    {
        var uid    = User.GetRequiredUid();
        var result = await cloudinaryService.UploadImageAsync(file, uid, folder, cancellationToken);
        return Ok(result);
    }

    /// <summary>Xóa ảnh trên Cloudinary thuộc tài khoản hiện tại.</summary>
    [HttpDelete("images")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<IActionResult> DeleteImage(
        [FromQuery] string publicId,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(publicId))
            return BadRequest(new { error = "Thiếu publicId." });

        var uid        = User.GetRequiredUid();
        var prefix     = configuration["Cloudinary:FolderPrefix"]?.Trim().Trim('/');
        var rootFolder = string.IsNullOrWhiteSpace(prefix) ? "travelmate" : prefix;
        var trimmedId  = publicId.Trim();

        if (!IsOwnedPublicId(trimmedId, rootFolder, uid))
            return Forbid();

        var deleted = await cloudinaryService.DeleteImageAsync(trimmedId, cancellationToken);
        return deleted ? NoContent() : NotFound(new { error = "Không tìm thấy ảnh trên Cloudinary." });
    }

    private static bool IsOwnedPublicId(string publicId, string rootFolder, string uid)
    {
        if (publicId.Contains('\\') || publicId.Contains('?') || publicId.Contains('#'))
            return false;

        var rootSegments = rootFolder.Split('/', StringSplitOptions.RemoveEmptyEntries);
        var segments     = publicId.Split('/', StringSplitOptions.None);
        if (segments.Length < rootSegments.Length + 3)
            return false;

        if (segments.Any(s => string.IsNullOrWhiteSpace(s) || s is "." or ".."))
            return false;

        for (var i = 0; i < rootSegments.Length; i++)
        {
            if (!string.Equals(segments[i], rootSegments[i], StringComparison.Ordinal))
                return false;
        }

        var folderSegment = segments[rootSegments.Length];
        if (!CloudinaryService.AllowedFolders.Contains(folderSegment) ||
            !string.Equals(folderSegment, folderSegment.ToLowerInvariant(), StringComparison.Ordinal))
        {
            return false;
        }

        return string.Equals(segments[rootSegments.Length + 1], uid, StringComparison.Ordinal);
    }
}
