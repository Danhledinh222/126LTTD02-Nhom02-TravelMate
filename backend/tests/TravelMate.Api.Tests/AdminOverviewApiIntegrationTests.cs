using System.Net;
using System.Net.Http.Json;
using System.Security.Claims;
using System.Text.Json;
using Microsoft.AspNetCore.Authorization;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;
using TravelMate.Api.Authorization;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Tests;

public sealed class AdminOverviewApiIntegrationTests : AuthenticatedApiTestBase
{
    private const string Endpoint = "/api/admin/overview";

    [Fact]
    public async Task GuestAndBlankUid_Return401Unauthorized()
    {
        using (var anonymous = await Client.GetAsync(Endpoint))
            Assert.Equal(HttpStatusCode.Unauthorized, anonymous.StatusCode);

        using var blankRequest = new HttpRequestMessage(HttpMethod.Get, Endpoint);
        blankRequest.Headers.Add("X-Dev-Uid", "   ");
        using var blankResponse = await Client.SendAsync(blankRequest);
        Assert.Equal(HttpStatusCode.Unauthorized, blankResponse.StatusCode);
    }

    [Fact]
    public async Task NonAdminMissingRowAndNonExactRoleOrUidCase_Return403Forbidden()
    {
        // Authenticated UID with no SQL Users row
        using (var missingRow = await SendEmptyAsync(HttpMethod.Get, Endpoint, "MissingUser"))
            Assert.Equal(HttpStatusCode.Forbidden, missingRow.StatusCode);

        // Regular synced user ("user")
        using (var login = await SendJsonAsync(HttpMethod.Post, "/api/auth/login", "RegularUser", "{}"))
            Assert.Equal(HttpStatusCode.OK, login.StatusCode);

        using (var regular = await SendEmptyAsync(HttpMethod.Get, Endpoint, "RegularUser"))
            Assert.Equal(HttpStatusCode.Forbidden, regular.StatusCode);

        // Non-exact role strings must all be rejected (case-sensitive ordinal + no whitespace padding)
        await SeedUsersAsync(
            User("RoleTitleCase", role: "Admin"),
            User("RoleUpperCase", role: "ADMIN"),
            User("RoleTrailingSpace", role: "admin "),
            User("RoleLeadingSpace", role: " admin"),
            User("RoleEmpty", role: ""),
            User("ExactAdminUid", role: "admin"));

        foreach (var uid in new[]
                 {
                     "RoleTitleCase",
                     "RoleUpperCase",
                     "RoleTrailingSpace",
                     "RoleLeadingSpace",
                     "RoleEmpty",
                     // UID matching is also case-exact ordinal
                     "exactadminuid",
                     "EXACTADMINUID"
                 })
        {
            using var res = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid);
            Assert.Equal(HttpStatusCode.Forbidden, res.StatusCode);
        }

