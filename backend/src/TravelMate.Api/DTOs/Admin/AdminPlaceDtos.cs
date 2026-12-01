using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;
using TravelMate.Api.DTOs.Places;

namespace TravelMate.Api.DTOs.Admin;

public sealed class AdminPlaceListRequest : PlaceListRequest
{
    [StringLength(16)]
    public string? Visibility { get; init; }
}

public abstract class AdminPlaceFields
{
    public string? Name { get; init; }
    public string? Description { get; init; }
    public string? Category { get; init; }
    public string? RegionId { get; init; }
    public string? RegionName { get; init; }
    public string? CountryCode { get; init; }

    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? Latitude { get; init; }

    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public double? Longitude { get; init; }

    public string? SourceUrl { get; init; }
    public string? VerifiedOn { get; init; }
    public string? ImageUrl { get; init; }
    public string? ImageSourceUrl { get; init; }
    public string? ImageCredit { get; init; }
    public string? ImageLicense { get; init; }
}

public sealed class CreateAdminPlaceRequest : AdminPlaceFields
{
    public string? Id { get; init; }
}

public sealed class UpdateAdminPlaceRequest : AdminPlaceFields
{
    [Required]
    public string? Version { get; init; }
}

public sealed class SetAdminPlaceVisibilityRequest
{
    [Required]
    public bool? IsHidden { get; init; }

    [Required]
    public string? Version { get; init; }
}

public sealed record AdminPlaceResponse(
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
    bool IsHidden,
    string Version);

public sealed record AdminPlacePageResponse(
    IReadOnlyList<AdminPlaceResponse> Items,
    int Page,
    int PageSize,
    bool HasMore);
