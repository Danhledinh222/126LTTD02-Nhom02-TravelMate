using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Entities;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

/// <summary>Nghiệp vụ quản trị danh mục địa điểm công khai trên SQL Server.</summary>
public sealed class AdminPlaceService(TravelMateDbContext db)
{
    public async Task<AdminPlacePageResponse> GetPlacesAsync(
        AdminPlaceListRequest request,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(request);

        var (page, pageSize) = PlaceService.ValidatePagination(request.Page, request.PageSize);
        var query = db.Places.AsNoTracking();

        if (!string.IsNullOrWhiteSpace(request.Visibility))
        {
            query = request.Visibility.Trim() switch
            {
                "all" => query,
                "active" => query.Where(p => !p.IsHidden),
                "hidden" => query.Where(p => p.IsHidden),
                _ => throw AdminPlaceRequestValidator.Invalid("Bộ lọc trạng thái chỉ chấp nhận all, active hoặc hidden.")
            };
        }

        query = PlaceService.ApplyListFilters(query, request);

        var rows = await query
            .OrderBy(p => p.Name)
            .ThenBy(p => p.Id)
            .Skip((page - 1) * pageSize)
            .Take(pageSize + 1)
            .ToListAsync(cancellationToken);

        var hasMore = rows.Count > pageSize;
        var items = (hasMore ? rows.GetRange(0, pageSize) : rows)
            .Select(ToResponse)
            .ToList();

        return new AdminPlacePageResponse(items, page, pageSize, hasMore);
    }

    public async Task<AdminPlaceResponse> GetByIdAsync(string id, CancellationToken cancellationToken = default)
    {
        var placeId = ValidateRouteId(id);
        var place = await db.Places
            .AsNoTracking()
            .FirstOrDefaultAsync(p => p.Id == placeId, cancellationToken)
            ?? throw NotFound();

        return ToResponse(place);
    }

    public async Task<AdminPlaceResponse> CreateAsync(
        CreateAdminPlaceRequest request,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(request);

        var id = AdminPlaceRequestValidator.GetCreateId(request.Id);
        var input = AdminPlaceRequestValidator.ValidateFields(request);

        if (await db.Places.AsNoTracking().AnyAsync(p => p.Id == id, cancellationToken))
            throw PlaceIdConflict();

        var place = new Place
        {
            Id = id,
            Name = input.Name,
            Description = input.Description,
            Category = input.Category,
            RegionId = input.RegionId,
            RegionName = input.RegionName,
            CountryCode = input.CountryCode,
            Latitude = input.Latitude,
            Longitude = input.Longitude,
            SourceUrl = input.SourceUrl,
            VerifiedOn = input.VerifiedOn,
            ImageUrl = input.ImageUrl,
            ImageSourceUrl = input.ImageSourceUrl,
            ImageCredit = input.ImageCredit,
            ImageLicense = input.ImageLicense,
            IsAdminManaged = true,
            IsHidden = false,
            UpdatedAt = DateTime.UtcNow
        };

        db.Places.Add(place);
        try
        {
            await db.SaveChangesAsync(cancellationToken);
        }
        catch (DbUpdateException)
        {
            if (await db.Places.AsNoTracking().AnyAsync(p => p.Id == id, CancellationToken.None))
                throw PlaceIdConflict();
            throw;
        }

        return ToResponse(place);
    }

    public async Task<AdminPlaceResponse> UpdateAsync(
        string id,
        UpdateAdminPlaceRequest request,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(request);

        var place = await GetForWriteAsync(id, request.Version, cancellationToken);
        var input = AdminPlaceRequestValidator.ValidateFields(request);

        place.Name = input.Name;
        place.Description = input.Description;
        place.Category = input.Category;
        place.RegionId = input.RegionId;
        place.RegionName = input.RegionName;
        place.CountryCode = input.CountryCode;
        place.Latitude = input.Latitude;
        place.Longitude = input.Longitude;
        place.SourceUrl = input.SourceUrl;
        place.VerifiedOn = input.VerifiedOn;
        place.ImageUrl = input.ImageUrl;
        place.ImageSourceUrl = input.ImageSourceUrl;
        place.ImageCredit = input.ImageCredit;
        place.ImageLicense = input.ImageLicense;
        place.IsAdminManaged = true;
        place.UpdatedAt = NextUpdatedAt(place.UpdatedAt);

        await SaveWithConcurrencyCheckAsync(place.Id, cancellationToken);
        return ToResponse(place);
    }

