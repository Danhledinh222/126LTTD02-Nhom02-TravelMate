using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Places;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Nghiệp vụ truy vấn danh mục địa điểm công khai trên SQL Server.</summary>
public sealed class PlaceService(TravelMateDbContext db) : IPlaceService
{
    private const double EarthRadiusKm = 6371.0088;
    private const double RadiansPerDegree = Math.PI / 180.0;

    public async Task<PlacePageResponse> GetPlacesAsync(
        DiscoveryPlaceListRequest request,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(request);

        var (page, pageSize) = ValidatePagination(request.Page, request.PageSize);
        var sort = request.Sort?.Trim().ToLowerInvariant();
        if (string.IsNullOrEmpty(sort)) sort = DiscoveryPlaceListRequest.NameSort;
        if (sort is not (DiscoveryPlaceListRequest.NameSort or DiscoveryPlaceListRequest.RatingSort))
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Thứ tự phải là name hoặc rating.");
        if (request.MinStars is < 1 or > 5)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Số sao tối thiểu phải nằm trong khoảng từ 1 đến 5.");

        var query = ApplyListFilters(db.ActivePlaces.AsNoTracking().Include(p => p.CategoryEntry), request);
        if (request.HomeFeaturedOnly)
            query = query.Where(p => p.IsHomeFeatured);
        var ordered = request.MinStars.HasValue || sort == DiscoveryPlaceListRequest.RatingSort
            ? ApplyRatingCriteria(query, request.MinStars, sort == DiscoveryPlaceListRequest.RatingSort)
            : query.OrderBy(p => p.Name).ThenBy(p => p.Id);
        var rows = await ordered
            .Skip((page - 1) * pageSize)
            .Take(pageSize + 1)
            .Select(p => ToResponse(p, null))
            .ToListAsync(cancellationToken);

        var hasMore = rows.Count > pageSize;
        var items = hasMore ? rows.GetRange(0, pageSize) : rows;
        return new PlacePageResponse(items, page, pageSize, hasMore);
    }

    private IQueryable<Place> ApplyRatingCriteria(IQueryable<Place> query, int? minStars, bool highestFirst)
    {
        var published = db.PublishedReviews(); // Same visibility as the public feed, including moderation.
        // Nullable double keeps SQL AVG fractional and leaves places with no public reviews unrated.
        var rated = query.Select(p => new
        {
            Place = p,
            Average = published.Where(r => r.PlaceId == p.Id)
                .Average(r => (double?)r.Stars)
        });
        if (minStars is int minimum)
            rated = rated.Where(x => x.Average >= minimum);

        // SQL Server and SQLite both put NULL last for descending averages. Name and Id break ties.
        var ordered = highestFirst
            ? rated.OrderByDescending(x => x.Average).ThenBy(x => x.Place.Name)
            : rated.OrderBy(x => x.Place.Name);
        return ordered.ThenBy(x => x.Place.Id).Select(x => x.Place);
    }

    internal static IQueryable<Place> ApplyListFilters(IQueryable<Place> query, PlaceListRequest request)
    {
        var regionId = NormalizeOptionalFilter(request.RegionId, 100, "Mã khu vực");
        var category = NormalizeOptionalFilter(request.Category, 64, "Mã danh mục");
        var rawQuery = NormalizeOptionalFilter(request.Q, 120, "Từ khóa tìm kiếm");

        if (regionId is not null)
        {
            var normalizedRegionId = regionId.ToLowerInvariant();
            query = query.Where(p => p.RegionId.ToLower() == normalizedRegionId);
        }

        if (category is not null)
        {
            var normalizedCategory = category.ToLowerInvariant();
            query = query.Where(p => p.Category.ToLower() == normalizedCategory);
        }

        if (rawQuery is not null)
        {
            var normalizedQuery = PlaceSearchText.Normalize(rawQuery);
            if (normalizedQuery.Length > 0)
            {
                query = query.Where(p =>
                    p.NormalizedName.Contains(normalizedQuery) ||
                    p.NormalizedRegionName.Contains(normalizedQuery) ||
                    p.NormalizedDescription.Contains(normalizedQuery));
            }
        }

        return query;
    }

