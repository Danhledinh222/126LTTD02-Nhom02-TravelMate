using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Diagnostics;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.DTOs.Trips;
using TravelMate.Api.Entities;
using TravelMate.Api.Services;
using TravelMate.Api.Tests.Fakes;

namespace TravelMate.Api.Tests;

public sealed class MediaCleanupAndServiceTests : IDisposable
{
    private readonly SqliteConnection _connection;
    private readonly IConfiguration _configuration;

    public MediaCleanupAndServiceTests()
    {
        _connection = new SqliteConnection("DataSource=:memory:");
        _connection.Open();
        _connection.CreateCollation("Latin1_General_100_BIN2", StringComparer.Ordinal.Compare);

        _configuration = new ConfigurationBuilder()
            .AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["Cloudinary:CloudName"]    = "demo",
                ["Cloudinary:FolderPrefix"] = "travelmate"
            })
            .Build();
    }

    public void Dispose() => _connection.Dispose();

    private TravelMateDbContext CreateContext(params IInterceptor[] interceptors)
    {
        var builder = new DbContextOptionsBuilder<TravelMateDbContext>()
            .UseSqlite(_connection);
        if (interceptors.Length > 0)
            builder.AddInterceptors(interceptors);

        var db = new TravelMateDbContext(builder.Options);
        db.Database.EnsureCreated();
        return db;
    }

    private static string OwnedUrl(string uid, string folder, string assetName, string version = "v1") =>
        $"https://res.cloudinary.com/demo/image/upload/{version}/travelmate/{folder}/{uid}/{assetName}.jpg";

    private static UpsertTripRequest MakeTripRequest(
        string? coverUrl,
        params (Guid? Id, string? ImageUrl)[] stops)
    {
        var stopRequests = stops.Select((s, index) => new UpsertStopRequest(
            Id: s.Id,
            Position: index,
            Title: $"Stop {index}",
            Category: "food",
            ImageName: null,
            ImageUrl: s.ImageUrl,
            Cost: 0,
            Day: 0,
            Time: "09:00",
            Description: string.Empty,
            PlaceId: null)).ToList();

        return new UpsertTripRequest(
            Name: "Test Trip",
            DestinationId: "da-nang",
            DestinationName: "Da Nang",
            StartDate: "2027-01-10",
            EndDate: "2027-01-12",
            EndedOn: null,
            CoverImageUrl: coverUrl,
            Budget: 1_000_000,
            People: 2,
            TravelType: "friends",
            Interests: ["food"],
            Pace: "balanced",
            Stops: stopRequests,
            Expenses: []);
    }

    [Fact]
    public async Task TripUpdateAndDelete_CleansOnlyUnreferencedOwnedAssets_AndDeduplicates()
    {
        await using var db = CreateContext();
        var fakeCloudinary = new FakeCloudinaryService();
        var cleanup        = new MediaCleanupService(db, fakeCloudinary, _configuration, NullLogger<MediaCleanupService>.Instance);
        var tripService    = new TripService(db, cleanup);

        var cover1    = OwnedUrl("userA", "trips", "cover1");
        var stopShared = OwnedUrl("userA", "stops", "shared");
        var stopOld   = OwnedUrl("userA", "stops", "oldstop");
        var external  = "https://images.example.com/stock/beach.jpg";
        var otherUser = OwnedUrl("userB", "trips", "foreign");

        db.Users.AddRange(
            new AppUser { Uid = "userA", Email = "a@example.com", Name = "User A", AvatarUrl = stopShared },
            new AppUser { Uid = "userB", Email = "b@example.com", Name = "User B" });
        await db.SaveChangesAsync();

        // Trip 2 (also owned by userA) and a trip owned by userB reference cover1 (including transformed delivery URL)
        var cover1Transformed = "https://res.cloudinary.com/demo/image/upload/w_200,h_200/v99/travelmate/trips/userA/cover1.webp?q=80";
        var trip2 = await tripService.CreateAsync("userA", MakeTripRequest(cover1));
        await tripService.CreateAsync("userB", MakeTripRequest(otherUser, (null, cover1Transformed)));

        // Trip 1 has cover1, duplicated stopOld, stopShared (also userA's avatar), and external/otherUser URLs
        var trip1 = await tripService.CreateAsync(
            "userA",
            MakeTripRequest(cover1, (null, stopOld), (null, stopOld), (null, stopShared), (null, external), (null, otherUser)));

        // Update Trip 1 to remove cover1, stopOld, stopShared, external, otherUser -> only stopOld should be deleted once!
        var cover2 = OwnedUrl("userA", "trips", "cover2");
        await tripService.UpdateAsync("userA", trip1.Id, MakeTripRequest(cover2));

        Assert.Single(fakeCloudinary.DeleteBatchCalls);
        Assert.Equal(["travelmate/stops/userA/oldstop"], fakeCloudinary.DeletedPublicIds);

        // Now delete Trip 1 (which only has cover2) -> cover2 should be deleted
        await tripService.DeleteAsync("userA", trip1.Id);
        Assert.Equal(["travelmate/stops/userA/oldstop", "travelmate/trips/userA/cover2"], fakeCloudinary.DeletedPublicIds);

        // Delete Trip 2 (which has cover1, still referenced by userB's stop!) -> cover1 MUST NOT be deleted
        await tripService.DeleteAsync("userA", trip2.Id);
        Assert.Equal(2, fakeCloudinary.DeleteBatchCalls.Count);
    }

    [Fact]
    public async Task TripDelete_ExecutesCleanupWithFreshToken_EvenIfRequestTokenIsCancelledAfterSql()
    {
        using var requestCts = new CancellationTokenSource();
        var interceptor = new CancelAfterSaveInterceptor(requestCts);
        await using var db = CreateContext(interceptor);
        var fakeCloudinary = new FakeCloudinaryService();
        var cleanup        = new MediaCleanupService(db, fakeCloudinary, _configuration, NullLogger<MediaCleanupService>.Instance);
        var tripService    = new TripService(db, cleanup);

        db.Users.Add(new AppUser { Uid = "userA", Email = "a@example.com", Name = "User A" });
        await db.SaveChangesAsync();

        var cover = OwnedUrl("userA", "trips", "cover_abort");
        var trip  = await tripService.CreateAsync("userA", MakeTripRequest(cover));

        interceptor.Armed = true;
        await tripService.DeleteAsync("userA", trip.Id, requestCts.Token);

        Assert.True(requestCts.IsCancellationRequested);
        var call = Assert.Single(fakeCloudinary.DeleteBatchCalls);
        Assert.False(call.WasTokenCancelled);
        Assert.Equal(["travelmate/trips/userA/cover_abort"], call.PublicIds);
    }

    [Fact]
    public async Task CleanupFailure_IsBestEffort_AndDoesNotFailCommittedSqlOperation()
    {
        await using var db = CreateContext();
        var fakeCloudinary = new FakeCloudinaryService { ExceptionToThrow = new HttpRequestException("Cloudinary down") };
        var cleanup        = new MediaCleanupService(db, fakeCloudinary, _configuration, NullLogger<MediaCleanupService>.Instance);
        var tripService    = new TripService(db, cleanup);

        db.Users.Add(new AppUser { Uid = "userA", Email = "a@example.com", Name = "User A" });
        await db.SaveChangesAsync();

        var trip = await tripService.CreateAsync("userA", MakeTripRequest(OwnedUrl("userA", "trips", "cover")));
        await tripService.DeleteAsync("userA", trip.Id);

        Assert.Empty(await db.Trips.ToListAsync());
    }

    [Fact]
    public async Task AuthService_LoginIgnoresPictureAndLegacyAvatar_AndPreservesEditedProfile()
    {
        await using var db = CreateContext();
        var fakeCloudinary = new FakeCloudinaryService();
        var cleanup        = new MediaCleanupService(db, fakeCloudinary, _configuration, NullLogger<MediaCleanupService>.Instance);
        var authService    = new AuthService(db, cleanup, _configuration);

        var created = await authService.SyncCurrentUserAsync(
            uid: "userA",
            email: "a@example.com",
            displayName: "Google Display",
            pictureUrl: "https://lh3.googleusercontent.com/a/google-pic=s96-c",
            request: new LoginRequest("Google Display", "https://lh3.googleusercontent.com/a/legacy=s96-c"));

        Assert.Equal("Google Display", created.Name);
        Assert.Null(created.Location);
        Assert.Null(created.AvatarUrl);

        var avatar1 = OwnedUrl("userA", "avatars", "av1");
        var updated = await authService.UpdateProfileAsync(
            "userA",
            new UpdateProfileRequest { Name = "Custom Name", Location = "  Da Nang  ", AvatarUrl = avatar1 });

        Assert.Equal("Custom Name", updated.Name);
        Assert.Equal("Da Nang", updated.Location);
        Assert.Equal(avatar1, updated.AvatarUrl);

        // Re-login with different claims/request body must NOT overwrite Name, Location, or AvatarUrl
        var relogin = await authService.SyncCurrentUserAsync(
            uid: "userA",
            email: "a@example.com",
            displayName: "New Google Name",
            pictureUrl: "https://lh3.googleusercontent.com/a/new-pic=s96-c",
            request: new LoginRequest("Clobber", OwnedUrl("userA", "avatars", "av2")));

        Assert.Equal("Custom Name", relogin.Name);
        Assert.Equal("Da Nang", relogin.Location);
        Assert.Equal(avatar1, relogin.AvatarUrl);
        Assert.Empty(fakeCloudinary.DeletedPublicIds);
    }

    [Fact]
    public async Task ConcurrentProfileUpdates_DetectConflictAndPreserveActiveAvatar()
    {
        await using var db1 = CreateContext();
        await using var db2 = CreateContext();

        var avatar1 = OwnedUrl("userA", "avatars", "av1");
        var avatar2 = OwnedUrl("userA", "avatars", "av2");

        db1.Users.Add(new AppUser
        {
            Uid       = "userA",
            Email     = "a@example.com",
            Name      = "User A",
            AvatarUrl = avatar1
        });
        await db1.SaveChangesAsync();

        var fake1 = new FakeCloudinaryService();
        var fake2 = new FakeCloudinaryService();
        var auth1 = new AuthService(db1, new MediaCleanupService(db1, fake1, _configuration, NullLogger<MediaCleanupService>.Instance), _configuration);
        var auth2 = new AuthService(db2, new MediaCleanupService(db2, fake2, _configuration, NullLogger<MediaCleanupService>.Instance), _configuration);

        // Both services load the same user version concurrently; db2 tracks stale UpdatedAt
        var loadedBy2 = await db2.Users.FirstAsync(u => u.Uid == "userA");
        Assert.NotNull(loadedBy2);

        // First update commits avatar2 and cleans avatar1
        await auth1.UpdateProfileAsync("userA", new UpdateProfileRequest { Name = "First", AvatarUrl = avatar2 });
        Assert.Equal(["travelmate/avatars/userA/av1"], fake1.DeletedPublicIds);

        // Second update with stale UpdatedAt must fail with 409 Conflict instead of overwriting back to avatar1
        var ex = await Assert.ThrowsAsync<TravelMate.Api.Common.AppServiceException>(() =>
            auth2.UpdateProfileAsync("userA", new UpdateProfileRequest { Name = "Second" }));
        Assert.Equal(409, ex.StatusCode);
        Assert.Empty(fake2.DeletedPublicIds);
    }

    private sealed class CancelAfterSaveInterceptor(CancellationTokenSource cts) : SaveChangesInterceptor
    {
        public bool Armed { get; set; }

        public override ValueTask<int> SavedChangesAsync(
            SaveChangesCompletedEventData eventData,
            int result,
            CancellationToken cancellationToken = default)
        {
            if (Armed)
                cts.Cancel();
            return base.SavedChangesAsync(eventData, result, cancellationToken);
        }
    }
}