    public async Task<AdminPlaceResponse> SetVisibilityAsync(
        string id,
        SetAdminPlaceVisibilityRequest request,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(request);

        var place = await GetForWriteAsync(id, request.Version, cancellationToken);
        place.IsHidden = request.IsHidden ?? throw AdminPlaceRequestValidator.Invalid("Trường isHidden là bắt buộc.");
        place.UpdatedAt = NextUpdatedAt(place.UpdatedAt);

        await SaveWithConcurrencyCheckAsync(place.Id, cancellationToken);
        return ToResponse(place);
    }

    private async Task<Place> GetForWriteAsync(string id, string? rawVersion, CancellationToken cancellationToken)
    {
        var placeId = ValidateRouteId(id);
        var version = ValidateVersion(rawVersion);
        var place = await db.Places.FirstOrDefaultAsync(p => p.Id == placeId, cancellationToken)
            ?? throw NotFound();
        if (!string.Equals(FormatVersion(place.UpdatedAt), version, StringComparison.Ordinal))
            throw PlaceVersionConflict();
        return place;
    }

    private async Task SaveWithConcurrencyCheckAsync(string placeId, CancellationToken cancellationToken)
    {
        try
        {
            await db.SaveChangesAsync(cancellationToken);
        }
        catch (DbUpdateConcurrencyException)
        {
            if (!await db.Places.AsNoTracking().AnyAsync(p => p.Id == placeId, CancellationToken.None))
                throw NotFound();
            throw PlaceVersionConflict();
        }
    }

    private static string ValidateRouteId(string? id)
    {
        var trimmed = id?.Trim();
        if (string.IsNullOrEmpty(trimmed) || trimmed.Length > 120)
            throw AdminPlaceRequestValidator.Invalid("Mã địa điểm không hợp lệ.");
        return trimmed;
    }

    private static string ValidateVersion(string? version)
    {
        if (string.IsNullOrWhiteSpace(version))
            throw AdminPlaceRequestValidator.Invalid("Phiên bản địa điểm (version) là bắt buộc.");
        return version;
    }

    private static DateTime NextUpdatedAt(DateTime previous)
    {
        var previousUtc = DateTime.SpecifyKind(previous, DateTimeKind.Utc);
        var now = DateTime.UtcNow;
        return now > previousUtc ? now : previousUtc.AddTicks(1);
    }

    private static string FormatVersion(DateTime updatedAt) =>
        DateTime.SpecifyKind(updatedAt, DateTimeKind.Utc).ToString("O");

    private static AdminPlaceResponse ToResponse(Place place) => new(
        place.Id,
        place.Name,
        place.Description,
        place.Category,
        place.RegionId,
        place.RegionName,
        place.CountryCode,
        place.Latitude,
        place.Longitude,
        place.SourceUrl,
        place.VerifiedOn,
        place.ImageUrl,
        place.ImageSourceUrl,
        place.ImageCredit,
        place.ImageLicense,
        place.IsHidden,
        FormatVersion(place.UpdatedAt));

    private static AppServiceException NotFound() =>
        new(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy địa điểm.");

    private static AppServiceException PlaceIdConflict() =>
        new(
            StatusCodes.Status409Conflict,
            "Mã địa điểm đã tồn tại",
            "Địa điểm với mã này đã tồn tại trong danh mục.",
            new Dictionary<string, object?> { ["code"] = "place_id_conflict" });

    private static AppServiceException PlaceVersionConflict() =>
        new(
            StatusCodes.Status409Conflict,
            "Xung đột phiên bản địa điểm",
            "Địa điểm đã được cập nhật bởi thao tác khác. Vui lòng tải lại trước khi lưu.",
            new Dictionary<string, object?> { ["code"] = "place_version_conflict" });
}
