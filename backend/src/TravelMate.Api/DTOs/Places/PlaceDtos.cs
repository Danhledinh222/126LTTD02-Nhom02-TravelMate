using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;

namespace TravelMate.Api.DTOs.Places;

public class PlacePageRequest
{
    internal const int DefaultPage = 1;
    internal const int DefaultPageSize = 20;
    internal const int MaxPageSize = 100;
    internal const int MaxPage = 1000;

    [StringLength(64)]
    public string? Category { get; init; }

    [Range(1, MaxPage)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public int? Page { get; init; }

    [Range(1, MaxPageSize)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public int? PageSize { get; init; }
}

public sealed class DiscoveryPlaceListRequest : PlaceListRequest
{
    /// <summary>When true, return only active places selected by an admin for nationwide Home.</summary>
    public bool HomeFeaturedOnly { get; init; }

    internal const string NameSort = "name";
    internal const string RatingSort = "rating";

    /// <summary>Inclusive minimum average of public reviews; unrated places do not match.</summary>
    [Range(1, 5)]
    public int? MinStars { get; init; }

    /// <summary>Use name (ascending, default) or rating (highest first, unrated last).</summary>
    public string? Sort { get; init; }
}

public class PlaceListRequest : PlacePageRequest
{
    [StringLength(100)]
    public string? RegionId { get; init; }

    [StringLength(120)]
    public string? Q { get; init; }
}

public sealed class NearbyPlacesRequest : PlacePageRequest
{
    internal const double DefaultRadiusKm = 25.0;
    internal const double MinRadiusKm = 0.1;
    internal const double MaxRadiusKm = 100.0;

    [Required]
    [Range(-90.0, 90.0)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? Latitude { get; init; }

    [Required]
    [Range(-180.0, 180.0)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? Longitude { get; init; }

    [Range(MinRadiusKm, MaxRadiusKm)]
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? RadiusKm { get; init; }
}

public sealed record PlaceResponse(
    string Id,
    string Name,
    string Description,
    string Category,
    string RegionId,
    string RegionName,
    string CountryCode,
    double Latitude,
    double Longitude,
    string SourceUrl,
    DateOnly VerifiedOn,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? ImageUrl,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? ImageSourceUrl,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? ImageCredit,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? ImageLicense,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] double? DistanceKm = null)
{
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? CategoryName { get; init; }

    /// <summary>Suggested time of day or season. Only returned on place detail.</summary>
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SuggestedVisitTime { get; init; }

    /// <summary>Suggested length of a visit. Only returned on place detail.</summary>
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SuggestedDuration { get; init; }

    /// <summary>Optional detail-only spending allowance. SourceUrl and VerifiedOn describe the venue, not prices.</summary>
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public PlaceReferenceBudgetResponse? ReferenceBudget { get; init; }
}

public sealed record PlaceReferenceBudgetResponse(int MinVndPerPerson, int MaxVndPerPerson, string Includes);

public sealed record PlacePageResponse(IReadOnlyList<PlaceResponse> Items, int Page, int PageSize, bool HasMore);

public sealed record PlaceRegionResponse(string Id, string Name, string CountryCode);
