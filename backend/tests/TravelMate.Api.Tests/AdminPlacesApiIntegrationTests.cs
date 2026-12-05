using System.Net;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Nodes;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Diagnostics;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.DTOs.Places;
using TravelMate.Api.DTOs.Planner;
using TravelMate.Api.DTOs.Trips;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Tests;

public sealed class AdminPlacesApiIntegrationTests : AuthenticatedApiTestBase
{
    private const string Endpoint = "/api/admin/places";
    private const string Admin = "CatalogEditor", Owner = "TripOwner";
    // AuthenticatedApiTestBase configures the synthetic demo cloud and travelmate root.
    private const string AdminPlaceImage = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/places/CatalogEditor/beach_fixture.jpg";
    private readonly RecordingGemini _gemini = new();
    private readonly BeforeSave _race = new();

    protected override void ConfigureTestServices(IServiceCollection services)
    {
        services.RemoveAll<IGeminiClient>();
        services.AddSingleton<IGeminiClient>(_gemini);
        services.ConfigureDbContext<TravelMateDbContext>(options => options.AddInterceptors(_race));
    }

    private async Task SeedUsersAsync()
    {
        using var scope = CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        foreach (var (uid, role) in new[] { (Admin, "admin"), (Owner, "user") })
            db.Users.Add(new AppUser { Uid = uid, Name = uid, Role = role, Email = uid + "@example.org" });
        await db.SaveChangesAsync();
    }

    private static JsonObject PlaceInput(string? id = "dest_1") => new()
    {
        ["id"] = id, ["name"] = "Bãi biển Mỹ Khê", ["description"] = "Bãi biển cát trắng tại Đà Nẵng.",
        ["category"] = "beach", ["regionId"] = "da_nang", ["regionName"] = "Đà Nẵng", ["countryCode"] = "VN",
        ["latitude"] = 16.0592, ["longitude"] = 108.2484, ["verifiedOn"] = "2024-01-31",
        ["sourceUrl"] = "https://en.wikipedia.org/wiki/My_Khe_Beach"
    };

    private async Task<HttpResponseMessage> Request(HttpMethod method, string path, object? body = null, string? uid = Admin)
    {
        using var req = new HttpRequestMessage(method, path);
        if (uid is not null) req.Headers.Add("X-Dev-Uid", uid);
        if (body is not null) req.Content = JsonContent.Create(body);
        return await Client.SendAsync(req);
    }

    private async Task<T> Read<T>(HttpMethod method, string path, object? body = null, string? uid = Admin,
        HttpStatusCode status = HttpStatusCode.OK)
    {
        using var response = await Request(method, path, body, uid);
        Assert.Equal(status, response.StatusCode);
        if (path.StartsWith("/api/admin/")) Assert.True(response.Headers.CacheControl?.NoStore);
        return (await response.Content.ReadFromJsonAsync<T>())!;
    }

    private Task<AdminPlaceResponse> CreatePlace(JsonObject input) =>
        Read<AdminPlaceResponse>(HttpMethod.Post, Endpoint, input, status: HttpStatusCode.Created);

    private Task<AdminPlaceResponse> Visibility(AdminPlaceResponse p, bool isHidden) =>
        Read<AdminPlaceResponse>(HttpMethod.Put, $"{Endpoint}/{p.Id}/visibility", new { isHidden, p.Version });

    private static async Task AssertConflict(HttpResponseMessage response, string code)
    {
        using (response)
        {
            Assert.Equal(HttpStatusCode.Conflict, response.StatusCode);
            Assert.Equal(code, (await response.Content.ReadFromJsonAsync<JsonElement>()).GetProperty("code").GetString());
        }
    }

    [Fact]
    public async Task AllAdminPlaceActions_RequireAnAuthenticatedSqlAdmin()
    {
        await SeedUsersAsync();
        foreach (var (method, path) in new[] { (HttpMethod.Get, Endpoint), (HttpMethod.Get, Endpoint + "/dest_1"),
            (HttpMethod.Post, Endpoint), (HttpMethod.Put, Endpoint + "/dest_1"), (HttpMethod.Put, Endpoint + "/dest_1/visibility") })
        {
            using var guest = await Request(method, path, uid: null);
            Assert.Equal(HttpStatusCode.Unauthorized, guest.StatusCode);
            using var user = await Request(method, path, uid: Owner);
            Assert.Equal(HttpStatusCode.Forbidden, user.StatusCode);
        }
    }

