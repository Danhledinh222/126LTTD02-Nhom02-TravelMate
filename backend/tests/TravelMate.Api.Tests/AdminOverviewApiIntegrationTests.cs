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
    public async Task Overview_ReturnsExactContractWithCanonicalFourCategoriesIncludingZeroesAndRealSqlCounts()
    {
        const string adminUid = "StatsAdmin";
        await SeedUsersAsync(User(adminUid, role: "admin", isLocked: false));

        // Empty catalog: still returns all 4 canonical categories with count 0
        using (var emptyRes = await SendEmptyAsync(HttpMethod.Get, Endpoint, adminUid))
        {
            Assert.Equal(HttpStatusCode.OK, emptyRes.StatusCode);
            Assert.True(emptyRes.Headers.CacheControl?.NoStore);

            var rawJson = await emptyRes.Content.ReadAsStringAsync();
            using var doc = JsonDocument.Parse(rawJson);
            var root = doc.RootElement;

            var topKeys = root.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray();
            Assert.Equal(["categories", "lockedUserCount", "placeCount", "userCount"], topKeys);

            Assert.Equal(1, root.GetProperty("userCount").GetInt32());
            Assert.Equal(0, root.GetProperty("lockedUserCount").GetInt32());
            Assert.Equal(0, root.GetProperty("placeCount").GetInt32());

            var categories = root.GetProperty("categories").EnumerateArray().ToList();
            Assert.Equal(4, categories.Count);
            Assert.Equal(
                [("beach", 0), ("nature", 0), ("food", 0), ("culture", 0)],
                categories.Select(c =>
                {
                    var itemKeys = c.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray();
                    Assert.Equal(["code", "count"], itemKeys);
                    return (c.GetProperty("code").GetString()!, c.GetProperty("count").GetInt32());
                }).ToArray());
        }

        // Seed additional users (including locked regular + locked admin) and partial categories (beach & culture remain 0)
        await SeedUsersAsync(
            User("UserUnlocked1", role: "user", isLocked: false),
            User("UserLocked1", role: "user", isLocked: true),
            User("AdminLocked1", role: "admin", isLocked: true));

        await SeedPlacesAsync(
            SamplePlace("dn_hai_van", "Đèo Hải Vân", "nature", "da_nang", "Đà Nẵng"),
            SamplePlace("db_pha_din", "Đèo Pha Đin", "nature", "dien_bien", "Điện Biên"),
            SamplePlace("dn_cho_han", "Chợ Hàn", "food", "da_nang", "Đà Nẵng"));

        using (var partialRes = await SendEmptyAsync(HttpMethod.Get, Endpoint, adminUid))
        {
            Assert.Equal(HttpStatusCode.OK, partialRes.StatusCode);
            var overview = await partialRes.Content.ReadFromJsonAsync<AdminOverviewResponse>();
            Assert.NotNull(overview);
            Assert.Equal(4, overview!.UserCount);
            Assert.Equal(2, overview.LockedUserCount);
            Assert.Equal(3, overview.PlaceCount);
            Assert.Equal(
                [
                    new AdminCategoryCountResponse("beach", 0),
                    new AdminCategoryCountResponse("nature", 2),
                    new AdminCategoryCountResponse("food", 1),
                    new AdminCategoryCountResponse("culture", 0)
                ],
                overview.Categories);
        }

        // Add beach and culture places -> counts update dynamically
        await SeedPlacesAsync(
            SamplePlace("dn_my_khe", "Bãi biển Mỹ Khê", "beach", "da_nang", "Đà Nẵng"),
            SamplePlace("hn_van_mieu", "Văn Miếu", "culture", "ha_noi", "Hà Nội"),
            SamplePlace("dn_ngu_hanh_son", "Ngũ Hành Sơn", "culture", "da_nang", "Đà Nẵng"));

        using (var fullRes = await SendEmptyAsync(HttpMethod.Get, Endpoint, adminUid))
        {
            Assert.Equal(HttpStatusCode.OK, fullRes.StatusCode);
            var overview = await fullRes.Content.ReadFromJsonAsync<AdminOverviewResponse>();
            Assert.NotNull(overview);
            Assert.Equal(4, overview!.UserCount);
            Assert.Equal(2, overview.LockedUserCount);
            Assert.Equal(6, overview.PlaceCount);
            Assert.Equal(
                [
                    new AdminCategoryCountResponse("beach", 1),
                    new AdminCategoryCountResponse("nature", 2),
                    new AdminCategoryCountResponse("food", 1),
                    new AdminCategoryCountResponse("culture", 2)
                ],
                overview.Categories);
        }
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
        IsLocked = isLocked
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
