using System.ComponentModel.DataAnnotations;
using System.Data;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/places/{id}/reviews")]
[ResponseCache(NoStore = true, Location = ResponseCacheLocation.None)]
public sealed class PlaceReviewsController(TravelMateDbContext db, IConfiguration configuration, IDataProtectionProvider protection) : ControllerBase
{
    // Different key purpose from AdminReviewsController. This randomized, expiring reference can
    // identify only the selected revision to this one reporting endpoint; it grants no authority.
    private readonly ITimeLimitedDataProtector _reports = protection.CreateProtector("TravelMate.PublicReviewReport.v1").ToTimeLimitedDataProtector();
    private sealed record ReportTarget(string PlaceId, string OwnerUid, DateTime UpdatedAt);
    [JsonUnmappedMemberHandling(JsonUnmappedMemberHandling.Disallow)]
    public sealed record ReportRequest([Required, MaxLength(4096)] string ReportRef, [Required, MaxLength(16)] string Reason);
    [JsonUnmappedMemberHandling(JsonUnmappedMemberHandling.Disallow)]
    public sealed record WriteReview([Range(1, 5)] int Stars, [Required, MaxLength(2000)] string Text);
    public sealed record Review(string Author, int Stars, string Text, DateTime UpdatedAt, string? ReportRef);
    public sealed record Page(int Count, double? Average, List<Review> Items, bool HasMore, bool DemoEnvironment);

    [HttpGet, AllowAnonymous]
    public async Task<ActionResult<Page>> List(string id, [FromQuery, Range(1, 1000000)] int page = 1,
        [FromQuery, Range(1, 50)] int pageSize = 20, [FromQuery, Range(1, 5)] int? stars = null,
        CancellationToken ct = default)
    {
        if (!ValidId(id)) return BadRequest();
        if (!await db.ActivePlaces.AnyAsync(p => p.Id == id, ct)) return NotFound();
        var visible = db.PublishedReviews().AsNoTracking().Where(r => r.PlaceId == id);
        // Always summarize the whole visible set, never just the displayed page or star filter.
        var stats = await visible.GroupBy(r => r.PlaceId)
            .Select(g => new { Count = g.Count(), Average = g.Average(r => r.Stars) }).SingleOrDefaultAsync(ct);
        var filtered = stars == null ? visible : visible.Where(r => r.Stars == stars);
        var rows = await filtered.OrderByDescending(r => r.UpdatedAt).ThenBy(r => r.OwnerUid)
            .Skip((page - 1) * pageSize).Take(pageSize + 1)
            .Select(r => new { r.PlaceId, r.Owner.Name, r.OwnerUid, r.Stars, r.Text, r.UpdatedAt, r.Status, r.ModerationRevision }).ToListAsync(ct);
        // Compare the display name with the case-sensitive UID in .NET, after bounded SQL paging.
        // SQL Server refuses equality across these columns' different collations.
        var viewerUid = User.Identity?.IsAuthenticated == true ? User.TryGetUid() : null;
        var items = rows.Take(pageSize)
            .Select(r => new Review(CommunityReviewQueries.DisplayName(r.Name, r.OwnerUid), r.Stars, r.Text, r.UpdatedAt,
                r.Status == ReviewStatus.Valid && r.ModerationRevision == null && !string.Equals(viewerUid, r.OwnerUid, StringComparison.Ordinal)
                    ? _reports.Protect(JsonSerializer.Serialize(new ReportTarget(r.PlaceId, r.OwnerUid, r.UpdatedAt)), TimeSpan.FromHours(1))
                    : null)).ToList();
        return Ok(new Page(stats?.Count ?? 0, stats?.Average, items, rows.Count > pageSize,
            configuration.GetValue<bool>("TravelMateDemo:Enabled")));
    }

    [HttpPost("report"), Authorize, RequestSizeLimit(8192)]
    public async Task<IActionResult> Report(string id, ReportRequest request, CancellationToken ct)
    {
        if (!ValidId(id)) return BadRequest();
        var reason = request.Reason switch
        {
            "irrelevant" => "Không liên quan đến địa điểm",
            "spam" => "Nội dung rác hoặc quảng cáo",
            "abuse" => "Nội dung xúc phạm hoặc không phù hợp",
            "privacy" => "Tiết lộ thông tin cá nhân",
            _ => null
        };
        if (reason == null) return BadRequest();
        var uid = User.TryGetUid();
        if (!ValidUid(uid)) return Unauthorized();
        if (IsAnonymousFirebaseSignIn()) return Forbid();

        ReportTarget? target;
        try { target = JsonSerializer.Deserialize<ReportTarget>(_reports.Unprotect(request.ReportRef)); }
        catch (CryptographicException) { return Conflict(); }
        if (target == null || !string.Equals(id, target.PlaceId, StringComparison.Ordinal)) return Conflict();
        if (string.Equals(uid, target.OwnerUid, StringComparison.Ordinal)) return Forbid();

        await using var tx = await db.Database.BeginTransactionAsync(IsolationLevel.Serializable, ct);
        if (!await ActiveUser(uid!).AnyAsync(ct)) return Forbid();
        var revision = Guid.NewGuid();
        // One pending report per content revision. First reason wins; no reporter identity is stored.
        // Do not requeue the same publication after a moderator's decision, even with a fresh page.
        var changed = await db.PlaceReviews.Where(r => r.PlaceId == target.PlaceId && r.OwnerUid == target.OwnerUid &&
                r.Status == ReviewStatus.Valid && r.UpdatedAt == target.UpdatedAt && r.ModerationRevision == null &&
                db.ActivePlaces.Any(p => p.Id == r.PlaceId) &&
                db.Users.Any(u => u.Uid == r.OwnerUid && !u.IsLocked && u.DeletedAt == null))
            .ExecuteUpdateAsync(s => s.SetProperty(r => r.Status, ReviewStatus.Reported).SetProperty(r => r.ReportReason, reason)
                .SetProperty(r => r.ModerationRevision, revision), ct);
        if (changed != 1) return Conflict();
        await tx.CommitAsync(ct);
        return NoContent();
    }

