using System.Data.Common;
using System.Globalization;
using System.Net;
using System.Net.Http.Json;
using System.Text;
using System.Text.Json;
using FirebaseAdmin.Auth;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Diagnostics;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using Microsoft.Extensions.Logging;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.DTOs.Trips;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Tests;

public sealed class AdminUserManagementApiIntegrationTests : AuthenticatedApiTestBase
{
    private const string Endpoint = "/api/admin/users";
    private const string ExactEndpoint = "/api/admin/users/by-uid/exact";
    private readonly CountingFirebaseProvisioner _firebase = new();
    private readonly ManagementTransactionInterceptor _transactions = new();
    private readonly ListLoggerProvider _logProvider = new();

    protected override void ConfigureTestServices(IServiceCollection services)
    {
        services.RemoveAll<IFirebaseUserProvisioner>();
        services.AddSingleton<IFirebaseUserProvisioner>(_firebase);
        services.ConfigureDbContext<TravelMateDbContext>(options => options.AddInterceptors(_transactions));
        services.AddLogging(builder => builder.AddProvider(_logProvider));
    }

    [Fact]
    public async Task AllManagementEndpoints_RequireAuthenticatedActiveExactSqlAdmin_AndEmitNoStore()
    {
        var baseTime = new DateTime(2026, 11, 1, 10, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("ExactAdmin", role: "admin", updatedAt: baseTime),
            User("TargetUser", role: "user", updatedAt: baseTime),
            User("RegularUser", role: "user", updatedAt: baseTime),
            User("RoleTitleCase", role: "Admin", updatedAt: baseTime),
            User("RoleUpperCase", role: "ADMIN", updatedAt: baseTime),
            User("RoleSpace", role: "admin ", updatedAt: baseTime),
            User("LockedAdmin", role: "admin", isLocked: true, updatedAt: baseTime),
            User("DeletedAdmin", role: "admin", deletedAt: baseTime, updatedAt: baseTime));

        var version = baseTime.ToString("O", CultureInfo.InvariantCulture);
        var requests = new Func<string?, Task<HttpResponseMessage>>[]
        {
            uid => SendAsync(HttpMethod.Get, Endpoint, uid),
            uid => SendAsync(HttpMethod.Get, $"{Endpoint}/TargetUser", uid),
            uid => SendAsync(HttpMethod.Get, $"{ExactEndpoint}?uid=TargetUser", uid),
            uid => SendAsync(HttpMethod.Put, $"{Endpoint}/TargetUser", uid, new { name = "Updated", location = "Hue", version }),
            uid => SendAsync(HttpMethod.Put, $"{ExactEndpoint}?uid=TargetUser", uid, new { name = "Updated", location = "Hue", version }),
            uid => SendAsync(HttpMethod.Put, $"{Endpoint}/TargetUser/role", uid, new { role = "admin", confirmAdmin = true, version }),
            uid => SendAsync(HttpMethod.Put, $"{ExactEndpoint}/role?uid=TargetUser", uid, new { role = "admin", confirmAdmin = true, version }),
            uid => SendAsync(HttpMethod.Put, $"{Endpoint}/TargetUser/status", uid, new { status = "locked", version }),
            uid => SendAsync(HttpMethod.Put, $"{ExactEndpoint}/status?uid=TargetUser", uid, new { status = "locked", version })
        };

        foreach (var send in requests)
        {
            using (var anon = await send(null))
            {
                Assert.Equal(HttpStatusCode.Unauthorized, anon.StatusCode);
                Assert.True(anon.Headers.CacheControl?.NoStore);
            }

            using (var blank = await send("   "))
            {
                Assert.Equal(HttpStatusCode.Unauthorized, blank.StatusCode);
                Assert.True(blank.Headers.CacheControl?.NoStore);
            }

            foreach (var forbiddenUid in new[]
                     {
                         "NoSqlRow",
                         "RegularUser",
                         "RoleTitleCase",
                         "RoleUpperCase",
                         "RoleSpace",
                         "LockedAdmin",
                         "DeletedAdmin",
                         "exactadmin",
                         "EXACTADMIN"
                     })
            {
                using var forbidden = await send(forbiddenUid);
                Assert.Equal(HttpStatusCode.Forbidden, forbidden.StatusCode);
                Assert.True(forbidden.Headers.CacheControl?.NoStore);
            }
        }

        Assert.Equal(0, _firebase.Calls);
    }

