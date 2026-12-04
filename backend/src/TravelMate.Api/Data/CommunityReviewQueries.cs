using TravelMate.Api.Entities;

namespace TravelMate.Api.Data;

internal static class CommunityReviewQueries
{
    // Reported is still published pending a moderator decision. Fail closed on unknown states.
    internal static IQueryable<PlaceReview> PublishedReviews(this TravelMateDbContext db) =>
        db.PlaceReviews.Where(r => (r.Status == ReviewStatus.Valid || r.Status == ReviewStatus.Reported) &&
            !r.Place.IsHidden && !r.Owner.IsLocked && r.Owner.DeletedAt == null);

    internal static IQueryable<PlaceReview> ModerationQueue(this TravelMateDbContext db) =>
        db.PlaceReviews.Where(r => !r.Place.IsHidden && !r.Owner.IsLocked && r.Owner.DeletedAt == null &&
            (r.Status == ReviewStatus.Valid || r.Status == ReviewStatus.Reported || r.Status == ReviewStatus.Hidden));

    internal static string DisplayName(string name, string uid) =>
        string.IsNullOrWhiteSpace(name) || name.Contains('@') || string.Equals(name, uid, StringComparison.Ordinal)
            ? "Thành viên" : name;
}
