namespace TravelMate.Api.Entities;

/// <summary>Editorial spending allowance for one visitor, not an official price quote.</summary>
public sealed class PlaceReferenceBudget
{
    public const int MaxAmount = 100_000_000;
    public const int IncludesMaxLength = 360;

    public required string PlaceId { get; set; }
    // All three values may be null to explicitly withhold an estimate without re-seeding it.
    public int? MinVndPerPerson { get; set; }
    public int? MaxVndPerPerson { get; set; }
    public string? Includes { get; set; }
}
