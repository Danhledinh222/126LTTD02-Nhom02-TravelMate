using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Authorization;
using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.DTOs.Media;
using TravelMate.Api.Helpers;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/admin/places")]
[Authorize(Policy = AdminRequirement.PolicyName)]
[ResponseCache(Location = ResponseCacheLocation.None, NoStore = true)]
public sealed class AdminPlacesController(
    AdminPlaceService adminPlaces,
    ICloudinaryService cloudinaryService,
    IMediaCleanupService mediaCleanupService,
    IConfiguration configuration) : ControllerBase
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

    /// <summary>Tải ảnh địa điểm quản trị lên Cloudinary (thư mục places) và trả về URL công khai.</summary>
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
        CancellationToken cancellationToken = default)
    {
        var uid = User.GetRequiredUid();
        var result = await cloudinaryService.UploadImageAsync(
            file,
            uid,
            CloudinaryAssetHelper.PlacesFolder,
            cancellationToken);
        return Ok(result);
    }

    /// <summary>Xóa ảnh địa điểm trên Cloudinary thuộc quản trị viên hiện tại nếu không còn được tham chiếu.</summary>
    [HttpDelete("images")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<IActionResult> DeleteImage(
        [FromQuery] string publicId,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(publicId))
            return BadRequest(new { error = "Thiếu publicId." });

        var uid = User.GetRequiredUid();
        var rootFolder = CloudinaryAssetHelper.GetRootFolder(configuration);
        var trimmedId = publicId.Trim();

        if (!CloudinaryAssetHelper.IsOwnedPublicId(trimmedId, rootFolder, uid, CloudinaryAssetHelper.PlacesFolder))
            return Forbid();

        var result = await mediaCleanupService.DeleteOwnedAssetIfUnreferencedAsync(uid, trimmedId, cancellationToken);
        return result switch
        {
            ManualMediaDeleteResult.Deleted         => NoContent(),
            ManualMediaDeleteResult.StillReferenced => Conflict(new { error = "Ảnh đang được sử dụng và không thể xóa." }),
            _                                       => NotFound(new { error = "Không tìm thấy ảnh trên Cloudinary." })
        };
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
        var created = await adminPlaces.CreateAsync(User.GetRequiredUid(), request, cancellationToken);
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
        var updated = await adminPlaces.UpdateAsync(User.GetRequiredUid(), id, request, cancellationToken);
        return Ok(updated);
    }

    /// <summary>Chọn hoặc bỏ đề xuất Trang chủ mà không thay đổi hiển thị công khai.</summary>
    [HttpPut("{id}/home-featured")]
    [ProducesResponseType(typeof(AdminPlaceResponse), StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status401Unauthorized)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<AdminPlaceResponse>> SetHomeFeatured(
        string id, [FromBody] SetAdminPlaceHomeFeaturedRequest request, CancellationToken cancellationToken) =>
        Ok(await adminPlaces.SetHomeFeaturedAsync(id, request, cancellationToken));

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