    public async Task<PlaceResponse> GetByIdAsync(string id, CancellationToken cancellationToken = default)
    {
        var trimmedId = id?.Trim();
        if (string.IsNullOrEmpty(trimmedId) || trimmedId.Length > 120)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Mã địa điểm không hợp lệ.");

        var place = await (from p in db.ActivePlaces.AsNoTracking().Include(p => p.CategoryEntry)
            where p.Id == trimmedId
            join b in db.PlaceReferenceBudgets.AsNoTracking() on p.Id equals b.PlaceId into estimates
            from budget in estimates.DefaultIfEmpty()
            select new { Place = p, Budget = budget }).FirstOrDefaultAsync(cancellationToken)
            ?? throw new AppServiceException(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy địa điểm.");

        return ToResponse(place.Place, null) with
        {
            SuggestedVisitTime = place.Place.SuggestedVisitTime,
            SuggestedDuration = place.Place.SuggestedDuration,
            ReferenceBudget = place.Budget is { MinVndPerPerson: int min, MaxVndPerPerson: int max, Includes: string includes }
                && !string.IsNullOrWhiteSpace(includes)
                ? new PlaceReferenceBudgetResponse(min, max, includes) : null
        };
    }

    public async Task<PlacePageResponse> GetRelatedAsync(string id, CancellationToken cancellationToken = default)
    {
        var current = await GetByIdAsync(id, cancellationToken);
        // Local tangent-plane distance is a ranking key only, not a road distance or travel time.
        // Scale longitude at the origin's latitude, including wraparound at the antimeridian.
        var lonScale = Math.Cos(ToRadians(current.Latitude));
        var hasOrigin = current.Latitude != 0 || current.Longitude != 0;
        var candidates = from p in db.ActivePlaces.AsNoTracking().Include(p => p.CategoryEntry)
            where p.Id != current.Id && p.RegionId == current.RegionId && p.VerifiedOn > DateOnly.MinValue && p.SourceUrl != ""
                && db.ActivePlaces.Any(origin => origin.Id == current.Id)
            let dy = p.Latitude - current.Latitude
            let delta = Math.Abs(p.Longitude - current.Longitude)
            let dx = (delta > 180 ? 360 - delta : delta) * lonScale
            orderby (p.ImageUrl != null && p.ImageUrl != "") descending,
                (hasOrigin && (p.Latitude != 0 || p.Longitude != 0)) descending,
                (hasOrigin ? dy * dy + dx * dx : 0), (p.Category == current.Category) descending, p.Id
            select p;
        var items = await candidates
            .Take(3).Select(p => ToResponse(p, null)).ToListAsync(cancellationToken);
        return new PlacePageResponse(items, 1, 3, false);
    }

    public async Task<IReadOnlyList<PlaceRegionResponse>> GetRegionsAsync(CancellationToken cancellationToken = default)
    {
        return await db.ActivePlaces
            .AsNoTracking()
            .Select(p => new { p.RegionId, p.RegionName, p.CountryCode })
            .Distinct()
            .OrderBy(r => r.RegionName)
            .ThenBy(r => r.RegionId)
            .Select(r => new PlaceRegionResponse(r.RegionId, r.RegionName, r.CountryCode))
            .ToListAsync(cancellationToken);
    }

    public async Task<PlacePageResponse> GetNearbyAsync(
        NearbyPlacesRequest request,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(request);

        if (!request.Latitude.HasValue || !request.Longitude.HasValue)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Vĩ độ và kinh độ là bắt buộc.");

        var latitude = request.Latitude.Value;
        var longitude = request.Longitude.Value;

        if (!double.IsFinite(latitude) || latitude is < -90.0 or > 90.0)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Vĩ độ phải nằm trong khoảng từ -90 đến 90.");

        if (!double.IsFinite(longitude) || longitude is < -180.0 or > 180.0)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Kinh độ phải nằm trong khoảng từ -180 đến 180.");

        var radiusKm = request.RadiusKm ?? NearbyPlacesRequest.DefaultRadiusKm;
        if (!double.IsFinite(radiusKm) || radiusKm is < NearbyPlacesRequest.MinRadiusKm or > NearbyPlacesRequest.MaxRadiusKm)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                $"Bán kính phải nằm trong khoảng từ {NearbyPlacesRequest.MinRadiusKm} đến {NearbyPlacesRequest.MaxRadiusKm} km.");
        }

        var (page, pageSize) = ValidatePagination(request.Page, request.PageSize);
        var category = NormalizeOptionalFilter(request.Category, 64, "Mã danh mục");

        // Bounding-box pre-filter only narrows SQL rows; never log or persist query coordinates.
        var angularRadius = radiusKm / EarthRadiusKm;
        var latDelta = (angularRadius / RadiansPerDegree) + 0.01;
        var minLat = Math.Max(-90.0, latitude - latDelta);
        var maxLat = Math.Min(90.0, latitude + latDelta);