    [Fact]
    public async Task HideEditAndRestore_UpdatesDiscoveryPlannerAndCounts_ButPreservesSavedTripSnapshots()
    {
        await SeedUsersAsync();
        var input = PlaceInput();
        input["imageUrl"] = AdminPlaceImage;
        input["imageSourceUrl"] = "https://example.org/credits";
        input["imageCredit"] = "Fixture contributor";
        input["imageLicense"] = "CC BY-SA 4.0";
        var place = await CreatePlace(input);
        Assert.Equal("dest_1", place.Id);
        Assert.False(place.IsHidden);
        Assert.EndsWith("Z", place.Version);
        Assert.Equal(AdminPlaceImage, place.ImageUrl);
        Assert.Equal("https://example.org/credits", place.ImageSourceUrl);
        Assert.Equal("Fixture contributor", place.ImageCredit);
        Assert.Equal("CC BY-SA 4.0", place.ImageLicense);

        // A second candidate keeps the planner callable while dest_1 is hidden.
        // A separate, single-place region checks that an entirely hidden region disappears.
        var marketInput = PlaceInput("cho_han");
        marketInput["name"] = "Chợ Hàn";
        marketInput["category"] = "food";
        var market = await CreatePlace(marketInput);
        var bayInput = PlaceInput("nha_trang_bay");
        bayInput["regionId"] = "nha_trang";
        bayInput["regionName"] = "Nha Trang";
        var bay = await CreatePlace(bayInput);

        async Task AssertDiscovery(bool visible, AdminPlaceResponse? current = null)
        {
            current ??= place;
            var search = await Client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=my%20khe&regionId=da_nang");
            Assert.Equal(visible, search!.Items.Any(p => p.Id == place.Id));
            using var detail = await Client.GetAsync($"/api/places/{place.Id}");
            Assert.Equal(visible ? HttpStatusCode.OK : HttpStatusCode.NotFound, detail.StatusCode);
            var regions = await Client.GetFromJsonAsync<PlaceRegionResponse[]>("/api/places/regions");
            Assert.Contains(regions!, r => r.Id == "da_nang");
            Assert.Equal(visible, regions!.Any(r => r.Id == bay.RegionId));
            var nearby = await Read<PlacePageResponse>(HttpMethod.Post, "/api/places/nearby",
                new { current.Latitude, current.Longitude, radiusKm = 1 }, uid: null);
            Assert.Equal(visible, nearby.Items.Any(p => p.Id == place.Id));
            var plan = await Read<PlannerResponse>(HttpMethod.Post, "/api/planner/generate", new
            {
                regionId = "da_nang", days = 1, people = 1, budget = 1000, pace = "balanced", interests = Array.Empty<string>()
            }, uid: null);
            Assert.Contains(market.Id, _gemini.Candidates);
            Assert.Equal(visible, _gemini.Candidates.Contains(place.Id));
            Assert.Equal(visible, plan.Stops.Any(s => s.Place.Id == place.Id));
            var overview = await Read<AdminOverviewResponse>(HttpMethod.Get, "/api/admin/overview");
            Assert.Equal(visible ? 3 : 1, overview.PlaceCount);
            Assert.Equal(visible ? 2 : 0, overview.Categories.Single(c => c.Code == "beach").Count);
            Assert.Equal(1, overview.Categories.Single(c => c.Code == "food").Count);
        }

        await AssertDiscovery(true);
        var trips = new List<TripResponse>();
        foreach (var endedOn in new string?[] { null, "2024-02-02" })
        {
            trips.Add(await Read<TripResponse>(HttpMethod.Post, "/api/trips", new
            {
                name = "Biển", destinationId = place.RegionId, destinationName = place.RegionName,
                startDate = "2024-02-01", endDate = "2024-02-04", endedOn, budget = 1000, people = 1,
                travelType = "solo", interests = new[] { "beach" }, pace = "balanced",
                stops = new[] { new { position = 0, title = place.Name, place.Category, place.ImageUrl,
                    cost = 500, day = 0, time = "09:00", place.Description, placeId = place.Id, place.Latitude, place.Longitude } }
            }, Owner, HttpStatusCode.Created));
        }

        async Task AssertSavedTripSnapshots()
        {
            foreach (var saved in trips)
            {
                var loaded = await Read<TripResponse>(HttpMethod.Get, $"/api/trips/{saved.Id}", uid: Owner);
                Assert.Equal(saved.OwnerUid, loaded.OwnerUid);
                Assert.Equal(saved.Name, loaded.Name);
                Assert.Equal(saved.DestinationId, loaded.DestinationId);
                Assert.Equal(saved.DestinationName, loaded.DestinationName);
                Assert.Equal(saved.Budget, loaded.Budget);
                Assert.Equal(saved.People, loaded.People);
                Assert.Equal(saved.TravelType, loaded.TravelType);
                Assert.Equal(saved.Interests, loaded.Interests);
                Assert.Equal(saved.Pace, loaded.Pace);
                Assert.Equal(saved.CoverImageUrl, loaded.CoverImageUrl);
                Assert.Equal(saved.StartDate, loaded.StartDate);
                Assert.Equal(saved.EndDate, loaded.EndDate);
                Assert.Equal(saved.EndedOn, loaded.EndedOn);
                Assert.Equal(saved.UpdatedAt.Ticks, loaded.UpdatedAt.Ticks);
                var snapshot = Assert.Single(loaded.Stops);
                Assert.Equal(Assert.Single(saved.Stops), snapshot);
                Assert.Equal(place.Id, snapshot.PlaceId);
                Assert.Equal(place.Name, snapshot.Title);
                Assert.Equal(place.Description, snapshot.Description);
                Assert.Equal(place.ImageUrl, snapshot.ImageUrl);
                Assert.Equal(place.Latitude, snapshot.Latitude);
                Assert.Equal(place.Longitude, snapshot.Longitude);
                Assert.Equal(saved.Expenses, loaded.Expenses);
            }
        }

        var hidden = await Visibility(place, true);
        var hiddenBay = await Visibility(bay, true);
        Assert.True(hidden.IsHidden);
        Assert.NotEqual(place.Version, hidden.Version);
        Assert.Equal(hidden, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{place.Id}"));
        await AssertDiscovery(false);
        await AssertSavedTripSnapshots();

        // Neither a body-supplied ID nor a visibility flag can be applied by a content edit.
        input["id"] = "replacement_id";
        input["isHidden"] = false;
        input["version"] = hidden.Version;
        input["name"] = "Bãi biển Mỹ Khê mới";
        input["description"] = "Nội dung danh mục đã thay đổi, không phải bản chụp chuyến đi.";
        input["latitude"] = 16.0692;
        input["longitude"] = 108.2584;
        input["imageUrl"] = input["imageSourceUrl"] = input["imageCredit"] = input["imageLicense"] = null;
        var edited = await Read<AdminPlaceResponse>(HttpMethod.Put, $"{Endpoint}/{place.Id}", input);
        Assert.Equal(place.Id, edited.Id);
        Assert.True(edited.IsHidden);
        Assert.NotEqual(place.Latitude, edited.Latitude);
        Assert.NotEqual(place.Longitude, edited.Longitude);
        Assert.Null(edited.ImageUrl);
        Assert.Null(edited.ImageSourceUrl);
        Assert.Null(edited.ImageCredit);
        Assert.Null(edited.ImageLicense);
        await AssertDiscovery(false, edited);
        var hiddenPage = await Read<AdminPlacePageResponse>(HttpMethod.Get,
            Endpoint + "?q=khe%20moi&regionId=da_nang&category=beach&visibility=hidden");
        Assert.Equal(edited, Assert.Single(hiddenPage.Items));
        var activePage = await Read<AdminPlacePageResponse>(HttpMethod.Get, Endpoint + "?visibility=active");
        Assert.Equal(market, Assert.Single(activePage.Items));
        var allPage = await Read<AdminPlacePageResponse>(HttpMethod.Get, Endpoint + "?visibility=all&page=1&pageSize=2");
        Assert.Equal((1, 2, true, 2), (allPage.Page, allPage.PageSize, allPage.HasMore, allPage.Items.Count));

        await AssertSavedTripSnapshots();
        // The old catalog photo is still referenced by both saved trips, so editing the
        // catalog must not remove the underlying image even though the place cleared it.
        Assert.Empty(FakeCloudinary.DeletedPublicIds);

        var restored = await Visibility(edited, false);
        await Visibility(hiddenBay, false);
        Assert.Equal("Bãi biển Mỹ Khê mới", restored.Name);
        Assert.Equal(edited.Latitude, restored.Latitude);
        Assert.Equal(edited.Longitude, restored.Longitude);
        await AssertDiscovery(true, restored);
        await AssertSavedTripSnapshots();
    }

    [Theory]
    [InlineData("https://example.org/beach.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/places/TripOwner/beach_fixture.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/travelmate/trips/CatalogEditor/beach_fixture.jpg")]
    [InlineData("https://res.cloudinary.com/other-cloud/image/upload/v1/travelmate/places/CatalogEditor/beach_fixture.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/v1/other-root/places/CatalogEditor/beach_fixture.jpg")]
    [InlineData("https://res.cloudinary.com/demo/image/upload/c_fill,w_300/v1/travelmate/places/CatalogEditor/beach_fixture.jpg")]
    public async Task NewImages_RejectExternalOrNonOwnedCanonicalUrls_OnCreateAndReplacement(string imageUrl)
    {
        await SeedUsersAsync();
        var input = PlaceInput();
        input["imageUrl"] = imageUrl;
        // Complete, valid attribution ensures these requests fail on ownership, not missing metadata.
        input["imageSourceUrl"] = "https://example.org/credits";
        input["imageCredit"] = "Fixture contributor";
        input["imageLicense"] = "CC BY-SA 4.0";
        using (var rejectedCreate = await Request(HttpMethod.Post, Endpoint, input))
            Assert.Equal(HttpStatusCode.BadRequest, rejectedCreate.StatusCode);
        Assert.Empty((await Read<AdminPlacePageResponse>(HttpMethod.Get, Endpoint)).Items);

        var originalInput = PlaceInput();
        originalInput["imageUrl"] = AdminPlaceImage;
        originalInput["imageSourceUrl"] = "https://example.org/original-credits";
        originalInput["imageCredit"] = "Original fixture contributor";
        originalInput["imageLicense"] = "CC BY-SA 4.0";
        var original = await CreatePlace(originalInput);
        Assert.Equal(AdminPlaceImage, original.ImageUrl);
        input["version"] = original.Version;
        input["name"] = "Must not persist with rejected image";
        using (var rejectedUpdate = await Request(HttpMethod.Put, $"{Endpoint}/{original.Id}", input))
            Assert.Equal(HttpStatusCode.BadRequest, rejectedUpdate.StatusCode);
        Assert.Equal(original, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{original.Id}"));
        Assert.Empty(FakeCloudinary.DeletedPublicIds);
    }

    [Fact]
    public async Task OwnCanonicalPlaceImages_AreAcceptedWithAttribution_OnCreateAndReplacement()
    {
        await SeedUsersAsync();
        var input = PlaceInput();
        input["imageUrl"] = AdminPlaceImage;
        input["imageSourceUrl"] = "https://example.org/credits";
        input["imageCredit"] = "Fixture contributor";
        input["imageLicense"] = "CC BY-SA 4.0";
        var created = await CreatePlace(input);
        Assert.Equal(AdminPlaceImage, created.ImageUrl);
        Assert.Equal("https://example.org/credits", created.ImageSourceUrl);
        Assert.Equal("Fixture contributor", created.ImageCredit);
        Assert.Equal("CC BY-SA 4.0", created.ImageLicense);
        Assert.Equal(created, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{created.Id}"));

        var replacement = AdminPlaceImage.Replace("beach_fixture.jpg", "replacement_fixture.webp", StringComparison.Ordinal);
        input["version"] = created.Version;
        input["imageUrl"] = replacement;
        input["imageSourceUrl"] = "https://example.org/replacement-credits";
        input["imageCredit"] = "Replacement contributor";
        input["imageLicense"] = "CC BY 4.0";
        var updated = await Read<AdminPlaceResponse>(HttpMethod.Put, $"{Endpoint}/{created.Id}", input);
        Assert.Equal(replacement, updated.ImageUrl);
        Assert.Equal("https://example.org/replacement-credits", updated.ImageSourceUrl);
        Assert.Equal("Replacement contributor", updated.ImageCredit);
        Assert.Equal("CC BY 4.0", updated.ImageLicense);
        Assert.Equal(updated, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{created.Id}"));
    }

    [Fact]
    public async Task UnchangedLegacyExternalImage_PreservesAttributionDuringContentEdit_AndCannotLoseCredits()
    {
        await SeedUsersAsync();
        // Legacy/imported URLs are seeded in SQLite: the create API must not accept new external images.
        using (var scope = CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            db.Places.Add(new Place
            {
                Id = "legacy_beach", Name = "Bãi biển Mỹ Khê", Description = "Mô tả từ danh mục cũ.",
                Category = "beach", RegionId = "da_nang", RegionName = "Đà Nẵng", CountryCode = "VN",
                Latitude = 16.0592, Longitude = 108.2484, VerifiedOn = new DateOnly(2024, 1, 31),
                SourceUrl = "https://en.wikipedia.org/wiki/My_Khe_Beach",
                ImageUrl = "https://example.org/legacy-beach.jpg", ImageSourceUrl = "https://example.org/legacy-credits",
                ImageCredit = "Legacy contributor", ImageLicense = "CC BY-SA 4.0"
            });
            await db.SaveChangesAsync();
        }
        var legacy = await Read<AdminPlaceResponse>(HttpMethod.Get, Endpoint + "/legacy_beach");
        var input = PlaceInput(legacy.Id);
        input["version"] = legacy.Version;
        input["name"] = "Tên mới, ảnh cũ";
        input["imageUrl"] = legacy.ImageUrl;
        input["imageSourceUrl"] = legacy.ImageSourceUrl;
        input["imageCredit"] = legacy.ImageCredit;
        input["imageLicense"] = legacy.ImageLicense;
        var edited = await Read<AdminPlaceResponse>(HttpMethod.Put, $"{Endpoint}/{legacy.Id}", input);
        Assert.Equal("Tên mới, ảnh cũ", edited.Name);
        Assert.Equal(legacy.ImageUrl, edited.ImageUrl);
        Assert.Equal(legacy.ImageSourceUrl, edited.ImageSourceUrl);
        Assert.Equal(legacy.ImageCredit, edited.ImageCredit);
        Assert.Equal(legacy.ImageLicense, edited.ImageLicense);
        Assert.Equal(edited, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{legacy.Id}"));

        input["version"] = edited.Version;
        input["imageSourceUrl"] = input["imageCredit"] = input["imageLicense"] = null;
        using (var rejected = await Request(HttpMethod.Put, $"{Endpoint}/{legacy.Id}", input))
            Assert.Equal(HttpStatusCode.BadRequest, rejected.StatusCode);
        Assert.Equal(edited, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{legacy.Id}"));
        Assert.Empty(FakeCloudinary.DeletedPublicIds);
    }

    [Fact]
    public async Task DuplicateIdsAndStaleVersions_ReturnSpecificConflicts_AndMissingResourcesReturn404()
    {
        await SeedUsersAsync();
        var input = PlaceInput("   ");
        var place = await CreatePlace(input);
        Assert.StartsWith("place_", place.Id);
        input["id"] = place.Id;
        await AssertConflict(await Request(HttpMethod.Post, Endpoint, input), "place_id_conflict");

        var path = $"{Endpoint}/{place.Id}";
        input["version"] = place.Version;
        input["name"] = "New name";
        var updated = await Read<AdminPlaceResponse>(HttpMethod.Put, path, input);
        Assert.NotEqual(place.Version, updated.Version);
        await AssertConflict(await Request(HttpMethod.Put, path, input), "place_version_conflict");
        foreach (var version in new[] { place.Version, updated.Version + " " })
            await AssertConflict(await Request(HttpMethod.Put, path + "/visibility", new { isHidden = true, version }), "place_version_conflict");

        // Another writer commits after the version check and before this HTTP request's EF UPDATE.
        _race.Action = async () =>
        {
            using var other = CreateScope();
            var db = other.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var row = await db.Places.SingleAsync();
            row.Name = "Concurrent edit";
            row.UpdatedAt = row.UpdatedAt.AddSeconds(1);
            await db.SaveChangesAsync();
        };
        await AssertConflict(await Request(HttpMethod.Put, path + "/visibility", new { isHidden = true, updated.Version }), "place_version_conflict");
        var winner = await Read<AdminPlaceResponse>(HttpMethod.Get, path);
        Assert.Equal("Concurrent edit", winner.Name);
        Assert.False(winner.IsHidden);

        using var missing = await Request(HttpMethod.Get, Endpoint + "/missing");
        Assert.Equal(HttpStatusCode.NotFound, missing.StatusCode);
        using var missingEdit = await Request(HttpMethod.Put, Endpoint + "/missing", input);
        Assert.Equal(HttpStatusCode.NotFound, missingEdit.StatusCode);
        using var missingToggle = await Request(HttpMethod.Put, Endpoint + "/missing/visibility", new { isHidden = true, winner.Version });
        Assert.Equal(HttpStatusCode.NotFound, missingToggle.StatusCode);
    }

    [Fact]
    public async Task InvalidInputs_Return400AndAreNotPersisted()
    {
        await SeedUsersAsync();
        var invalidFields = new (string Key, JsonNode? Value)[]
        {
            ("latitude", 91), ("longitude", -181), ("latitude", null), ("longitude", "NaN"),
            ("sourceUrl", "https://localhost/place"), ("sourceUrl", "https://user:password@example.org/place"),
            ("name", "bad\u0000name"), ("description", "bad\u0007description"),
            ("sourceUrl", "http://example.org/place"), ("sourceUrl", "/relative"), ("sourceUrl", "https://example.org/" + new string('x', 500)),
            ("verifiedOn", "9999-12-31"), ("verifiedOn", "1999-12-31"), ("verifiedOn", "2024-1-1"),
            ("imageUrl", "https://example.org/pic.jpg"), ("imageLicense", "CC BY"), ("category", "Temple"), ("category", " beach"),
            ("id", "x"), ("id", "Bad_ID"), ("regionId", "da nang"), ("countryCode", "VΝ"), ("countryCode", "vn"),
            ("name", " "), ("name", new string('x', 201)), ("description", new string('x', 2001)), ("regionName", new string('x', 151))
        };
        foreach (var (key, value) in invalidFields)
        {
            var input = PlaceInput();
            input[key] = value;
            using var res = await Request(HttpMethod.Post, Endpoint, input);
            Assert.Equal(HttpStatusCode.BadRequest, res.StatusCode);
        }
        var origin = PlaceInput();
        origin["latitude"] = 0;
        origin["longitude"] = 0;
        using var atOrigin = await Request(HttpMethod.Post, Endpoint, origin);
        Assert.Equal(HttpStatusCode.BadRequest, atOrigin.StatusCode);
        using var badFilter = await Request(HttpMethod.Get, Endpoint + "?visibility=deleted");
        Assert.Equal(HttpStatusCode.BadRequest, badFilter.StatusCode);
        Assert.Empty((await Read<AdminPlacePageResponse>(HttpMethod.Get, Endpoint)).Items);
    }

    private sealed class RecordingGemini : IGeminiClient
    {
        public string[] Candidates { get; private set; } = [];
        public Task<IReadOnlyList<GeminiStop>> GenerateAsync(PlannerPreferences preferences,
            IReadOnlyList<PlannerCandidate> candidates, CancellationToken token)
        {
            Candidates = candidates.Select(c => c.Id).ToArray();
            return Task.FromResult<IReadOnlyList<GeminiStop>>(Candidates.Select((id, i) => new GeminiStop(0, $"{9+i:00}:00", id)).ToArray());
        }
    }

    private sealed class BeforeSave : SaveChangesInterceptor
    {
        public Func<Task>? Action { get; set; }
        public override async ValueTask<InterceptionResult<int>> SavingChangesAsync(DbContextEventData eventData,
            InterceptionResult<int> result, CancellationToken cancellationToken = default)
        {
            if (Action is { } action)
            {
                Action = null;
                await action();
            }
            return result;
        }
    }
}
