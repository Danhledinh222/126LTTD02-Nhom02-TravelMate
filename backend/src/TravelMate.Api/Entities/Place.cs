using System.Globalization;
using System.Text;

namespace TravelMate.Api.Entities;

/// <summary>Địa điểm đã xác minh trong danh mục công khai.</summary>
public sealed class Place
{
    public required string Id { get; set; }

    public required string Name
    {
        get;
        set
        {
            field = value;
            NormalizedName = PlaceSearchText.Normalize(value);
        }
    }

    public required string Description
    {
        get;
        set
        {
            field = value;
            NormalizedDescription = PlaceSearchText.Normalize(value);
        }
    }

    public required string Category { get; set; }
    public PlaceCategory CategoryEntry { get; set; } = null!;
    public required string RegionId { get; set; }

    public required string RegionName
    {
        get;
        set
        {
            field = value;
            NormalizedRegionName = PlaceSearchText.Normalize(value);
        }
    }

    public required string CountryCode { get; set; }
    public double Latitude { get; set; }
    public double Longitude { get; set; }
    public required string SourceUrl { get; set; }
    public DateOnly VerifiedOn { get; set; }
    internal const int SuggestedVisitTimeMaxLength = 120;
    internal const int SuggestedDurationMaxLength = 80;
    public string? SuggestedVisitTime { get; set; }
    public string? SuggestedDuration { get; set; }
    public string? ImageUrl { get; set; }
    public string? ImageSourceUrl { get; set; }
    public string? ImageCredit { get; set; }
    public string? ImageLicense { get; set; }
    // Protect existing and non-imported content by default. Only the importer opts new rows out.
    public bool IsAdminManaged { get; set; } = true;
    public bool IsHidden { get; set; }
    public bool IsHomeFeatured { get; set; }
    public DateTime UpdatedAt { get; set; } = DateTime.UtcNow;

    internal string NormalizedName { get; private set; } = string.Empty;
    internal string NormalizedRegionName { get; private set; } = string.Empty;
    internal string NormalizedDescription { get; private set; } = string.Empty;
}

internal static class PlaceSearchText
{
    internal static string Normalize(string? value)
    {
        if (string.IsNullOrEmpty(value))
            return string.Empty;

        var result = new StringBuilder(value.Length);
        var pendingSpace = false;

        foreach (var rune in value.Normalize(NormalizationForm.FormD).EnumerateRunes())
        {
            if (Rune.GetUnicodeCategory(rune) is UnicodeCategory.NonSpacingMark
                or UnicodeCategory.SpacingCombiningMark or UnicodeCategory.EnclosingMark)
                continue;

            if (Rune.IsWhiteSpace(rune))
            {
                pendingSpace = result.Length > 0;
                continue;
            }

            if (pendingSpace)
            {
                result.Append(' ');
                pendingSpace = false;
            }

            // FormD does not decompose the Vietnamese letter Đ/đ.
            if (rune.Value is 'Đ' or 'đ')
                result.Append('d');
            else
                result.Append(Rune.ToLowerInvariant(rune));
        }

        return result.ToString().Normalize(NormalizationForm.FormC);
    }
}
