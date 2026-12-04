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

    /// <summary>Suggested time of day or season (1–120 characters after trimming). Omit on update to preserve; null clears.</summary>
    public string? SuggestedVisitTime
    {
        get;
        init
        {
            field = value;
            HasSuggestedVisitTime = true;
        }
    }

    /// <summary>Suggested length of a visit (1–80 characters after trimming). Omit on update to preserve; null clears.</summary>
    public string? SuggestedDuration
    {
        get;
        init
        {
            field = value;
            HasSuggestedDuration = true;
        }
    }

    internal bool HasSuggestedVisitTime { get; private set; }
    internal bool HasSuggestedDuration { get; private set; }

    /// <summary>Omit to preserve on update; explicit null withdraws the estimate.</summary>
    public AdminPlaceReferenceBudgetInput? ReferenceBudget
    {
        get;
        init
        {
            field = value;
            HasReferenceBudget = true;
        }
    }

    internal bool HasReferenceBudget { get; private set; }
}

[JsonUnmappedMemberHandling(JsonUnmappedMemberHandling.Disallow)]
public sealed class AdminPlaceReferenceBudgetInput
{
    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public int? MinVndPerPerson { get; init; }

    [JsonNumberHandling(JsonNumberHandling.Strict)]
    public int? MaxVndPerPerson { get; init; }

    public string? Includes { get; init; }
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

[JsonUnmappedMemberHandling(JsonUnmappedMemberHandling.Disallow)]
public sealed class SetAdminPlaceHomeFeaturedRequest
{
    [Required]
    public bool? IsHomeFeatured { get; init; }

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
    string Version,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? CategoryName = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] PlaceReferenceBudgetResponse? ReferenceBudget = null)
{
    public bool IsHomeFeatured { get; init; }

    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SuggestedVisitTime { get; init; }

    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SuggestedDuration { get; init; }
}

public sealed record AdminPlacePageResponse(
    IReadOnlyList<AdminPlaceResponse> Items,
    int Page,
    int PageSize,
    bool HasMore);
