using System.Data.Common;
using System.Net;
using System.Net.Http.Json;
using System.Text.Json;
using FirebaseAdmin;
using FirebaseAdmin.Auth;
using Google.Apis.Auth.OAuth2;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Diagnostics;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using Microsoft.Extensions.Logging;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.Entities;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Tests;

public sealed class AdminUsersApiIntegrationTests : AuthenticatedApiTestBase
{
    private const string Endpoint = "/api/admin/users";
    private readonly StubFirebaseUserProvisioner _stubFirebase = new();
    private readonly ProvisioningTransactionInterceptor _transactions = new();
    private readonly ListLoggerProvider _logProvider = new();

    protected override void ConfigureTestServices(IServiceCollection services)
    {
        services.RemoveAll<IFirebaseUserProvisioner>();
        services.AddSingleton<IFirebaseUserProvisioner>(_stubFirebase);
        services.ConfigureDbContext<TravelMateDbContext>(options => options.AddInterceptors(_transactions));
        services.AddLogging(builder => builder.AddProvider(_logProvider));
    }

    [Fact]
    public async Task GuestAndBlankUid_Return401Unauthorized_WithoutCallingFirebase()
    {
        using (var anonymous = await SendCreateAsync(null, "newuser@travelmate.test", "Pass1234", "New User", "user"))
            Assert.Equal(HttpStatusCode.Unauthorized, anonymous.StatusCode);

        using var blankReq = new HttpRequestMessage(HttpMethod.Post, Endpoint);
        blankReq.Headers.Add("X-Dev-Uid", "   ");
        blankReq.Content = JsonContent.Create(new
        {
            email = "newuser@travelmate.test",
            password = "Pass1234",
            name = "New User",
            role = "user"
        });
        using var blankRes = await Client.SendAsync(blankReq);
        Assert.Equal(HttpStatusCode.Unauthorized, blankRes.StatusCode);

        Assert.Empty(_stubFirebase.CreateCalls);
    }

    [Fact]
    public async Task NonAdminLockedAdminAndNonExactAdminRoleOrUid_Return403Forbidden_WithoutCallingFirebase()
    {
        await SeedUsersAsync(
            User("MissingRoleUser", role: ""),
            User("RegularUser", role: "user"),
            User("RoleTitleCase", role: "Admin"),
            User("RoleUpperCase", role: "ADMIN"),
            User("RoleSpace", role: "admin "),
            User("LockedAdmin", role: "admin", isLocked: true),
            User("ExactAdmin", role: "admin", isLocked: false));

        foreach (var uid in new[]
                 {
                     "NoSqlRowUser",
                     "MissingRoleUser",
                     "RegularUser",
                     "RoleTitleCase",
                     "RoleUpperCase",
                     "RoleSpace",
                     "LockedAdmin",
                     "exactadmin",
                     "EXACTADMIN"
                 })
        {
            using var res = await SendCreateAsync(uid, $"{uid.ToLowerInvariant()}-created@travelmate.test", "Pass1234", "Created", "user");
            Assert.Equal(HttpStatusCode.Forbidden, res.StatusCode);
        }

        Assert.Empty(_stubFirebase.CreateCalls);
    }