        // Exact UID + exact lowercase "admin" succeeds
        using var ok = await SendEmptyAsync(HttpMethod.Get, Endpoint, "ExactAdminUid");
        Assert.Equal(HttpStatusCode.OK, ok.StatusCode);
    }

    [Fact]
    public async Task RolePromotionRevocationDeletionAndLockTransitions_EnforceImmediatelyWithoutCaching()
    {
        const string uid = "TransitionAdmin";
        await SeedUsersAsync(User(uid, role: "user", isLocked: false));

        // 1. Starts as regular user -> 403
        using (var initial = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.Forbidden, initial.StatusCode);

        // 2. Promoted to admin in SQL -> 200
        await UpdateUserAsync(uid, u => u.Role = "admin");
        using (var promoted = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.OK, promoted.StatusCode);

        // 3. Locked in SQL -> 403 immediately
        await UpdateUserAsync(uid, u => u.IsLocked = true);
        using (var locked = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.Forbidden, locked.StatusCode);

        // 4. Unlocked in SQL -> 200 again
        await UpdateUserAsync(uid, u => u.IsLocked = false);
        using (var unlocked = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.OK, unlocked.StatusCode);

        // 5. Role revoked back to user in SQL -> 403 immediately
        await UpdateUserAsync(uid, u => u.Role = "user");
        using (var revoked = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.Forbidden, revoked.StatusCode);

        // 6. Restored to admin then deleted -> 403 immediately
        await UpdateUserAsync(uid, u => u.Role = "admin");
        using (var restored = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.OK, restored.StatusCode);

        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Users.Where(u => u.Uid == uid).ExecuteDeleteAsync();
        }

        using (var deleted = await SendEmptyAsync(HttpMethod.Get, Endpoint, uid))
            Assert.Equal(HttpStatusCode.Forbidden, deleted.StatusCode);
    }

    [Fact]
    public async Task Overview_ReturnsExactContractWithZeroes_ThenCountsNonDeletedUsersActivePlacesAndDynamicCategories()
    {
        const string adminUid = "StatsAdmin";
        await SeedUsersAsync(User(adminUid, role: "admin"));

        // The empty catalog includes named canonical categories, not just nonzero groups.
        var empty = await ReadOverviewAsync(adminUid);
        Assert.Equal((1, 0, 0, 4, 0, 0),
            (empty.UserCount, empty.LockedUserCount, empty.PlaceCount, empty.CategoryCount, empty.ReviewCount, empty.ReportedReviewCount));
        Assert.Equal(CanonicalCategories(0, 0, 0, 0), empty.Categories);
        Assert.All(empty.AccountGrowth.DailyNewUsers, count => Assert.Equal(0, count));

        var deletedUser = User("DeletedUser");
        deletedUser.DeletedAt = new DateTime(2024, 1, 1, 0, 0, 0, DateTimeKind.Utc);
        var deletedLockedUser = User("DeletedLockedUser", isLocked: true);
        deletedLockedUser.DeletedAt = deletedUser.DeletedAt;
        await SeedUsersAsync(
            User("UserUnlocked1"),
            User("UserLocked1", isLocked: true),
            User("AdminLocked1", role: "admin", isLocked: true),
            deletedUser, deletedLockedUser);

        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            // Names deliberately sort in the opposite order to their codes. Hidden, empty
            // categories still belong in this administrative overview.
            db.PlaceCategories.AddRange(
                new PlaceCategory { Code = "adventure", Name = "Phiêu lưu", NormalizedName = "phieu luu", Version = Guid.NewGuid() },
                new PlaceCategory { Code = "museum", Name = "Bảo tàng", NormalizedName = "bao tang", IsHidden = true, Version = Guid.NewGuid() });
            await db.SaveChangesAsync();
        }
        var hiddenBeach = SamplePlace("hidden_beach", "Bãi biển ẩn", "beach", "da_nang", "Đà Nẵng");
        hiddenBeach.IsHidden = true;
        await SeedPlacesAsync(
            SamplePlace("dn_hai_van", "Đèo Hải Vân", "nature", "da_nang", "Đà Nẵng"),
            SamplePlace("db_pha_din", "Đèo Pha Đin", "nature", "dien_bien", "Điện Biên"),
            SamplePlace("dn_cho_han", "Chợ Hàn", "food", "da_nang", "Đà Nẵng"),
            SamplePlace("adventure_park", "Công viên phiêu lưu", "adventure", "da_nang", "Đà Nẵng"),
            hiddenBeach);

        var partial = await ReadOverviewAsync(adminUid);
        Assert.Equal((4, 2, 4, 6, 0, 0),
            (partial.UserCount, partial.LockedUserCount, partial.PlaceCount, partial.CategoryCount, partial.ReviewCount, partial.ReportedReviewCount));
        Assert.Equal(CanonicalCategories(0, 2, 1, 0).Concat(
        [
            new AdminCategoryCountResponse("museum", 0) { Name = "Bảo tàng" },
            new AdminCategoryCountResponse("adventure", 1) { Name = "Phiêu lưu" }
        ]), partial.Categories);

        // Live changes must not be cached; the hidden beach must still be excluded.
        await SeedPlacesAsync(
            SamplePlace("dn_my_khe", "Bãi biển Mỹ Khê", "beach", "da_nang", "Đà Nẵng"),
            SamplePlace("hn_van_mieu", "Văn Miếu", "culture", "ha_noi", "Hà Nội"),
            SamplePlace("dn_ngu_hanh_son", "Ngũ Hành Sơn", "culture", "da_nang", "Đà Nẵng"));
        var full = await ReadOverviewAsync(adminUid);
        Assert.Equal((4, 2, 7, 6), (full.UserCount, full.LockedUserCount, full.PlaceCount, full.CategoryCount));
        Assert.Equal(CanonicalCategories(1, 2, 1, 2).Concat(
        [
            new AdminCategoryCountResponse("museum", 0) { Name = "Bảo tàng" },
            new AdminCategoryCountResponse("adventure", 1) { Name = "Phiêu lưu" }
        ]), full.Categories);
    }

    [Fact]
    public async Task Overview_ReviewCountsMatchModerationQueue_ExcludeRemovedBlockedOwnersAndHiddenPlaces()
    {
        const string adminUid = "ReviewStatsAdmin", authorUid = "ReviewAuthor";
        var deleted = User("DeletedAuthor");
        deleted.DeletedAt = new DateTime(2024, 1, 1, 0, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(User(adminUid, role: "admin"), User(authorUid), User("LockedAuthor", isLocked: true), deleted);
        var places = Enumerable.Range(1, 5)
            .Select(i => SamplePlace($"review_place_{i}", $"Địa điểm {i}", "culture", "ha_noi", "Hà Nội")).ToArray();
        places[4].IsHidden = true;
        await SeedPlacesAsync(places);

        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            db.PlaceReviews.AddRange(
                Review(places[0].Id, authorUid, ReviewStatus.Valid),
                Review(places[1].Id, authorUid, ReviewStatus.Reported),
                Review(places[2].Id, authorUid, ReviewStatus.Hidden),
                Review(places[3].Id, authorUid, ReviewStatus.Removed),
                Review(places[4].Id, authorUid, ReviewStatus.Reported),
                Review(places[0].Id, "LockedAuthor", ReviewStatus.Reported),
                Review(places[0].Id, "DeletedAuthor", ReviewStatus.Reported));
            await db.SaveChangesAsync();
        }

        var overview = await ReadOverviewAsync(adminUid);
        Assert.Equal((3, 1), (overview.ReviewCount, overview.ReportedReviewCount));
        Assert.Equal(4, overview.PlaceCount);

        // A hidden review is in the moderation total; removing it drops that total immediately.
        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var hiddenReview = await db.PlaceReviews.SingleAsync(r => r.PlaceId == places[2].Id && r.OwnerUid == authorUid);
            hiddenReview.Status = ReviewStatus.Removed;
            await db.SaveChangesAsync();
        }
        await UpdateUserAsync("LockedAuthor", u => u.IsLocked = false);
        var updated = await ReadOverviewAsync(adminUid);
        Assert.Equal((3, 2), (updated.ReviewCount, updated.ReportedReviewCount));
    }

    [Fact]
    public async Task Overview_AccountGrowthUsesUtcMonthAndDayBoundaries_IncludesLockedButNotDeletedOrFutureUsers()
    {
        const string adminUid = "GrowthAdmin";
        var now = DateTime.UtcNow;
        var monthStart = new DateTime(now.Year, now.Month, 1, 0, 0, 0, DateTimeKind.Utc);
        var previousMonth = User("PreviousMonth");
        previousMonth.CreatedAt = monthStart.AddTicks(-1);
        var firstInstant = User("FirstInstant");
        firstInstant.CreatedAt = monthStart;
        var locked = User("LockedGrowth", isLocked: true);
        locked.CreatedAt = monthStart;
        var previousDay = User("PreviousDayGrowth");
        previousDay.CreatedAt = now.Date.AddTicks(-1);
        var today = User("TodayGrowth");
        today.CreatedAt = now.Date;
        var later = User("LaterGrowth");
        later.CreatedAt = now.AddMinutes(10);
        var nextMonth = User("NextMonthGrowth");
        nextMonth.CreatedAt = monthStart.AddMonths(1);
        var future = User("FutureGrowth");
        future.CreatedAt = now.AddYears(1);
        var deleted = User("DeletedGrowth", isLocked: true);
        deleted.CreatedAt = monthStart;
        deleted.DeletedAt = now;
        // These explicit UTC conversions catch local-date grouping around midnight.
        var beforeUtcMonth = User("OffsetBeforeMonth");
        beforeUtcMonth.CreatedAt = new DateTimeOffset(monthStart.Year, monthStart.Month, 1, 1, 0, 0, TimeSpan.FromHours(7)).UtcDateTime;
        var insideUtcMonth = User("OffsetInsideMonth");
        insideUtcMonth.CreatedAt = new DateTimeOffset(monthStart.AddDays(-1).Year, monthStart.AddDays(-1).Month,
            monthStart.AddDays(-1).Day, 23, 30, 0, TimeSpan.FromHours(-2)).UtcDateTime;

        await SeedUsersAsync(User(adminUid, role: "admin"), previousMonth, firstInstant, locked, previousDay, today,
            later, nextMonth, future, deleted, beforeUtcMonth, insideUtcMonth);
        var overview = await ReadOverviewAsync(adminUid);
        Assert.Equal(11, overview.UserCount);
        Assert.Equal(1, overview.LockedUserCount);
        // ReadOverviewAsync verifies every daily bucket against these persisted UTC instants,
        // accepting only clock samples within the GET itself if it crosses midnight/month-end.
    }

    [Fact]
    public async Task AuthorizationPolicy_IgnoresSpoofedRoleClaimsAndRejectsUnauthenticatedSub()
    {
        await SeedUsersAsync(
            User("SqlAdmin", role: "admin", isLocked: false),
            User("SqlLockedAdmin", role: "admin", isLocked: true),
            User("SqlRegularUser", role: "user", isLocked: false));

        using var scope = CreateScope();
        var authService = scope.ServiceProvider.GetRequiredService<IAuthorizationService>();

        // 1. Authenticated regular user with spoofed role=admin claims must fail
        var spoofedUser = new ClaimsPrincipal(new ClaimsIdentity(
        [
            new Claim("sub", "SqlRegularUser"),
            new Claim("role", "admin"),
            new Claim(ClaimTypes.Role, "admin")
        ], authenticationType: "TestAuth"));
        Assert.False((await authService.AuthorizeAsync(spoofedUser, AdminRequirement.PolicyName)).Succeeded);

        // 2. Unauthenticated identity carrying a real admin sub must fail
        var unauthenticatedAdminSub = new ClaimsPrincipal(new ClaimsIdentity(
        [
            new Claim("sub", "SqlAdmin")
        ]));
        Assert.False((await authService.AuthorizeAsync(unauthenticatedAdminSub, AdminRequirement.PolicyName)).Succeeded);

        // 3. Authenticated locked admin must fail
        var lockedAdmin = new ClaimsPrincipal(new ClaimsIdentity(
        [
            new Claim("sub", "SqlLockedAdmin")
        ], authenticationType: "TestAuth"));
        Assert.False((await authService.AuthorizeAsync(lockedAdmin, AdminRequirement.PolicyName)).Succeeded);

        // 4. Authenticated unlocked SQL admin succeeds without needing any role claim
        var validAdmin = new ClaimsPrincipal(new ClaimsIdentity(
        [
            new Claim("sub", "SqlAdmin")
        ], authenticationType: "TestAuth"));
        Assert.True((await authService.AuthorizeAsync(validAdmin, AdminRequirement.PolicyName)).Succeeded);
    }

    private async Task<AdminOverviewResponse> ReadOverviewAsync(string adminUid)
    {
        AppUser[] users;
        PlaceReview[] reviews;
        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            users = await db.Users.AsNoTracking().ToArrayAsync();
            reviews = await db.PlaceReviews.AsNoTracking().ToArrayAsync();
        }

        var before = DateTime.UtcNow;
        using var response = await SendEmptyAsync(HttpMethod.Get, Endpoint, adminUid);
        var after = DateTime.UtcNow;
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        Assert.True(response.Headers.CacheControl?.NoStore);
        var json = await response.Content.ReadAsStringAsync();
        using var doc = JsonDocument.Parse(json);
        var root = doc.RootElement;
        Assert.Equal(
            ["accountGrowth", "categories", "categoryCount", "lockedUserCount", "placeCount", "reportedReviewCount", "reviewCount", "userCount"],
            root.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray());
        foreach (var category in root.GetProperty("categories").EnumerateArray())
        {
            Assert.Equal(["code", "count", "name"],
                category.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray());
            Assert.False(string.IsNullOrWhiteSpace(category.GetProperty("name").GetString()));
        }
        Assert.Equal(["dailyNewUsers", "month"], root.GetProperty("accountGrowth").EnumerateObject()
            .Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray());

        // This aggregate endpoint must never return account identifiers, profile details or review bodies/reasons.
        foreach (var user in users)
        {
            Assert.DoesNotContain(user.Uid, json);
            Assert.DoesNotContain(user.Email, json);
            Assert.DoesNotContain(user.Name, json);
        }
        foreach (var review in reviews)
        {
            Assert.DoesNotContain(review.Text, json);
            if (review.ReportReason is not null) Assert.DoesNotContain(review.ReportReason, json);
        }

        var overview = root.Deserialize<AdminOverviewResponse>(new JsonSerializerOptions(JsonSerializerDefaults.Web));
        Assert.NotNull(overview);
        AssertAccountGrowth(overview!.AccountGrowth, users, before, after);
        return overview;
    }

    private static void AssertAccountGrowth(AdminAccountGrowthResponse growth, AppUser[] users, DateTime before, DateTime after)
    {
        // Production samples UtcNow once during this GET. Check every bucket against an
        // exact possible sample, rather than assuming the clock cannot cross UTC midnight.
        var possibleInstants = new List<DateTime> { before, after };
        possibleInstants.AddRange(users.Select(u => DateTime.SpecifyKind(u.CreatedAt, DateTimeKind.Utc))
            .Where(createdAt => createdAt >= before && createdAt <= after));
        for (var midnight = before.Date.AddDays(1); midnight <= after; midnight = midnight.AddDays(1))
            possibleInstants.Add(midnight);

        Assert.Contains(possibleInstants, instant =>
        {
            var start = new DateTime(instant.Year, instant.Month, 1, 0, 0, 0, DateTimeKind.Utc);
            var expected = Enumerable.Range(1, instant.Day).Select(day => users.Count(u => u.DeletedAt is null
                && u.CreatedAt >= start && u.CreatedAt <= instant && u.CreatedAt.Day == day)).ToArray();
            return growth.Month == DateOnly.FromDateTime(start) && growth.DailyNewUsers.SequenceEqual(expected);
        });
    }

    private static AdminCategoryCountResponse[] CanonicalCategories(int beach, int nature, int food, int culture) =>
    [
        new("beach", beach) { Name = "Biển" },
        new("nature", nature) { Name = "Thiên nhiên" },
        new("food", food) { Name = "Ẩm thực" },
        new("culture", culture) { Name = "Văn hóa" }
    ];

    private static PlaceReview Review(string placeId, string ownerUid, ReviewStatus status) => new()
    {
        PlaceId = placeId,
        OwnerUid = ownerUid,
        Stars = 4,
        Text = $"Review body must not leak: {placeId}/{ownerUid}",
        Status = status,
        ReportReason = status == ReviewStatus.Reported ? $"Private report reason: {placeId}/{ownerUid}" : null,
        UpdatedAt = new DateTime(2024, 1, 1, 0, 0, 0, DateTimeKind.Utc)
    };

    private async Task SeedUsersAsync(params AppUser[] users)
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        db.Users.AddRange(users);
        await db.SaveChangesAsync();
    }

    private async Task UpdateUserAsync(string uid, Action<AppUser> mutate)
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var user = await db.Users.SingleAsync(u => u.Uid == uid);
        mutate(user);
        user.UpdatedAt = user.UpdatedAt.AddTicks(1);
        await db.SaveChangesAsync();
    }

    private async Task SeedPlacesAsync(params Place[] places)
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        db.Places.AddRange(places);
        await db.SaveChangesAsync();
    }

    private static AppUser User(string uid, string role = "user", bool isLocked = false) => new()
    {
        Uid = uid,
        Email = $"{uid}@travelmate.test",
        Name = uid,
        Role = role,
        IsLocked = isLocked,
        // Stable historical defaults keep unrelated count/auth fixtures out of live growth buckets.
        CreatedAt = new DateTime(2000, 1, 1, 0, 0, 0, DateTimeKind.Utc),
        UpdatedAt = new DateTime(2000, 1, 1, 0, 0, 0, DateTimeKind.Utc)
    };

    private static Place SamplePlace(string id, string name, string category, string regionId, string regionName) => new()
    {
        Id = id,
        Name = name,
        Description = $"Mô tả {name}",
        Category = category,
        RegionId = regionId,
        RegionName = regionName,
        CountryCode = "VN",
        Latitude = 16.0544,
        Longitude = 108.2022,
        SourceUrl = $"https://example.org/places/{id}",
        VerifiedOn = new DateOnly(2026, 11, 29)
    };
}
