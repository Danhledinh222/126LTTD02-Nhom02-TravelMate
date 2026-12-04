namespace TravelMate.Api.Entities;

/// <summary>One explicitly published review per catalog place and author. Never seeded from private notes.</summary>
public sealed class PlaceReview
{
    public required string PlaceId { get; init; }
    public Place Place { get; set; } = null!;
    public required string OwnerUid { get; init; }
    public AppUser Owner { get; set; } = null!;
    public int Stars { get; set; }
    public required string Text { get; set; }
    public DateTime UpdatedAt { get; set; }
}