    [HttpGet("me"), Authorize]
    public async Task<IActionResult> Mine(string id, CancellationToken ct)
    {
        if (!ValidId(id)) return BadRequest();
        var uid = User.TryGetUid();
        if (!ValidUid(uid)) return Unauthorized();
        if (IsAnonymousFirebaseSignIn()) return Forbid();
        if (!await ActiveUser(uid!).AnyAsync(ct)) return Forbid();
        if (!await db.ActivePlaces.AnyAsync(p => p.Id == id, ct)) return NotFound();
        var mine = await db.PlaceReviews.AsNoTracking().Where(r => r.PlaceId == id && r.OwnerUid == uid &&
            !r.Place.IsHidden && !r.Owner.IsLocked && r.Owner.DeletedAt == null)
            .Select(r => new { r.Status, r.Stars, r.Text }).SingleOrDefaultAsync(ct);
        if (mine != null && mine.Status is not (ReviewStatus.Valid or ReviewStatus.Reported)) return Conflict();
        return Ok(new { review = mine == null ? null : new { mine.Stars, mine.Text } });
    }

    [HttpPut("me"), Authorize, RequestSizeLimit(32768)]
    public async Task<IActionResult> Put(string id, WriteReview request, CancellationToken ct)
    {
        if (!ValidId(id) || string.IsNullOrWhiteSpace(request.Text) ||
            request.Text.Any(c => char.IsControl(c) && c is not ('\n' or '\r' or '\t'))) return BadRequest();
        var uid = User.TryGetUid();
        if (!ValidUid(uid)) return Unauthorized();
        if (IsAnonymousFirebaseSignIn()) return Forbid();
        // Hold the visibility and account checks through commit (hide/lock/delete cannot race a write).
        await using var tx = await db.Database.BeginTransactionAsync(IsolationLevel.Serializable, ct);
        if (!await ActiveUser(uid!).AnyAsync(ct)) return Forbid();
        if (!await db.ActivePlaces.AnyAsync(p => p.Id == id, ct)) return NotFound();
        var text = request.Text.Trim();
        var now = DateTime.UtcNow;
        // UPDATE first so simultaneous initial writes don't both take a shared lock and then upgrade.
        var own = db.PlaceReviews.Where(r => r.OwnerUid == uid && r.PlaceId == id);
        var changed = await own.Where(r => r.Status == ReviewStatus.Valid || r.Status == ReviewStatus.Reported)
            .ExecuteUpdateAsync(set => set
                // Only a genuine author edit reopens an already resolved review to future reports.
                // Editing a pending review preserves the report, but invalidates the admin's old ticket.
                .SetProperty(r => r.ModerationRevision, r => r.Status == ReviewStatus.Valid &&
                    (r.Stars != request.Stars || EF.Functions.Collate(r.Text, ExactUserQueries.BinaryCollation) != text)
                    ? null : r.ModerationRevision)
                .SetProperty(r => r.UpdatedAt, r => r.Stars != request.Stars ||
                    EF.Functions.Collate(r.Text, ExactUserQueries.BinaryCollation) != text ? now : r.UpdatedAt)
                .SetProperty(r => r.Text, text).SetProperty(r => r.Stars, request.Stars), ct);
        if (changed == 0)
        {
            // Never let an owner PUT re-create, edit or re-publish a moderated row.
            if (await own.AnyAsync(ct)) return Conflict();
            db.PlaceReviews.Add(new PlaceReview { OwnerUid = uid!, PlaceId = id, Text = text, Stars = request.Stars, UpdatedAt = now });
            await db.SaveChangesAsync(ct);
        }
        await tx.CommitAsync(ct);
        return NoContent();
    }

    private IQueryable<AppUser> ActiveUser(string uid) => db.WithExactUid(uid).Where(u => !u.IsLocked && u.DeletedAt == null);

    private bool IsAnonymousFirebaseSignIn()
    {
        var firebase = User.FindFirst("firebase")?.Value;
        if (firebase == null) return false; // DevAuth in isolated API tests has no Firebase-specific claim.
        try
        {
            using var document = System.Text.Json.JsonDocument.Parse(firebase);
            return document.RootElement.ValueKind != System.Text.Json.JsonValueKind.Object ||
                (document.RootElement.TryGetProperty("sign_in_provider", out var provider) &&
                 provider.ValueKind == System.Text.Json.JsonValueKind.String && provider.GetString() == "anonymous");
        }
        catch (System.Text.Json.JsonException) { return true; }
    }
    private static bool ValidUid(string? uid) => !string.IsNullOrWhiteSpace(uid) && uid.Length <= 128 && uid.Trim() == uid;
    private static bool ValidId(string id) => id.Length is > 0 and <= 120 && id.All(c => char.IsAsciiLetterOrDigit(c) || c is '_' or '-');
}