    [Fact]
    public async Task List_SupportsLiteralSearchExactUidRoleStatusFiltersLegacyRolesAndStablePaging()
    {
        var t = new DateTime(2026, 11, 2, 8, 30, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("RootAdmin", email: "root@travelmate.test", name: "Admin Root", role: "admin", updatedAt: t),
            User("u-01", email: "alice%promo@travelmate.test", name: "Alice_One", location: "Da Nang", role: "user", updatedAt: t),
            User("u-02", email: "aliceXpromo@travelmate.test", name: "AliceXOne", role: "user", isLocked: true, updatedAt: t),
            User("u-03", email: "bob@travelmate.test", name: "Bob [VIP]", role: "Admin", updatedAt: t),
            User("u-04", email: "carol@travelmate.test", name: "Carol Deleted", role: "moderator", isLocked: true, deletedAt: t, updatedAt: t),
            User("u-05", email: "dave@travelmate.test", name: "Duplicate Name", role: "admin ", updatedAt: t),
            User("u-06", email: "eve@travelmate.test", name: "Duplicate Name", role: "user", updatedAt: t),
            User("CaseUid", email: "case1@travelmate.test", name: "Zeta Case", role: "user", updatedAt: t),
            User("caseuid", email: "case2@travelmate.test", name: "Zeta Lower", role: "user", updatedAt: t),
            User("spaced", email: "space1@travelmate.test", name: "Space Clean", role: "user", updatedAt: t),
            User("spaced ", email: "space2@travelmate.test", name: "Space Trailing", role: "user", updatedAt: t));

        // 1. Default list includes active, locked, deleted, and preserves raw legacy roles & exact JSON shape
        using (var res = await SendAsync(HttpMethod.Get, Endpoint, "RootAdmin"))
        {
            Assert.Equal(HttpStatusCode.OK, res.StatusCode);
            Assert.True(res.Headers.CacheControl?.NoStore);

            using var doc = JsonDocument.Parse(await res.Content.ReadAsStringAsync());
            var rootKeys = doc.RootElement.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray();
            Assert.Equal(["hasMore", "items", "page", "pageSize"], rootKeys);

            var firstItem = doc.RootElement.GetProperty("items")[0];
            var itemKeys = firstItem.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray();
            Assert.Equal(["email", "location", "name", "role", "status", "uid", "version"], itemKeys);

            var page = await res.Content.ReadFromJsonAsync<AdminManagedUserPageResponse>();
            Assert.NotNull(page);
            Assert.Equal(1, page!.Page);
            Assert.Equal(20, page.PageSize);
            Assert.False(page.HasMore);
            Assert.Equal(11, page.Items.Count);
            Assert.Contains(page.Items, u => u.Uid == "u-03" && u.Role == "Admin" && u.Status == "active");
            Assert.Contains(page.Items, u => u.Uid == "u-04" && u.Role == "moderator" && u.Status == "deleted");
            Assert.Contains(page.Items, u => u.Uid == "u-05" && u.Role == "admin " && u.Status == "active");
        }

        // 2. Literal case-insensitive search (% _ [ are NOT SQL wildcards)
        var pctPage = await GetPageAsync("RootAdmin", "?q=%25PROMO");
        Assert.Equal(["u-01"], pctPage.Items.Select(u => u.Uid).ToArray());

        var underscorePage = await GetPageAsync("RootAdmin", "?q=alice_one");
        Assert.Equal(["u-01"], underscorePage.Items.Select(u => u.Uid).ToArray());

        var bracketPage = await GetPageAsync("RootAdmin", "?q=%5Bvip%5D");
        Assert.Equal(["u-03"], bracketPage.Items.Select(u => u.Uid).ToArray());

        // 3. Exact ordinal UID search (case-sensitive and no trimming)
        var exactCase = await GetPageAsync("RootAdmin", "?q=CaseUid");
        Assert.Equal(["CaseUid"], exactCase.Items.Select(u => u.Uid).ToArray());

        var lowerCase = await GetPageAsync("RootAdmin", "?q=caseuid");
        Assert.Equal(["caseuid"], lowerCase.Items.Select(u => u.Uid).ToArray());

        var wrongCase = await GetPageAsync("RootAdmin", "?q=CASEUID");
        Assert.Empty(wrongCase.Items);

        var trailingSpaceUid = await GetPageAsync("RootAdmin", "?q=spaced%20");
        Assert.Equal(["spaced "], trailingSpaceUid.Items.Select(u => u.Uid).ToArray());

        // 4. Role filters: exact ordinal "admin" and "user" exclude legacy values
        var exactAdmins = await GetPageAsync("RootAdmin", "?role=admin");
        Assert.Equal(["RootAdmin"], exactAdmins.Items.Select(u => u.Uid).ToArray());

        var exactUsers = await GetPageAsync("RootAdmin", "?role=user");
        Assert.DoesNotContain(exactUsers.Items, u => u.Uid is "RootAdmin" or "u-03" or "u-04" or "u-05");
        Assert.Equal(7, exactUsers.Items.Count);

        // 5. Status filters: deleted user with IsLocked=true appears only in deleted and all, never locked
        var lockedOnly = await GetPageAsync("RootAdmin", "?status=locked");
        Assert.Equal(["u-02"], lockedOnly.Items.Select(u => u.Uid).ToArray());

        var deletedOnly = await GetPageAsync("RootAdmin", "?status=deleted");
        Assert.Equal(["u-04"], deletedOnly.Items.Select(u => u.Uid).ToArray());

        var activeOnly = await GetPageAsync("RootAdmin", "?status=active");
        Assert.DoesNotContain(activeOnly.Items, u => u.Uid is "u-02" or "u-04");
        Assert.Equal(9, activeOnly.Items.Count);

        // 6. Stable pagination order (Name, then Uid) and hasMore boundary
        var p1 = await GetPageAsync("RootAdmin", "?page=1&pageSize=4");
        var p2 = await GetPageAsync("RootAdmin", "?page=2&pageSize=4");
        var p3 = await GetPageAsync("RootAdmin", "?page=3&pageSize=4");
        Assert.True(p1.HasMore);
        Assert.True(p2.HasMore);
        Assert.False(p3.HasMore);

        var combined = p1.Items.Concat(p2.Items).Concat(p3.Items).Select(u => u.Uid).ToArray();
        Assert.Equal(11, combined.Distinct(StringComparer.Ordinal).Count());
        Assert.True(Array.IndexOf(combined, "u-05") < Array.IndexOf(combined, "u-06")); // Duplicate Name tie-broken by Uid

        // 7. Query and pagination validation bounds
        var maxQuery = new string('z', 256);
        var maxOk = await GetPageAsync("RootAdmin", $"?q={maxQuery}");
        Assert.Empty(maxOk.Items);

        foreach (var badQuery in new[]
                 {
                     "?page=0",
                     "?page=1001",
                     "?pageSize=0",
                     "?pageSize=101",
                     $"?q={new string('z', 257)}",
                     "?q=bad%00value",
                     "?role=Admin",
                     "?role=moderator",
                     "?status=Active",
                     "?status=disabled"
                 })
        {
            using var bad = await SendAsync(HttpMethod.Get, $"{Endpoint}{badQuery}", "RootAdmin");
            Assert.Equal(HttpStatusCode.BadRequest, bad.StatusCode);
            Assert.True(bad.Headers.CacheControl?.NoStore);
        }
    }

