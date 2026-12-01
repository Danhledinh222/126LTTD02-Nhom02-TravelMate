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
    public async Task HideAndRestore_UpdatesDiscoveryPlannerAndCounts_ButNotSavedStopsOrJournals()
    {
        await SeedUsersAsync();
        var input = PlaceInput();
        input["imageUrl"] = "https://example.org/beach.jpg";
        input["imageSourceUrl"] = "https://example.org/credits";
        input["imageCredit"] = "Fixture contributor";
        input["imageLicense"] = "CC BY-SA 4.0";
        var place = await CreatePlace(input);
        Assert.Equal("dest_1", place.Id);
        Assert.False(place.IsHidden);
        Assert.EndsWith("Z", place.Version);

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

        async Task AssertDiscovery(bool visible)
        {
            var search = await Client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=my%20khe&regionId=da_nang");
            Assert.Equal(visible, search!.Items.Any(p => p.Id == place.Id));
            using var detail = await Client.GetAsync($"/api/places/{place.Id}");
            Assert.Equal(visible ? HttpStatusCode.OK : HttpStatusCode.NotFound, detail.StatusCode);
            var regions = await Client.GetFromJsonAsync<PlaceRegionResponse[]>("/api/places/regions");
            Assert.Contains(regions!, r => r.Id == "da_nang");
            Assert.Equal(visible, regions!.Any(r => r.Id == bay.RegionId));
            var nearby = await Read<PlacePageResponse>(HttpMethod.Post, "/api/places/nearby",
                new { place.Latitude, place.Longitude, radiusKm = 1 }, uid: null);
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

        var hidden = await Visibility(place, true);
        var hiddenBay = await Visibility(bay, true);
        Assert.True(hidden.IsHidden);
        Assert.NotEqual(place.Version, hidden.Version);
        Assert.Equal(hidden, await Read<AdminPlaceResponse>(HttpMethod.Get, $"{Endpoint}/{place.Id}"));
        await AssertDiscovery(false);

        // Neither a body-supplied ID nor a visibility flag can be applied by a content edit.
        input["id"] = "replacement_id";
        input["isHidden"] = false;
        input["version"] = hidden.Version;
        input["name"] = "Bãi biển Mỹ Khê mới";
        input["imageUrl"] = input["imageSourceUrl"] = input["imageCredit"] = input["imageLicense"] = null;
        var edited = await Read<AdminPlaceResponse>(HttpMethod.Put, $"{Endpoint}/{place.Id}", input);
        Assert.Equal(place.Id, edited.Id);
        Assert.True(edited.IsHidden);
        Assert.Null(edited.ImageCredit);
        var hiddenPage = await Read<AdminPlacePageResponse>(HttpMethod.Get,
            Endpoint + "?q=khe%20moi&regionId=da_nang&category=beach&visibility=hidden");
        Assert.Equal(edited, Assert.Single(hiddenPage.Items));
        var activePage = await Read<AdminPlacePageResponse>(HttpMethod.Get, Endpoint + "?visibility=active");
        Assert.Equal(market, Assert.Single(activePage.Items));
        var allPage = await Read<AdminPlacePageResponse>(HttpMethod.Get, Endpoint + "?visibility=all&page=1&pageSize=2");
        Assert.Equal((1, 2, true, 2), (allPage.Page, allPage.PageSize, allPage.HasMore, allPage.Items.Count));

        foreach (var saved in trips)
        {
            var loaded = await Read<TripResponse>(HttpMethod.Get, $"/api/trips/{saved.Id}", uid: Owner);
            Assert.Equal(saved.EndedOn, loaded.EndedOn);
            Assert.Equal(saved.UpdatedAt.Ticks, loaded.UpdatedAt.Ticks);
            Assert.Equal(Assert.Single(saved.Stops), Assert.Single(loaded.Stops));
        }

        var restored = await Visibility(edited, false);
        await Visibility(hiddenBay, false);
        Assert.Equal("Bãi biển Mỹ Khê mới", restored.Name);
        await AssertDiscovery(true);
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
            ("verifiedOn", DateTime.UtcNow.AddDays(1).ToString("yyyy-MM-dd")), ("verifiedOn", "1999-12-31"), ("verifiedOn", "2024-1-1"),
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
