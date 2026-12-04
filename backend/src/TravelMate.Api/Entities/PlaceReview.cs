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

    // Zero keeps existing published reviews visible after the combined catalog/moderation migration.
    public ReviewStatus Status { get; set; } = ReviewStatus.Valid;
    public Guid? ModerationRevision { get; set; }
    [System.ComponentModel.DataAnnotations.MaxLength(500)]
    public string? ReportReason { get; set; }
}

public enum ReviewStatus { Valid = 0, Reported = 1, Hidden = 2, Removed = 3 }