    [Fact]
    public async Task ExactUidAndSpecialUidFallbackRoutes_MatchOrdinallyWithoutReservingAnySingleSegmentUid()
    {
        var t = new DateTime(2026, 11, 3, 9, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("RootAdmin", role: "admin", updatedAt: t),
            User("by-uid", name: "Literal ByUid", role: "user", updatedAt: t),
            User("exact", name: "Literal Exact", role: "user", updatedAt: t),
            User("CaseUid", name: "Upper CaseUid", role: "user", updatedAt: t),
            User("caseuid", name: "Lower caseuid", role: "user", updatedAt: t),
            User("org/user", name: "Slash User", role: "user", updatedAt: t),
            User("dir\\user", name: "Backslash User", role: "user", updatedAt: t),
            User("a%2Fb", name: "Percent User", role: "user", updatedAt: t),
            User("..", name: "DotDot User", role: "user", updatedAt: t),
            User("trail ", name: "Trailing Space User", role: "user", updatedAt: t));

        // Single-segment UIDs literally named "by-uid" and "exact" still work on /{uid}
        var byUid = await GetUserAsync("RootAdmin", $"{Endpoint}/by-uid");
        Assert.Equal("by-uid", byUid.Uid);
        Assert.Equal("Literal ByUid", byUid.Name);

        var exact = await GetUserAsync("RootAdmin", $"{Endpoint}/exact");
        Assert.Equal("exact", exact.Uid);

        // Case-exact matching on detail route
        Assert.Equal("Upper CaseUid", (await GetUserAsync("RootAdmin", $"{Endpoint}/CaseUid")).Name);
        Assert.Equal("Lower caseuid", (await GetUserAsync("RootAdmin", $"{Endpoint}/caseuid")).Name);
        using (var notFound = await SendAsync(HttpMethod.Get, $"{Endpoint}/CASEUID", "RootAdmin"))
            Assert.Equal(HttpStatusCode.NotFound, notFound.StatusCode);

        // Special UIDs (/, \, %, .., trailing space) work end-to-end via /by-uid/exact?uid=...
        foreach (var specialUid in new[] { "org/user", "dir\\user", "a%2Fb", "..", "trail " })
        {
            var q = Uri.EscapeDataString(specialUid);
            var loaded = await GetUserAsync("RootAdmin", $"{ExactEndpoint}?uid={q}");
            Assert.Equal(specialUid, loaded.Uid);

            using var profileRes = await SendAsync(HttpMethod.Put, $"{ExactEndpoint}?uid={q}", "RootAdmin", new
            {
                name = $"Edited {specialUid.Trim()}",
                location = "Hanoi",
                version = loaded.Version
            });
            Assert.Equal(HttpStatusCode.OK, profileRes.StatusCode);
            var afterProfile = (await profileRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal(specialUid, afterProfile.Uid);
            Assert.NotEqual(loaded.Version, afterProfile.Version);

            using var roleRes = await SendAsync(HttpMethod.Put, $"{ExactEndpoint}/role?uid={q}", "RootAdmin", new
            {
                role = "admin",
                confirmAdmin = true,
                version = afterProfile.Version
            });
            Assert.Equal(HttpStatusCode.OK, roleRes.StatusCode);
            var afterRole = (await roleRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("admin", afterRole.Role);

            using var statusRes = await SendAsync(HttpMethod.Put, $"{ExactEndpoint}/status?uid={q}", "RootAdmin", new
            {
                status = "locked",
                version = afterRole.Version
            });
            Assert.Equal(HttpStatusCode.OK, statusRes.StatusCode);
            var afterStatus = (await statusRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("locked", afterStatus.Status);
        }

        // Invalid UIDs -> 400
        foreach (var badUrl in new[]
                 {
                     ExactEndpoint,
                     $"{ExactEndpoint}?uid=",
                     $"{ExactEndpoint}?uid=%20%20",
                     $"{ExactEndpoint}?uid={new string('x', 129)}",
                     $"{ExactEndpoint}?uid=bad%0Auid"
                 })
        {
            using var bad = await SendAsync(HttpMethod.Get, badUrl, "RootAdmin");
            Assert.Equal(HttpStatusCode.BadRequest, bad.StatusCode);
        }
    }

    [Fact]
    public async Task ProfileUpdate_AllowsAdminSelfEditValidatesBoundsClearsLocationAndAuditsWithoutSensitiveData()
    {
        var t = new DateTime(2026, 11, 4, 12, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("RootAdmin", email: "root.secret@travelmate.test", name: "Root Admin", location: "Da Nang", role: "admin", updatedAt: t),
            User("UserOne", email: "user.secret@travelmate.test", name: "User One", location: "Old City", role: "user", isLocked: true, updatedAt: t));

        // 1. Unlocked admin edits own profile
        var self = await GetUserAsync("RootAdmin", $"{Endpoint}/RootAdmin");
        using (var selfEdit = await SendAsync(HttpMethod.Put, $"{Endpoint}/RootAdmin", "RootAdmin", new
        {
            name = "  Root Admin Renamed  ",
            location = "  Sensitive Secret Address 123  ",
            version = self.Version
        }))
        {
            Assert.Equal(HttpStatusCode.OK, selfEdit.StatusCode);
            Assert.True(selfEdit.Headers.CacheControl?.NoStore);
            var updated = (await selfEdit.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("Root Admin Renamed", updated.Name);
            Assert.Equal("Sensitive Secret Address 123", updated.Location);
            Assert.Equal("root.secret@travelmate.test", updated.Email);
            Assert.EndsWith("Z", updated.Version, StringComparison.Ordinal);
            Assert.NotEqual(self.Version, updated.Version);
        }

        // 2. Admin edits locked user's profile and clears location to null
        var target = await GetUserAsync("RootAdmin", $"{Endpoint}/UserOne");
        using (var clearLoc = await SendAsync(HttpMethod.Put, $"{Endpoint}/UserOne", "RootAdmin", new
        {
            name = "User One Renamed",
            location = "   ",
            version = target.Version
        }))
        {
            Assert.Equal(HttpStatusCode.OK, clearLoc.StatusCode);
            var updated = (await clearLoc.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("User One Renamed", updated.Name);
            Assert.Null(updated.Location);
            Assert.Equal("locked", updated.Status);
        }

        // 3. Profile validation errors -> 400
        var latestTarget = await GetUserAsync("RootAdmin", $"{Endpoint}/UserOne");
        foreach (var badBody in new object[]
                 {
                     new { name = "", location = "Hue", version = latestTarget.Version },
                     new { name = "   ", location = "Hue", version = latestTarget.Version },
                     new { name = new string('A', 151), location = "Hue", version = latestTarget.Version },
                     new { name = "Bad\nName", location = "Hue", version = latestTarget.Version },
                     new { name = "Valid Name", location = new string('L', 201), version = latestTarget.Version },
                     new { name = "Valid Name", location = "Bad\0Loc", version = latestTarget.Version },
                     new { name = "Valid Name", location = "Hue", version = "" }
                 })
        {
            using var bad = await SendAsync(HttpMethod.Put, $"{Endpoint}/UserOne", "RootAdmin", badBody);
            Assert.Equal(HttpStatusCode.BadRequest, bad.StatusCode);
        }

        // 4. Audit logs include internal UIDs but never profile values or emails
        var logs = string.Join("\n", _logProvider.Messages);
        Assert.Contains("RootAdmin", logs, StringComparison.Ordinal);
        Assert.Contains("UserOne", logs, StringComparison.Ordinal);
        Assert.DoesNotContain("Sensitive Secret Address 123", logs, StringComparison.Ordinal);
        Assert.DoesNotContain("Root Admin Renamed", logs, StringComparison.Ordinal);
        Assert.DoesNotContain("root.secret@travelmate.test", logs, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("user.secret@travelmate.test", logs, StringComparison.OrdinalIgnoreCase);
    }

    [Fact]
    public async Task RoleUpdate_RequiresExplicitConfirmAdmin_EnforcesExactRoles_AndTakesEffectImmediately()
    {
        var t = new DateTime(2026, 11, 5, 10, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("Admin1", role: "admin", updatedAt: t),
            User("Regular1", role: "user", updatedAt: t),
            User("Legacy1", role: "moderator", updatedAt: t));

        var regular = await GetUserAsync("Admin1", $"{Endpoint}/Regular1");

        // Promotion without confirmAdmin=true -> 400
        foreach (var badPayload in new object[]
                 {
                     new { role = "admin", version = regular.Version },
                     new { role = "admin", confirmAdmin = false, version = regular.Version },
                     new { role = "Admin", confirmAdmin = true, version = regular.Version },
                     new { role = "User", version = regular.Version },
                     new { role = "admin ", confirmAdmin = true, version = regular.Version },
                     new { role = "moderator", version = regular.Version }
                 })
        {
            using var bad = await SendAsync(HttpMethod.Put, $"{Endpoint}/Regular1/role", "Admin1", badPayload);
            Assert.Equal(HttpStatusCode.BadRequest, bad.StatusCode);
        }

        // Promote Regular1 to admin with confirmAdmin=true -> immediate admin access
        using (var promote = await SendAsync(HttpMethod.Put, $"{Endpoint}/Regular1/role", "Admin1", new
        {
            role = "admin",
            confirmAdmin = true,
            version = regular.Version
        }))
        {
            Assert.Equal(HttpStatusCode.OK, promote.StatusCode);
            var promoted = (await promote.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("admin", promoted.Role);

            using var overview = await SendEmptyAsync(HttpMethod.Get, "/api/admin/overview", "Regular1");
            Assert.Equal(HttpStatusCode.OK, overview.StatusCode);

            // Demote back to user -> immediate 403 on admin endpoints
            using var demote = await SendAsync(HttpMethod.Put, $"{Endpoint}/Regular1/role", "Admin1", new
            {
                role = "user",
                confirmAdmin = false,
                version = promoted.Version
            });
            Assert.Equal(HttpStatusCode.OK, demote.StatusCode);
            Assert.Equal("user", (await demote.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!.Role);

            using var overviewAfter = await SendEmptyAsync(HttpMethod.Get, "/api/admin/overview", "Regular1");
            Assert.Equal(HttpStatusCode.Forbidden, overviewAfter.StatusCode);
        }

        // Legacy role can be normalized to "user"
        var legacy = await GetUserAsync("Admin1", $"{Endpoint}/Legacy1");
        Assert.Equal("moderator", legacy.Role);
        using (var norm = await SendAsync(HttpMethod.Put, $"{Endpoint}/Legacy1/role", "Admin1", new
        {
            role = "user",
            version = legacy.Version
        }))
        {
            Assert.Equal(HttpStatusCode.OK, norm.StatusCode);
            Assert.Equal("user", (await norm.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!.Role);
        }
    }

    [Fact]
    public async Task SelfProtectionAndVersionConflicts_ReturnExpected409CodesWithoutMutatingSql()
    {
        var t = new DateTime(2026, 11, 6, 10, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("Admin1", role: "admin", updatedAt: t),
            User("Admin2", role: "admin", updatedAt: t),
            User("User1", name: "Original Name", role: "user", updatedAt: t));

        var admin1 = await GetUserAsync("Admin1", $"{Endpoint}/Admin1");

        // Self role and status changes -> 409 admin_user_self_protected
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin1/role", "Admin1", new { role = "user", version = admin1.Version }),
            "admin_user_self_protected");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin1/status", "Admin1", new { status = "locked", version = admin1.Version }),
            "admin_user_self_protected");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin1/status", "Admin1", new { status = "deleted", version = admin1.Version }),
            "admin_user_self_protected");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin1/status", "Admin1", new { status = "active", version = admin1.Version }),
            "admin_user_self_protected");

        // Stale versions across profile, role, and status -> 409 admin_user_version_conflict
        var user1 = await GetUserAsync("Admin1", $"{Endpoint}/User1");
        var staleVersion = user1.Version;

        // User self-updates their own profile, advancing UpdatedAt
        using (var selfMe = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", "User1", """{"name":"Self Edited","location":"Can Tho"}"""))
            Assert.Equal(HttpStatusCode.OK, selfMe.StatusCode);

        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/User1", "Admin1", new { name = "Stale Admin Edit", location = "Hue", version = staleVersion }),
            "admin_user_version_conflict");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/User1/role", "Admin1", new { role = "admin", confirmAdmin = true, version = staleVersion }),
            "admin_user_version_conflict");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/User1/status", "Admin1", new { status = "locked", version = staleVersion }),
            "admin_user_version_conflict");

        var current = await GetUserAsync("Admin1", $"{Endpoint}/User1");
        Assert.Equal("Self Edited", current.Name);
        Assert.Equal("user", current.Role);
        Assert.Equal("active", current.Status);
    }

    [Fact]
    public async Task SoftDeleteRestoreFlow_PreservesTrips_ExcludesFromOverview_BlocksSameToken_AndEnforcesStateMachine()
    {
        var t = new DateTime(2026, 11, 7, 10, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("Admin1", role: "admin", updatedAt: t),
            User("Traveler", name: "Traveler Name", role: "user", updatedAt: t));

        // Seed a trip with stops and expenses owned by Traveler via the API
        var tripPayload = """
            {
              "name": "Da Nang Escape",
              "destinationId": "da_nang",
              "destinationName": "Da Nang",
              "startDate": "2026-12-10",
              "endDate": "2026-12-12",
              "travelType": "solo",
              "interests": ["beach"],
              "pace": "moderate",
              "budget": 5000000,
              "people": 1,
              "stops": [
                { "day": 0, "position": 0, "title": "My Khe Beach", "category": "beach", "cost": 0, "time": "09:00", "description": "Swim" }
              ],
              "expenses": [
                { "position": 0, "title": "Hotel", "amount": 1500000, "date": "2026-12-10", "note": "2 nights" }
              ]
            }
            """;
        Guid tripId;
        using (var createTrip = await SendJsonAsync(HttpMethod.Post, "/api/trips", "Traveler", tripPayload))
        {
            Assert.Equal(HttpStatusCode.Created, createTrip.StatusCode);
            tripId = (await createTrip.Content.ReadFromJsonAsync<TripResponse>())!.Id;
        }

        // Baseline overview: 2 users, 0 locked
        var baseOverview = await GetOverviewAsync("Admin1");
        Assert.Equal(2, baseOverview.UserCount);
        Assert.Equal(0, baseOverview.LockedUserCount);

        // 1. Lock Traveler
        var traveler = await GetUserAsync("Admin1", $"{Endpoint}/Traveler");
        using (var lockRes = await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/status", "Admin1", new { status = "locked", version = traveler.Version }))
        {
            Assert.Equal(HttpStatusCode.OK, lockRes.StatusCode);
            traveler = (await lockRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("locked", traveler.Status);
        }

        var lockedOverview = await GetOverviewAsync("Admin1");
        Assert.Equal(2, lockedOverview.UserCount);
        Assert.Equal(1, lockedOverview.LockedUserCount);
        await AssertUserBlockedAsync("Traveler", tripPayload);

        // 2. Soft-delete Traveler
        using (var delRes = await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/status", "Admin1", new { status = "deleted", version = traveler.Version }))
        {
            Assert.Equal(HttpStatusCode.OK, delRes.StatusCode);
            traveler = (await delRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("deleted", traveler.Status);
        }

        // Excluded from BOTH userCount and lockedUserCount in overview
        var deletedOverview = await GetOverviewAsync("Admin1");
        Assert.Equal(1, deletedOverview.UserCount);
        Assert.Equal(0, deletedOverview.LockedUserCount);

        // Same token blocked across auth/me, profile update, login, trips list, trip create
        await AssertUserBlockedAsync("Traveler", tripPayload);

        // Direct service calls also enforce deleted-account blocking
        using (var scope = CreateScope())
        {
            var authService = scope.ServiceProvider.GetRequiredService<IAuthService>();
            var tripService = scope.ServiceProvider.GetRequiredService<ITripService>();

            var meEx = await Assert.ThrowsAsync<AppServiceException>(() => authService.GetMeAsync("Traveler"));
            Assert.Equal(403, meEx.StatusCode);

            var updEx = await Assert.ThrowsAsync<AppServiceException>(() => authService.UpdateProfileAsync("Traveler", new UpdateProfileRequest { Name = "Blocked" }));
            Assert.Equal(403, updEx.StatusCode);

            var syncEx = await Assert.ThrowsAsync<AppServiceException>(() => authService.SyncCurrentUserAsync("Traveler", "traveler@travelmate.test", "Traveler", null, null));
            Assert.Equal(403, syncEx.StatusCode);

            var tripEx = await Assert.ThrowsAsync<AppServiceException>(() => tripService.CreateAsync("Traveler", new UpsertTripRequest(
                Name: "Blocked Trip",
                DestinationId: "dn",
                DestinationName: "DN",
                StartDate: "2026-12-10",
                EndDate: "2026-12-11",
                EndedOn: null,
                CoverImageUrl: null,
                Budget: 1_000_000,
                People: 1,
                TravelType: "solo",
                Interests: ["beach"],
                Pace: "relaxed",
                Stops: null,
                Expenses: null)));
            Assert.Equal(403, tripEx.StatusCode);
        }

        // While deleted: reject profile, role, direct active, and re-delete with 409 admin_user_state_conflict
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler", "Admin1", new { name = "Blocked Edit", location = "Hue", version = traveler.Version }),
            "admin_user_state_conflict");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/role", "Admin1", new { role = "admin", confirmAdmin = true, version = traveler.Version }),
            "admin_user_state_conflict");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/status", "Admin1", new { status = "active", version = traveler.Version }),
            "admin_user_state_conflict");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/status", "Admin1", new { status = "deleted", version = traveler.Version }),
            "admin_user_state_conflict");

        // 3. Restore deleted -> locked (still blocked from app, now counted in overview as locked)
        using (var restoreRes = await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/status", "Admin1", new { status = "locked", version = traveler.Version }))
        {
            Assert.Equal(HttpStatusCode.OK, restoreRes.StatusCode);
            traveler = (await restoreRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("locked", traveler.Status);
        }

        var restoredLockedOverview = await GetOverviewAsync("Admin1");
        Assert.Equal(2, restoredLockedOverview.UserCount);
        Assert.Equal(1, restoredLockedOverview.LockedUserCount);
        await AssertUserBlockedAsync("Traveler", tripPayload);

        // 4. Explicit unlock locked -> active: user regains access and all trip data is preserved
        using (var unlockRes = await SendAsync(HttpMethod.Put, $"{Endpoint}/Traveler/status", "Admin1", new { status = "active", version = traveler.Version }))
        {
            Assert.Equal(HttpStatusCode.OK, unlockRes.StatusCode);
            traveler = (await unlockRes.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
            Assert.Equal("active", traveler.Status);
        }

        var restoredActiveOverview = await GetOverviewAsync("Admin1");
        Assert.Equal(2, restoredActiveOverview.UserCount);
        Assert.Equal(0, restoredActiveOverview.LockedUserCount);

        using (var meRes = await SendEmptyAsync(HttpMethod.Get, "/api/auth/me", "Traveler"))
            Assert.Equal(HttpStatusCode.OK, meRes.StatusCode);

        using (var tripRes = await SendEmptyAsync(HttpMethod.Get, $"/api/trips/{tripId}", "Traveler"))
        {
            Assert.Equal(HttpStatusCode.OK, tripRes.StatusCode);
            var preserved = (await tripRes.Content.ReadFromJsonAsync<TripResponse>())!;
            Assert.Equal("Da Nang Escape", preserved.Name);
            Assert.Single(preserved.Stops);
            Assert.Single(preserved.Expenses);
        }
    }

    [Theory]
    [InlineData("demote")]
    [InlineData("lock")]
    [InlineData("delete")]
    public async Task ConcurrentActorInvalidationBeforeWriteTransaction_Returns403AndPreservesTarget(string invalidation)
    {
        var t = new DateTime(2026, 11, 8, 10, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("ActorAdmin", role: "admin", updatedAt: t),
            User("OtherAdmin", role: "admin", updatedAt: t));

        var target = await GetUserAsync("ActorAdmin", $"{Endpoint}/OtherAdmin");
        var intercepted = false;
        _transactions.BeforeStartAsync = async () =>
        {
            if (intercepted) return;
            intercepted = true;
            using var scope = CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var actor = await db.Users.SingleAsync(u => u.Uid == "ActorAdmin");
            switch (invalidation)
            {
                case "demote":
                    actor.Role = "user";
                    break;
                case "lock":
                    actor.IsLocked = true;
                    break;
                case "delete":
                    actor.DeletedAt = DateTime.UtcNow;
                    break;
            }
            actor.UpdatedAt = actor.UpdatedAt.AddSeconds(1);
            await db.SaveChangesAsync();
        };

        using var res = await SendAsync(HttpMethod.Put, $"{Endpoint}/OtherAdmin/status", "ActorAdmin", new
        {
            status = "locked",
            version = target.Version
        });
        Assert.Equal(HttpStatusCode.Forbidden, res.StatusCode);
        Assert.True(res.Headers.CacheControl?.NoStore);
        Assert.True(intercepted);

        using var verifyScope = CreateScope();
        var verifyDb = verifyScope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var stillActive = await verifyDb.Users.AsNoTracking().SingleAsync(u => u.Uid == "OtherAdmin");
        Assert.False(stillActive.IsLocked);
        Assert.Null(stillActive.DeletedAt);
        Assert.Equal("admin", stillActive.Role);
    }

    [Fact]
    public async Task ConcurrentTargetMutationBeforeWriteTransaction_Returns409VersionConflict()
    {
        var t = new DateTime(2026, 11, 8, 11, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("Admin1", role: "admin", updatedAt: t),
            User("Target1", name: "Before Race", role: "user", updatedAt: t));

        var target = await GetUserAsync("Admin1", $"{Endpoint}/Target1");
        var intercepted = false;
        _transactions.BeforeStartAsync = async () =>
        {
            if (intercepted) return;
            intercepted = true;
            using var scope = CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var row = await db.Users.SingleAsync(u => u.Uid == "Target1");
            row.Name = "Winner Name";
            row.UpdatedAt = row.UpdatedAt.AddSeconds(5);
            await db.SaveChangesAsync();
        };

        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Target1", "Admin1", new
            {
                name = "Loser Name",
                location = "Hue",
                version = target.Version
            }),
            "admin_user_version_conflict");

        var after = await GetUserAsync("Admin1", $"{Endpoint}/Target1");
        Assert.Equal("Winner Name", after.Name);
    }

    [Fact]
    public void SqlServerModelAndQueries_IncludeDeletedAtIndexAndPaddingSafeBinarySql()
    {
        var options = new DbContextOptionsBuilder<TravelMateDbContext>()
            .UseSqlServer("Server=127.0.0.1,1;Database=TravelMateOfflineQueryCheck;Integrated Security=true;Connect Timeout=1;TrustServerCertificate=true")
            .Options;

        using var db = new TravelMateDbContext(options);
        Assert.False(db.Database.HasPendingModelChanges());

        var userEntity = db.Model.FindEntityType(typeof(AppUser));
        Assert.NotNull(userEntity);
        Assert.NotNull(userEntity!.FindProperty(nameof(AppUser.DeletedAt)));
        Assert.Contains(userEntity.GetIndexes(), i => i.Properties.Select(p => p.Name).SequenceEqual([nameof(AppUser.DeletedAt), nameof(AppUser.IsLocked)]));

        const string uid = "Admin1";
        var exactUidSql = db.Users
            .Where(u => u.Uid == uid && EF.Functions.DataLength(u.Uid) == uid.Length * 2)
            .ToQueryString();
        Assert.Contains("DATALENGTH", exactUidSql, StringComparison.OrdinalIgnoreCase);

        const string role = "admin";
        var exactRoleSql = db.Users
            .Where(u => EF.Functions.Collate(u.Role, "Latin1_General_100_BIN2") == role &&
                        EF.Functions.DataLength(u.Role) == role.Length * 2)
            .ToQueryString();
        Assert.Contains("Latin1_General_100_BIN2", exactRoleSql, StringComparison.Ordinal);
        Assert.Contains("DATALENGTH", exactRoleSql, StringComparison.OrdinalIgnoreCase);

        var ownedTripsSql = db.Trips
            .Where(t => t.OwnerUid == uid && EF.Functions.DataLength(t.OwnerUid) == uid.Length * 2)
            .ToQueryString();
        Assert.Contains("DATALENGTH", ownedTripsSql, StringComparison.OrdinalIgnoreCase);

        var term = "alice_100%[x]";
        var searchUid = "alice_100%[x]";
        var listSql = db.Users.Where(u =>
                (u.Uid == searchUid && EF.Functions.DataLength(u.Uid) == searchUid.Length * 2) ||
                EF.Functions.Collate(u.Name, "Latin1_General_100_CI_AS_KS_WS").Contains(term) ||
                EF.Functions.Collate(u.Email, "Latin1_General_100_CI_AS_KS_WS").Contains(term))
            .ToQueryString();
        Assert.Contains("Latin1_General_100_CI_AS_KS_WS", listSql, StringComparison.Ordinal);
        Assert.Contains(@"ESCAPE N'\'", listSql, StringComparison.Ordinal);
        Assert.Contains(@"alice\_100\%\[x]", listSql, StringComparison.Ordinal);
    }

    [Fact]
    public async Task MutualAdminLockRace_WithLockedDeletedAndLegacyAdmins_AlwaysPreservesAtLeastOneActiveExactAdmin()
    {
        var t = new DateTime(2026, 11, 9, 10, 0, 0, DateTimeKind.Utc);
        await SeedUsersAsync(
            User("Admin1", role: "admin", updatedAt: t),
            User("Admin2", role: "admin", updatedAt: t),
            User("LockedAdmin", role: "admin", isLocked: true, updatedAt: t),
            User("DeletedAdmin", role: "admin", deletedAt: t, updatedAt: t),
            User("LegacyAdmin", role: "Admin", updatedAt: t),
            User("SpaceAdmin", role: "admin ", updatedAt: t));

        var admin1 = await GetUserAsync("Admin1", $"{Endpoint}/Admin1");
        var admin2 = await GetUserAsync("Admin1", $"{Endpoint}/Admin2");

        // Admin1 attempts to lock Admin2, while Admin2 wins the race to lock Admin1 first.
        var raced = false;
        _transactions.BeforeStartAsync = async () =>
        {
            if (raced) return;
            raced = true;
            using var winnerRes = await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin1/status", "Admin2", new
            {
                status = "locked",
                version = admin1.Version
            });
            Assert.Equal(HttpStatusCode.OK, winnerRes.StatusCode);
        };

        using var loserRes = await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin2/status", "Admin1", new
        {
            status = "locked",
            version = admin2.Version
        });
        Assert.Equal(HttpStatusCode.Forbidden, loserRes.StatusCode);
        Assert.True(raced);

        // Exactly one unlocked, non-deleted exact "admin" remains (Admin2), and Admin2 cannot lock/demote/delete self.
        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var activeExactAdmins = await db.Users.AsNoTracking()
                .Where(u => u.DeletedAt == null && !u.IsLocked && u.Role == "admin")
                .Select(u => u.Uid)
                .ToListAsync();
            Assert.Equal(["Admin2"], activeExactAdmins);
        }

        var remaining = await GetUserAsync("Admin2", $"{Endpoint}/Admin2");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin2/role", "Admin2", new { role = "user", version = remaining.Version }),
            "admin_user_self_protected");
        await AssertConflictAsync(
            await SendAsync(HttpMethod.Put, $"{Endpoint}/Admin2/status", "Admin2", new { status = "deleted", version = remaining.Version }),
            "admin_user_self_protected");
    }

    private async Task AssertUserBlockedAsync(string uid, string tripPayload)
    {
        using (var me = await SendEmptyAsync(HttpMethod.Get, "/api/auth/me", uid))
        {
            Assert.Equal(HttpStatusCode.Forbidden, me.StatusCode);
            Assert.True(me.Headers.CacheControl?.NoStore);
        }

        using (var editMe = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid, """{"name":"Attempt"}"""))
            Assert.Equal(HttpStatusCode.Forbidden, editMe.StatusCode);

        using (var login = await SendJsonAsync(HttpMethod.Post, "/api/auth/login", uid, "{}"))
            Assert.Equal(HttpStatusCode.Forbidden, login.StatusCode);

        using (var trips = await SendEmptyAsync(HttpMethod.Get, "/api/trips", uid))
            Assert.Equal(HttpStatusCode.Forbidden, trips.StatusCode);

        using (var createTrip = await SendJsonAsync(HttpMethod.Post, "/api/trips", uid, tripPayload))
            Assert.Equal(HttpStatusCode.Forbidden, createTrip.StatusCode);
    }

    private async Task<AdminManagedUserPageResponse> GetPageAsync(string actorUid, string query)
    {
        using var res = await SendAsync(HttpMethod.Get, $"{Endpoint}{query}", actorUid);
        Assert.Equal(HttpStatusCode.OK, res.StatusCode);
        Assert.True(res.Headers.CacheControl?.NoStore);
        return (await res.Content.ReadFromJsonAsync<AdminManagedUserPageResponse>())!;
    }

    private async Task<AdminManagedUserResponse> GetUserAsync(string actorUid, string path)
    {
        using var res = await SendAsync(HttpMethod.Get, path, actorUid);
        Assert.Equal(HttpStatusCode.OK, res.StatusCode);
        Assert.True(res.Headers.CacheControl?.NoStore);
        return (await res.Content.ReadFromJsonAsync<AdminManagedUserResponse>())!;
    }

    private async Task<AdminOverviewResponse> GetOverviewAsync(string actorUid)
    {
        using var res = await SendEmptyAsync(HttpMethod.Get, "/api/admin/overview", actorUid);
        Assert.Equal(HttpStatusCode.OK, res.StatusCode);
        return (await res.Content.ReadFromJsonAsync<AdminOverviewResponse>())!;
    }

    private static async Task AssertConflictAsync(HttpResponseMessage response, string expectedCode)
    {
        using (response)
        {
            Assert.Equal(HttpStatusCode.Conflict, response.StatusCode);
            Assert.True(response.Headers.CacheControl?.NoStore);
            var body = await response.Content.ReadFromJsonAsync<JsonElement>();
            Assert.Equal(expectedCode, body.GetProperty("code").GetString());
        }
    }

    private async Task<HttpResponseMessage> SendAsync(HttpMethod method, string path, string? actorUid, object? body = null)
    {
        using var request = new HttpRequestMessage(method, path);
        if (actorUid is not null)
            request.Headers.Add("X-Dev-Uid", actorUid);
        if (body is not null)
            request.Content = new StringContent(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json");
        return await Client.SendAsync(request);
    }

    private async Task SeedUsersAsync(params AppUser[] users)
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        db.Users.AddRange(users);
        await db.SaveChangesAsync();
    }

    private static AppUser User(
        string uid,
        string? email = null,
        string? name = null,
        string? location = null,
        string role = "user",
        bool isLocked = false,
        DateTime? deletedAt = null,
        DateTime? updatedAt = null) => new()
    {
        Uid = uid,
        Email = email ?? $"{uid.Replace("/", "_").Replace("\\", "_").Replace(" ", "_").ToLowerInvariant()}@travelmate.test",
        Name = name ?? uid,
        Location = location,
        Role = role,
        IsLocked = isLocked,
        DeletedAt = deletedAt,
        CreatedAt = updatedAt ?? DateTime.UtcNow,
        UpdatedAt = updatedAt ?? DateTime.UtcNow
    };

    private sealed class CountingFirebaseProvisioner : IFirebaseUserProvisioner
    {
        public int Calls { get; private set; }

        public Task CreateAsync(UserRecordArgs args, CancellationToken cancellationToken)
        {
            Calls++;
            throw new InvalidOperationException("Management endpoints must never call Firebase.");
        }

        public Task DeleteCreatedAsync(string uid, CancellationToken cancellationToken)
        {
            Calls++;
            throw new InvalidOperationException("Management endpoints must never call Firebase.");
        }
    }

    private sealed class ManagementTransactionInterceptor : DbTransactionInterceptor
    {
        public Func<Task>? BeforeStartAsync { get; set; }

        public override async ValueTask<InterceptionResult<DbTransaction>> TransactionStartingAsync(
            DbConnection connection, TransactionStartingEventData eventData, InterceptionResult<DbTransaction> result,
            CancellationToken cancellationToken = default)
        {
            if (BeforeStartAsync is not null) await BeforeStartAsync();
            return result;
        }
    }

    private sealed class ListLoggerProvider : ILoggerProvider
    {
        public List<string> Messages { get; } = [];
        public ILogger CreateLogger(string categoryName) => new ListLogger(Messages);
        public void Dispose() { }

        private sealed class ListLogger(List<string> messages) : ILogger
        {
            public IDisposable? BeginScope<TState>(TState state) where TState : notnull => null;
            public bool IsEnabled(LogLevel logLevel) => true;

            public void Log<TState>(
                LogLevel logLevel,
                EventId eventId,
                TState state,
                Exception? exception,
                Func<TState, Exception?, string> formatter)
            {
                messages.Add(formatter(state, exception));
            }
        }
    }
}
