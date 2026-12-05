using System.ComponentModel.DataAnnotations;
using System.Data;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Authorization;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Controllers;

[ApiController, Route("api/admin/reviews"), Authorize(Policy = AdminRequirement.PolicyName)]
[ResponseCache(NoStore = true, Location = ResponseCacheLocation.None)]
public sealed class AdminReviewsController(TravelMateDbContext db, IDataProtectionProvider protection) : ControllerBase
{
    // Opaque, authenticated row + revision reference. No Firebase UIDs in response DTOs, URLs or logs.
    private readonly ITimeLimitedDataProtector _tickets = protection.CreateProtector("TravelMate.ReviewDecision.v1").ToTimeLimitedDataProtector();
    private sealed record Revision(string PlaceId, string OwnerUid, DateTime UpdatedAt, ReviewStatus Status, Guid? ModerationRevision);
    public sealed record ModerationReview(string Ticket, string PlaceName, string Author, int Stars, string Text,
        DateTime UpdatedAt, string Status, string? ReportReason);
    public sealed record ModerationPage(int Count, int ReportedCount, int Page, bool HasMore, List<ModerationReview> Items);
    [JsonUnmappedMemberHandling(JsonUnmappedMemberHandling.Disallow)]
    public sealed record ReviewDecision([Required, MaxLength(4096)] string Ticket, [Required, MaxLength(10)] string Action);

    [HttpGet]
    public async Task<ActionResult<ModerationPage>> List([FromQuery] string status = "all",
        [FromQuery, Range(1, 1000000)] int page = 1, [FromQuery, Range(1, 50)] int pageSize = 20,
        CancellationToken ct = default)
    {
        ReviewStatus? selected = status switch { "valid" => ReviewStatus.Valid, "hidden" => ReviewStatus.Hidden,
            "reported" => ReviewStatus.Reported, _ => null };
        if (selected == null && status != "all") return BadRequest();
        var queue = db.ModerationQueue().AsNoTracking();
        var counts = await queue.GroupBy(r => r.Status).Select(g => new { g.Key, Count = g.Count() })
            .ToDictionaryAsync(r => r.Key, r => r.Count, ct);
        var filtered = selected.HasValue ? queue.Where(r => r.Status == selected) : queue;
        var rows = await filtered.OrderByDescending(r => r.UpdatedAt).ThenBy(r => r.PlaceId).ThenBy(r => r.OwnerUid)
            .Skip((page - 1) * pageSize).Take(pageSize + 1)
            .Select(r => new { r.PlaceId, PlaceName = r.Place.Name, r.OwnerUid, r.Owner.Name, r.Stars, r.Text,
                r.UpdatedAt, r.Status, r.ReportReason, r.ModerationRevision }).ToListAsync(ct);
        var items = rows.Take(pageSize).Select(r => new ModerationReview(
            _tickets.Protect(JsonSerializer.Serialize(new Revision(r.PlaceId, r.OwnerUid, r.UpdatedAt, r.Status, r.ModerationRevision)), TimeSpan.FromHours(1)),
            r.PlaceName, CommunityReviewQueries.DisplayName(r.Name, r.OwnerUid), r.Stars, r.Text, r.UpdatedAt,
            r.Status.ToString().ToLowerInvariant(), r.Status == ReviewStatus.Reported ? r.ReportReason : null)).ToList();
        return Ok(new ModerationPage(selected.HasValue ? counts.GetValueOrDefault(selected.Value) : counts.Values.Sum(),
            counts.GetValueOrDefault(ReviewStatus.Reported), page, rows.Count > pageSize, items));
    }

    [HttpPost("decision"), RequestSizeLimit(8192)]
    public async Task<IActionResult> Decide(ReviewDecision request, CancellationToken ct)
    {
        ReviewStatus next;
        switch (request.Action)
        {
            case "keep": next = ReviewStatus.Valid; break;
            case "hide": next = ReviewStatus.Hidden; break;
            case "remove": next = ReviewStatus.Removed; break;
            default: return BadRequest();
        }
        Revision? expected;
        try { expected = JsonSerializer.Deserialize<Revision>(_tickets.Unprotect(request.Ticket)); }
        catch (CryptographicException) { return Conflict(); } // Expired/invalid: reload, do not replay.
        if (expected == null || expected.Status == next || expected.Status == ReviewStatus.Removed) return Conflict();

        // Hold current SQL authorization through commit, including account demotion/lock/delete races.
        await using var tx = await db.Database.BeginTransactionAsync(IsolationLevel.Serializable, ct);
        var allowed = await db.WithExactUid(User.GetRequiredUid()).WithExactRole("admin", db.Database.IsSqlServer())
            .AnyAsync(u => !u.IsLocked && u.DeletedAt == null, ct);
        if (!allowed) return Forbid();
        // Compare the exact content revision and status the admin inspected before confirming. Keep the
        // author's immutable text, attribution, stars and publication date; removal leaves a tombstone.
        var revision = Guid.NewGuid();
        var changed = await db.PlaceReviews.Where(r => r.PlaceId == expected.PlaceId && r.OwnerUid == expected.OwnerUid &&
                r.UpdatedAt == expected.UpdatedAt && r.Status == expected.Status && r.ModerationRevision == expected.ModerationRevision &&
                db.ActivePlaces.Any(p => p.Id == r.PlaceId) &&
                db.Users.Any(u => u.Uid == r.OwnerUid && !u.IsLocked && u.DeletedAt == null))
            .ExecuteUpdateAsync(s => s.SetProperty(r => r.Status, next)
                .SetProperty(r => r.ReportReason, r => next == ReviewStatus.Hidden ? r.ReportReason : null)
                .SetProperty(r => r.ModerationRevision, revision), ct);
        if (changed != 1) return Conflict();
        await tx.CommitAsync(ct);
        return NoContent();
    }
}
