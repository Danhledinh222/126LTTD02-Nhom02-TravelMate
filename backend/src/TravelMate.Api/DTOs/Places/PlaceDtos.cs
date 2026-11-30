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

public sealed class PlaceListRequest : PlacePageRequest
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
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] double? DistanceKm = null);

public sealed record PlacePageResponse(IReadOnlyList<PlaceResponse> Items, int Page, int PageSize, bool HasMore);

public sealed record PlaceRegionResponse(string Id, string Name, string CountryCode);