    [Fact]
    public async Task InvalidInputs_Return400BadRequest_WithoutCallingFirebaseOrPersistingSql()
    {
        await SeedUsersAsync(User("Admin1", role: "admin"));

        var invalidPayloads = new object?[]
        {
            // Bad email
            new { email = (string?)null, password = "Password1", name = "Alice", role = "user" },
            new { email = "   ", password = "Password1", name = "Alice", role = "user" },
            new { email = "not-an-email", password = "Password1", name = "Alice", role = "user" },
            new { email = "alice@localhost", password = "Password1", name = "Alice", role = "user" },
            new { email = "Alice <alice@example.com>", password = "Password1", name = "Alice", role = "user" },
            new { email = "alice@example..com", password = "Password1", name = "Alice", role = "user" },
            new { email = $"{new string('a', 65)}@example.com", password = "Password1", name = "Alice", role = "user" },
            new { email = $"alice@{new string('a', 250)}.com", password = "Password1", name = "Alice", role = "user" },
            // Bad password
            new { email = "alice@example.com", password = (string?)null, name = "Alice", role = "user" },
            new { email = "alice@example.com", password = "   ", name = "Alice", role = "user" },
            new { email = "alice@example.com", password = "Pass123", name = "Alice", role = "user" },
            new { email = "alice@example.com", password = "passwordonly", name = "Alice", role = "user" },
            new { email = "alice@example.com", password = "12345678", name = "Alice", role = "user" },
            new { email = "alice@example.com", password = new string('a', 128) + "1", name = "Alice", role = "user" },
            new { email = "alice@example.com", password = "Password1\n", name = "Alice", role = "user" },
            // Bad name
            new { email = "alice@example.com", password = "Password1", name = (string?)null, role = "user" },
            new { email = "alice@example.com", password = "Password1", name = "   ", role = "user" },
            new { email = "alice@example.com", password = "Password1", name = new string('A', 151), role = "user" },
            new { email = "alice@example.com", password = "Password1", name = "Alice\0", role = "user" },
            // Non-exact role
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = (string?)null },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = "" },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = "User" },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = "Admin" },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = "ADMIN" },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = " user" },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = "admin " },
            new { email = "alice@example.com", password = "Password1", name = "Alice", role = "moderator" }
        };

        foreach (var payload in invalidPayloads)
        {
            using var res = await SendRawJsonAsync("Admin1", JsonSerializer.Serialize(payload));
            Assert.Equal(HttpStatusCode.BadRequest, res.StatusCode);
        }

        Assert.Empty(_stubFirebase.CreateCalls);
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.Equal(1, await db.Users.CountAsync());
    }

    [Fact]
    public async Task AdminCreatesUserAndAdmin_Returns201WithExactContract_SetsEmailVerifiedTrue_AndPersistsSql()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        // 1. Create regular user
        using (var res = await SendCreateAsync("RootAdmin", "  Alice.Tester@TravelMate.Test  ", "Secret123", "  Alice Tester  ", "user"))
        {
            Assert.Equal(HttpStatusCode.Created, res.StatusCode);
            Assert.True(res.Headers.CacheControl?.NoStore);

            var rawJson = await res.Content.ReadAsStringAsync();
            using var doc = JsonDocument.Parse(rawJson);
            var keys = doc.RootElement.EnumerateObject().Select(p => p.Name).OrderBy(k => k, StringComparer.Ordinal).ToArray();
            Assert.Equal(["email", "name", "role", "uid"], keys);

            var created = await res.Content.ReadFromJsonAsync<CreateAdminUserResponse>();
            Assert.NotNull(created);
            Assert.False(string.IsNullOrWhiteSpace(created!.Uid));
            Assert.Equal("alice.tester@travelmate.test", created.Email);
            Assert.Equal("Alice Tester", created.Name);
            Assert.Equal("user", created.Role);

            // Verify Firebase args
            var fbCall = Assert.Single(_stubFirebase.CreateCalls);
            Assert.Equal(created.Uid, fbCall.Uid);
            Assert.Equal("alice.tester@travelmate.test", fbCall.Email);
            Assert.Equal("Secret123", fbCall.Password);
            Assert.Equal("Alice Tester", fbCall.DisplayName);
            Assert.True(fbCall.EmailVerified);

            // Verify SQL row & permissions
            using var scope = CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var sqlUser = await db.Users.SingleAsync(u => u.Uid == created.Uid);
            Assert.Equal("alice.tester@travelmate.test", sqlUser.Email);
            Assert.Equal("Alice Tester", sqlUser.Name);
            Assert.Equal("user", sqlUser.Role);
            Assert.False(sqlUser.IsLocked);

            using var meRes = await SendEmptyAsync(HttpMethod.Get, "/api/auth/me", created.Uid);
            Assert.Equal(HttpStatusCode.OK, meRes.StatusCode);

            using var overviewRes = await SendEmptyAsync(HttpMethod.Get, "/api/admin/overview", created.Uid);
            Assert.Equal(HttpStatusCode.Forbidden, overviewRes.StatusCode);
        }

        // 2. Create admin user
        using (var res = await SendCreateAsync("RootAdmin", "second.admin@travelmate.test", "AdminPass99", "Second Admin", "admin"))
        {
            Assert.Equal(HttpStatusCode.Created, res.StatusCode);
            var created = await res.Content.ReadFromJsonAsync<CreateAdminUserResponse>();
            Assert.NotNull(created);
            Assert.Equal("admin", created!.Role);

            using var overviewRes = await SendEmptyAsync(HttpMethod.Get, "/api/admin/overview", created.Uid);
            Assert.Equal(HttpStatusCode.OK, overviewRes.StatusCode);
        }

        // Verify logs never contain password or email
        var allLogs = string.Join("\n", _logProvider.Messages);
        Assert.DoesNotContain("Secret123", allLogs, StringComparison.Ordinal);
        Assert.DoesNotContain("AdminPass99", allLogs, StringComparison.Ordinal);
        Assert.DoesNotContain("alice.tester@travelmate.test", allLogs, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("second.admin@travelmate.test", allLogs, StringComparison.OrdinalIgnoreCase);
    }

    [Fact]
    public async Task ExistingSqlEmail_Returns409Conflict_WithoutCallingFirebaseOrMutatingExistingUser()
    {
        await SeedUsersAsync(
            User("RootAdmin", role: "admin"),
            new AppUser
            {
                Uid = "PreExistingUid",
                Email = "Existing.User@TravelMate.Test",
                Name = "Pre-Existing User",
                Role = "user",
                IsLocked = true
            });

        using var res = await SendCreateAsync("RootAdmin", "existing.user@travelmate.test", "NewPass123", "Takeover Attempt", "admin");
        Assert.Equal(HttpStatusCode.Conflict, res.StatusCode);

        Assert.Empty(_stubFirebase.CreateCalls);
        Assert.Empty(_stubFirebase.DeleteCalls);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var existing = await db.Users.SingleAsync(u => u.Uid == "PreExistingUid");
        Assert.Equal("Pre-Existing User", existing.Name);
        Assert.Equal("user", existing.Role);
        Assert.True(existing.IsLocked);
    }

    [Fact]
    public async Task ExistingFirebaseEmail_Returns409Conflict_AndNeverDeletesPreExistingIdentity()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        _stubFirebase.OnCreateAsync = (_, _) => throw new AppServiceException(409, "Tài khoản đã tồn tại", "Không thể tạo tài khoản trùng.");

        using var res = await SendCreateAsync("RootAdmin", "already.in.firebase@travelmate.test", "Pass1234", "Firebase User", "admin");
        Assert.Equal(HttpStatusCode.Conflict, res.StatusCode);

        Assert.Single(_stubFirebase.CreateCalls);
        Assert.Empty(_stubFirebase.DeleteCalls);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.False(await db.Users.AnyAsync(u => u.Email == "already.in.firebase@travelmate.test"));
    }

    [Fact]
    public async Task RaceInsertingEmailDuringFirebaseCreate_CompensatesOwnedUidAndReturns409_KeepingExistingSqlUser()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        _stubFirebase.OnCreateAsync = async (_, _) =>
        {
            using var scope = CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            db.Users.Add(new AppUser
            {
                Uid = "RacedLoginUid",
                Email = "raced.user@travelmate.test",
                Name = "Raced Login",
                Role = "user",
                IsLocked = false
            });
            await db.SaveChangesAsync();
        };

        using var res = await SendCreateAsync("RootAdmin", "raced.user@travelmate.test", "Pass1234", "Admin Attempt", "admin");
        Assert.Equal(HttpStatusCode.Conflict, res.StatusCode);

        var createdCall = Assert.Single(_stubFirebase.CreateCalls);
        var deletedUid = Assert.Single(_stubFirebase.DeleteCalls);
        Assert.Equal(createdCall.Uid, deletedUid);

        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var raced = await db.Users.SingleAsync(u => u.Email == "raced.user@travelmate.test");
            Assert.Equal("RacedLoginUid", raced.Uid);
            Assert.Equal("user", raced.Role);
            Assert.False(await db.Users.AnyAsync(u => u.Uid == createdCall.Uid));
        }
    }

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task FirstLoginDuringFirebaseCreate_RetainsLinkedUidWithoutPromotingUser(bool alsoHasDifferentUidEmailConflict)
    {
        const string email = "first.login@travelmate.test";
        const string password = "FirstLogin123";
        const string loginName = "First Login Name";
        var loginEmail = alsoHasDifferentUidEmailConflict ? "changed.email@travelmate.test" : email;
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        _stubFirebase.OnCreateAsync = async (args, _) =>
        {
            using var login = new HttpRequestMessage(HttpMethod.Post, "/api/auth/login");
            login.Headers.Add("X-Dev-Uid", args.Uid);
            login.Headers.Add("X-Dev-Email", loginEmail);
            login.Headers.Add("X-Dev-Name", loginName);
            using var loginRes = await Client.SendAsync(login);
            Assert.Equal(HttpStatusCode.OK, loginRes.StatusCode);

            if (alsoHasDifferentUidEmailConflict)
                await SeedUsersAsync(new AppUser { Uid = "OtherUid", Email = email, Name = "Other User" });
        };

        using var res = await SendCreateAsync("RootAdmin", email, password, "Requested Admin Name", "admin");
        var uid = Assert.Single(_stubFirebase.CreateCalls).Uid;
        Assert.Empty(_stubFirebase.DeleteCalls);
        await AssertRecoveryAsync(res, uid, email, password);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var linked = await db.Users.SingleAsync(u => u.Uid == uid);
        Assert.Equal(loginEmail, linked.Email);
        Assert.Equal(loginName, linked.Name);
        Assert.Equal("user", linked.Role);
        Assert.False(linked.IsLocked);
        if (alsoHasDifferentUidEmailConflict)
        {
            var other = await db.Users.SingleAsync(u => u.Uid == "OtherUid");
            Assert.Equal(email, other.Email);
            Assert.Equal("Other User", other.Name);
            Assert.Equal("user", other.Role);
        }
    }

    [Fact]
    public async Task FirstLoginBeforeCompensation_RetainsLinkedUidAndReturnsRecovery()
    {
        const string email = "late.login@travelmate.test";
        const string password = "LateLogin123";
        await SeedUsersAsync(User("RootAdmin", role: "admin"));
        _stubFirebase.OnCreateAsync = async (args, _) =>
        {
            await SeedUsersAsync(new AppUser { Uid = "OtherUid", Email = email, Name = "Other User" });
            var starts = 0;
            _transactions.BeforeStartAsync = async () =>
            {
                // A first login wins the gap between the conflict and the compensation transaction.
                if (++starts == 2)
                    await SeedUsersAsync(new AppUser { Uid = args.Uid, Email = email, Name = "Late Login" });
            };
        };

        using var res = await SendCreateAsync("RootAdmin", email, password, "Requested Admin", "admin");
        var uid = Assert.Single(_stubFirebase.CreateCalls).Uid;
        Assert.Empty(_stubFirebase.DeleteCalls);
        await AssertRecoveryAsync(res, uid, email, password);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var linked = await db.Users.SingleAsync(u => u.Uid == uid);
        Assert.Equal("Late Login", linked.Name);
        Assert.Equal("user", linked.Role);
    }

    [Theory]
    [InlineData(false)] // Timeout obtaining the SQL transaction; the UID may already be linked.
    [InlineData(true)] // A committed write whose acknowledgement never reached provisioning.
    public async Task SqlTimeout_RetainsIdentityAndReturnsRecovery(bool commitApplied)
    {
        const string email = "timeout@travelmate.test";
        const string password = "Timeout123";
        await SeedUsersAsync(User("RootAdmin", role: "admin"));
        _stubFirebase.OnCreateAsync = (_, _) =>
        {
            if (commitApplied) _transactions.LoseCommitReply = true;
            else _transactions.BeforeStartAsync = () => throw new TimeoutException();
            return Task.CompletedTask;
        };

        using var res = await SendCreateAsync("RootAdmin", email, password, "Timeout User", "user");
        var uid = Assert.Single(_stubFirebase.CreateCalls).Uid;
        Assert.Empty(_stubFirebase.DeleteCalls);
        await AssertRecoveryAsync(res, uid, email, password);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.Equal(commitApplied, await db.Users.AnyAsync(u => u.Uid == uid));
    }

    [Fact]
    public async Task SqlPersistenceFailure_CompensatesOwnedFirebaseUid_Returns503AndLogsSafely()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));
        await InstallRejectingInsertTriggerAsync();

        using var res = await SendCreateAsync("RootAdmin", "rollback.user@travelmate.test", "SecretPass1", "Rollback User", "user");
        Assert.Equal(HttpStatusCode.ServiceUnavailable, res.StatusCode);

        var createdCall = Assert.Single(_stubFirebase.CreateCalls);
        var deletedUid = Assert.Single(_stubFirebase.DeleteCalls);
        Assert.Equal(createdCall.Uid, deletedUid);

        var problem = await res.Content.ReadFromJsonAsync<ProblemDetails>();
        Assert.NotNull(problem);
        Assert.DoesNotContain("SecretPass1", problem!.Detail ?? "", StringComparison.Ordinal);
        Assert.DoesNotContain("rollback.user@travelmate.test", problem.Detail ?? "", StringComparison.OrdinalIgnoreCase);

        var allLogs = string.Join("\n", _logProvider.Messages);
        Assert.DoesNotContain("SecretPass1", allLogs, StringComparison.Ordinal);
        Assert.DoesNotContain("rollback.user@travelmate.test", allLogs, StringComparison.OrdinalIgnoreCase);

        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var targetEmail = "rollback.user@travelmate.test";
            Assert.False(await db.Users.AnyAsync(u => u.Email == targetEmail));
        }
    }

    [Fact]
    public async Task CompensationFailure_SignalsActionableRecoveryWithoutLeakingCredentials()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));
        await InstallRejectingInsertTriggerAsync();
        _stubFirebase.OnDeleteAsync = (_, _) => throw new InvalidOperationException("SECRET_PROVIDER_TOKEN_XYZ");

        using var res = await SendCreateAsync("RootAdmin", "orphan.user@travelmate.test", "TopSecret99", "Orphan User", "admin");
        Assert.Equal(HttpStatusCode.ServiceUnavailable, res.StatusCode);

        var createdCall = Assert.Single(_stubFirebase.CreateCalls);
        Assert.Single(_stubFirebase.DeleteCalls);

        var rawBody = await res.Content.ReadAsStringAsync();
        using var doc = JsonDocument.Parse(rawBody);
        Assert.Equal("provisioning_recovery_required", doc.RootElement.GetProperty("code").GetString());
        Assert.Equal(createdCall.Uid, doc.RootElement.GetProperty("recoveryId").GetString());

        Assert.DoesNotContain("TopSecret99", rawBody, StringComparison.Ordinal);
        Assert.DoesNotContain("orphan.user@travelmate.test", rawBody, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("SECRET_PROVIDER_TOKEN_XYZ", rawBody, StringComparison.Ordinal);

        var allLogs = string.Join("\n", _logProvider.Messages);
        Assert.Contains(createdCall.Uid, allLogs, StringComparison.Ordinal);
        Assert.DoesNotContain("TopSecret99", allLogs, StringComparison.Ordinal);
        Assert.DoesNotContain("orphan.user@travelmate.test", allLogs, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("SECRET_PROVIDER_TOKEN_XYZ", allLogs, StringComparison.Ordinal);
    }

    [Fact]
    public async Task UnknownFirebaseCreateOutcome_SignalsRecoveryAndDoesNotDeleteOrPersistSql()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        _stubFirebase.OnCreateAsync = (_, _) => throw new HttpRequestException("RAW_NETWORK_SECRET");

        using var res = await SendCreateAsync("RootAdmin", "unknown.outcome@travelmate.test", "Pass1234", "Unknown User", "user");
        Assert.Equal(HttpStatusCode.ServiceUnavailable, res.StatusCode);

        var createdCall = Assert.Single(_stubFirebase.CreateCalls);
        Assert.Empty(_stubFirebase.DeleteCalls);

        var rawBody = await res.Content.ReadAsStringAsync();
        using var doc = JsonDocument.Parse(rawBody);
        Assert.Equal("provisioning_recovery_required", doc.RootElement.GetProperty("code").GetString());
        Assert.Equal(createdCall.Uid, doc.RootElement.GetProperty("recoveryId").GetString());
        Assert.DoesNotContain("RAW_NETWORK_SECRET", rawBody, StringComparison.Ordinal);
        Assert.DoesNotContain("Pass1234", rawBody, StringComparison.Ordinal);
        Assert.DoesNotContain("unknown.outcome@travelmate.test", rawBody, StringComparison.OrdinalIgnoreCase);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.False(await db.Users.AnyAsync(u => u.Email == "unknown.outcome@travelmate.test"));
    }

    [Fact]
    public async Task RealFirebaseUserProvisioner_MissingAdcOrUnconfiguredProject_DoesNotFailStartupAndReturns503Safely()
    {
        // 1. Normal app startup with real ProjectId and NO ADC succeeds without touching ADC
        await using var conn = new SqliteConnection("DataSource=:memory:");
        await conn.OpenAsync();
        conn.CreateCollation("Latin1_General_100_BIN2", StringComparer.Ordinal.Compare);

        await using var factory = new WebApplicationFactory<Program>()
            .WithWebHostBuilder(builder =>
            {
                builder.UseEnvironment("Development");
                builder.UseSetting("ConnectionStrings:TravelMate", "Server=(localdb)\\MSSQLLocalDB;Database=UnusedTestDb;Trusted_Connection=True");
                builder.UseSetting("Firebase:ProjectId", "travelmate-5e48c");
                builder.UseSetting("Firebase:AllowDevAuth", "false");
                builder.ConfigureServices(services =>
                {
                    services.RemoveAll<IDbContextOptionsConfiguration<TravelMateDbContext>>();
                    services.RemoveAll<DbContextOptions<TravelMateDbContext>>();
                    services.RemoveAll<TravelMateDbContext>();
                    services.AddDbContext<TravelMateDbContext>(options => options.UseSqlite(conn));
                });
            });

        using (var scope = factory.Services.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Database.EnsureCreatedAsync();
        }

        using var client = factory.CreateClient(new WebApplicationFactoryClientOptions
        {
            BaseAddress = new Uri("https://localhost"),
            AllowAutoRedirect = false
        });
        using var placesRes = await client.GetAsync("/api/places");
        Assert.Equal(HttpStatusCode.OK, placesRes.StatusCode);

        // 2. Real FirebaseUserProvisioner when ADC is missing fails cleanly with 503 and does not leak inner paths/secrets
        using var missingAdcProvisioner = new FirebaseUserProvisioner(
            "travelmate-5e48c",
            _ => throw new InvalidOperationException("C:\\secret\\adc.json not found"));

        var missingAdcEx = await Assert.ThrowsAsync<AppServiceException>(() =>
            missingAdcProvisioner.CreateAsync(
                new UserRecordArgs
                {
                    Uid = Guid.NewGuid().ToString("N"),
                    Email = "no.adc@travelmate.test",
                    Password = "Password1",
                    DisplayName = "No ADC",
                    EmailVerified = true
                },
                CancellationToken.None));
        Assert.Equal(StatusCodes.Status503ServiceUnavailable, missingAdcEx.StatusCode);
        Assert.DoesNotContain("adc.json", missingAdcEx.Message, StringComparison.OrdinalIgnoreCase);

        // 3. Unconfigured ProjectId (DevAuth fallback) fails cleanly with 503
        using var unconfiguredProvisioner = new FirebaseUserProvisioner(
            null,
            _ => Task.FromResult<GoogleCredential>(null!));

        var unconfiguredEx = await Assert.ThrowsAsync<AppServiceException>(() =>
            unconfiguredProvisioner.CreateAsync(
                new UserRecordArgs
                {
                    Uid = Guid.NewGuid().ToString("N"),
                    Email = "no.project@travelmate.test",
                    Password = "Password1",
                    DisplayName = "No Project",
                    EmailVerified = true
                },
                CancellationToken.None));
        Assert.Equal(StatusCodes.Status503ServiceUnavailable, unconfiguredEx.StatusCode);
    }

    [Fact]
    public async Task HttpEndpoint_WithRealMissingAdcProvisioner_Returns503AndDoesNotPersistOrLeak()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));
        using var realMissingAdc = new FirebaseUserProvisioner(
            "travelmate-5e48c",
            _ => throw new InvalidOperationException("ADC missing at C:\\Users\\secret\\creds.json"));

        _stubFirebase.OnCreateAsync = (args, ct) => realMissingAdc.CreateAsync(args, ct);

        using var res = await SendCreateAsync("RootAdmin", "adc.absent@travelmate.test", "SecretPass1", "No Adc User", "user");
        Assert.Equal(HttpStatusCode.ServiceUnavailable, res.StatusCode);

        var body = await res.Content.ReadAsStringAsync();
        Assert.DoesNotContain("creds.json", body, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("SecretPass1", body, StringComparison.Ordinal);
        Assert.DoesNotContain("adc.absent@travelmate.test", body, StringComparison.OrdinalIgnoreCase);
        Assert.Empty(_stubFirebase.DeleteCalls);

        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.False(await db.Users.AnyAsync(u => u.Email == "adc.absent@travelmate.test"));
    }

    [Fact]
    public async Task ClientDisconnectDuringFirebaseCreate_StillCompletesOrCompensatesSafely()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        using var clientCts = new CancellationTokenSource();
        _stubFirebase.OnCreateAsync = (_, _) =>
        {
            // Simulate client disconnecting while Firebase create is in flight
            clientCts.Cancel();
            return Task.CompletedTask;
        };

        using var scope = CreateScope();
        var service = scope.ServiceProvider.GetRequiredService<AdminUserService>();
        var created = await service.CreateAsync(
            "RootAdmin",
            new CreateAdminUserRequest
            {
                Email = "disconnect.safe@travelmate.test",
                Password = "Password1",
                Name = "Disconnect Safe",
                Role = "user"
            },
            clientCts.Token);

        Assert.False(string.IsNullOrWhiteSpace(created.Uid));
        Assert.Empty(_stubFirebase.DeleteCalls);

        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var persisted = await db.Users.SingleAsync(u => u.Uid == created.Uid);
        Assert.Equal("disconnect.safe@travelmate.test", persisted.Email);
        Assert.Equal("user", persisted.Role);
    }

    [Fact]
    public async Task ClientCancelledBeforeFirebaseCreate_AbortsWithoutCallingFirebaseOrPersisting()
    {
        await SeedUsersAsync(User("RootAdmin", role: "admin"));

        using var cancelled = new CancellationTokenSource();
        cancelled.Cancel();

        using var scope = CreateScope();
        var service = scope.ServiceProvider.GetRequiredService<AdminUserService>();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() =>
            service.CreateAsync(
                "RootAdmin",
                new CreateAdminUserRequest
                {
                    Email = "pre.cancelled@travelmate.test",
                    Password = "Password1",
                    Name = "Pre Cancelled",
                    Role = "user"
                },
                cancelled.Token));

        Assert.Empty(_stubFirebase.CreateCalls);
        Assert.Empty(_stubFirebase.DeleteCalls);
    }

    private async Task AssertRecoveryAsync(HttpResponseMessage response, string uid, string email, string password)
    {
        Assert.Equal(HttpStatusCode.ServiceUnavailable, response.StatusCode);
        var body = await response.Content.ReadAsStringAsync();
        using var doc = JsonDocument.Parse(body);
        Assert.Equal("provisioning_recovery_required", doc.RootElement.GetProperty("code").GetString());
        Assert.Equal(uid, doc.RootElement.GetProperty("recoveryId").GetString());
        var logsAndBody = body + "\n" + string.Join("\n", _logProvider.Messages);
        Assert.DoesNotContain(email, logsAndBody, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain(password, logsAndBody, StringComparison.Ordinal);
    }

    private async Task InstallRejectingInsertTriggerAsync()
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        await db.Database.ExecuteSqlRawAsync(
            """
            CREATE TRIGGER TR_Reject_Test_Insert
            BEFORE INSERT ON Users
            BEGIN
                SELECT RAISE(ABORT, 'simulated_sql_failure');
            END;
            """);
    }

    private async Task<HttpResponseMessage> SendCreateAsync(
        string? actorUid, string email, string password, string name, string role)
    {
        var json = JsonSerializer.Serialize(new { email, password, name, role });
        return await SendRawJsonAsync(actorUid, json);
    }

    private async Task<HttpResponseMessage> SendRawJsonAsync(string? actorUid, string jsonBody)
    {
        using var request = new HttpRequestMessage(HttpMethod.Post, Endpoint);
        if (actorUid is not null)
            request.Headers.Add("X-Dev-Uid", actorUid);
        request.Content = new StringContent(jsonBody, System.Text.Encoding.UTF8, "application/json");
        return await Client.SendAsync(request);
    }

    private async Task SeedUsersAsync(params AppUser[] users)
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        db.Users.AddRange(users);
        await db.SaveChangesAsync();
    }

    private static AppUser User(string uid, string role = "user", bool isLocked = false) => new()
    {
        Uid = uid,
        Email = $"{uid.ToLowerInvariant()}@travelmate.test",
        Name = uid,
        Role = role,
        IsLocked = isLocked
    };

    private sealed class ProvisioningTransactionInterceptor : DbTransactionInterceptor
    {
        public Func<Task>? BeforeStartAsync { get; set; }
        public bool LoseCommitReply { get; set; }

        public override async ValueTask<InterceptionResult<DbTransaction>> TransactionStartingAsync(
            DbConnection connection, TransactionStartingEventData eventData, InterceptionResult<DbTransaction> result,
            CancellationToken cancellationToken = default)
        {
            if (BeforeStartAsync is not null) await BeforeStartAsync();
            return result;
        }

        public override Task TransactionCommittedAsync(DbTransaction transaction, TransactionEndEventData eventData,
            CancellationToken cancellationToken = default) => LoseCommitReply ? throw new TimeoutException() : Task.CompletedTask;
    }

    private sealed class StubFirebaseUserProvisioner : IFirebaseUserProvisioner
    {
        public List<UserRecordArgs> CreateCalls { get; } = [];
        public List<string> DeleteCalls { get; } = [];
        public Func<UserRecordArgs, CancellationToken, Task>? OnCreateAsync { get; set; }
        public Func<string, CancellationToken, Task>? OnDeleteAsync { get; set; }

        public async Task CreateAsync(UserRecordArgs args, CancellationToken cancellationToken)
        {
            CreateCalls.Add(args);
            if (OnCreateAsync is not null)
                await OnCreateAsync(args, cancellationToken);
        }

        public async Task DeleteCreatedAsync(string uid, CancellationToken cancellationToken)
        {
            DeleteCalls.Add(uid);
            if (OnDeleteAsync is not null)
                await OnDeleteAsync(uid, cancellationToken);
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
                lock (messages)
                {
                    messages.Add(formatter(state, exception));
                }
            }
        }
    }
}