        var query = db.ActivePlaces
            .AsNoTracking().Include(p => p.CategoryEntry)
            .Where(p => p.Latitude >= minLat && p.Latitude <= maxLat);

        if (category is not null)
        {
            var normalizedCategory = category.ToLowerInvariant();
            query = query.Where(p => p.Category.ToLower() == normalizedCategory);
        }

        var cosLat = Math.Cos(ToRadians(latitude));
        if (cosLat > 1e-6 && minLat > -90.0 && maxLat < 90.0)
        {
            var sinAngular = Math.Sin(angularRadius);
            if (sinAngular < cosLat)
            {
                var lonDelta = (Math.Asin(sinAngular / cosLat) / RadiansPerDegree) + 0.01;
                var minLon = longitude - lonDelta;
                var maxLon = longitude + lonDelta;

                if (minLon < -180.0)
                {
                    var wrappedMin = minLon + 360.0;
                    query = query.Where(p => p.Longitude >= wrappedMin || p.Longitude <= maxLon);
                }
                else if (maxLon > 180.0)
                {
                    var wrappedMax = maxLon - 360.0;
                    query = query.Where(p => p.Longitude >= minLon || p.Longitude <= wrappedMax);
                }
                else
                {
                    query = query.Where(p => p.Longitude >= minLon && p.Longitude <= maxLon);
                }
            }
        }

        var candidates = await query.ToListAsync(cancellationToken);

        var skip = (page - 1) * pageSize;
        var matches = candidates
            .Select(p => (Place: p, DistanceKm: CalculateDistanceKm(latitude, longitude, p.Latitude, p.Longitude)))
            .Where(x => x.DistanceKm <= radiusKm)
            .OrderBy(x => x.DistanceKm)
            .ThenBy(x => x.Place.Name, StringComparer.Ordinal)
            .ThenBy(x => x.Place.Id, StringComparer.Ordinal)
            .Skip(skip)
            .Take(pageSize + 1)
            .ToList();

        var hasMore = matches.Count > pageSize;
        var items = matches
            .Take(pageSize)
            .Select(m => ToResponse(m.Place, Math.Round(m.DistanceKm, 3)))
            .ToList();

        return new PlacePageResponse(items, page, pageSize, hasMore);
    }

    internal static (int Page, int PageSize) ValidatePagination(int? requestedPage, int? requestedPageSize)
    {
        var page = requestedPage ?? PlacePageRequest.DefaultPage;
        var pageSize = requestedPageSize ?? PlacePageRequest.DefaultPageSize;

        if (page is < 1 or > PlacePageRequest.MaxPage)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                $"Số trang phải nằm trong khoảng từ 1 đến {PlacePageRequest.MaxPage}.");
        }

        if (pageSize is < 1 or > PlacePageRequest.MaxPageSize)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                $"Kích thước trang phải nằm trong khoảng từ 1 đến {PlacePageRequest.MaxPageSize}.");
        }

        return (page, pageSize);
    }

    private static string? NormalizeOptionalFilter(string? value, int maxLength, string fieldLabel)
    {
        if (string.IsNullOrWhiteSpace(value))
            return null;

        var trimmed = value.Trim();
        if (trimmed.Length > maxLength)
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                $"{fieldLabel} không được vượt quá {maxLength} ký tự.");
        }

        return trimmed;
    }

    private static double CalculateDistanceKm(double lat1, double lon1, double lat2, double lon2)
    {
        var dLat = ToRadians(lat2 - lat1);
        var dLon = ToRadians(lon2 - lon1);
        var rLat1 = ToRadians(lat1);
        var rLat2 = ToRadians(lat2);

        var sinDLat = Math.Sin(dLat / 2.0);
        var sinDLon = Math.Sin(dLon / 2.0);
        var a = sinDLat * sinDLat + Math.Cos(rLat1) * Math.Cos(rLat2) * sinDLon * sinDLon;
        var c = 2.0 * Math.Atan2(Math.Sqrt(a), Math.Sqrt(Math.Max(0.0, 1.0 - a)));
        return EarthRadiusKm * c;
    }

    private static double ToRadians(double degrees) => degrees * (Math.PI / 180.0);

    internal static PlaceResponse ToResponse(Place place, double? distanceKm) => new(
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
        distanceKm) { CategoryName = place.CategoryEntry?.Name };
}
