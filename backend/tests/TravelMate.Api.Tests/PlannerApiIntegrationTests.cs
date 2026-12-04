using System.Collections.Concurrent;
using System.Net;
using System.Net.Http.Json;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using Microsoft.Extensions.Http;
using Microsoft.Extensions.Logging;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.Entities;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Tests.Fakes;

namespace TravelMate.Api.Tests;

public sealed class PlannerApiIntegrationTests : IAsyncLifetime
{
    private const string Endpoint = "/api/planner/generate";
    private const string FakeGeminiKey = "synthetic-gemini-key-for-tests-only";
    private const string GeminiHost = "generativelanguage.googleapis.com";
    private const string FirstPlaceId = "dn-my-khe";
    private const string SecondPlaceId = "dn-cho-han";
    private const string ForeignPlaceId = "db-dien-bien-phu";
    private const string IneligiblePlaceId = "dn-unverified-temple";
    private const string ValidStops = """{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""";

    private readonly SqliteConnection _connection = new("DataSource=:memory:");
    private readonly ConcurrentQueue<OutboundRequest> _requests = new();
    private readonly RecordingLoggerProvider _logs = new();
    private Func<CancellationToken, Task<HttpResponseMessage>> _reply = _ => Task.FromResult(GeminiStops(ValidStops));
    private WebApplicationFactory<Program> _factory = null!;
    private HttpClient _client = null!;

    public async Task InitializeAsync()
    {
        await _connection.OpenAsync();
        _connection.CreateCollation("Latin1_General_100_BIN2", StringComparer.Ordinal.Compare);
    }

    public async Task DisposeAsync()
    {
        _client?.Dispose();
        if (_factory is not null)
            await _factory.DisposeAsync();
        await _connection.DisposeAsync();
    }

    private async Task StartAsync(string key = FakeGeminiKey, TimeSpan? deadline = null, string model = "gemini-2.5-flash")
    {
        _factory = new WebApplicationFactory<Program>().WithWebHostBuilder(builder =>
        {
            builder.UseEnvironment("Development");
            builder.UseSetting("ConnectionStrings:TravelMate", "Server=(localdb)\\MSSQLLocalDB;Database=UnusedTestDb;Trusted_Connection=True");
            builder.UseSetting("Firebase:ProjectId", "your-firebase-project-id");
            builder.UseSetting("Firebase:AllowDevAuth", "true");
            builder.UseSetting("Gemini:Model", model);
            builder.ConfigureAppConfiguration((_, config) =>
            {
                // Do not inherit developer user-secrets, environment credentials or ADC-related settings.
                config.Sources.Clear();
                config.AddInMemoryCollection(new Dictionary<string, string?>
                {
                    ["ConnectionStrings:TravelMate"] = "Server=(localdb)\\MSSQLLocalDB;Database=UnusedTestDb;Trusted_Connection=True",
                    ["Firebase:ProjectId"] = "your-firebase-project-id",
                    ["Firebase:AllowDevAuth"] = "true",
                    ["Gemini:ApiKey"] = key,
                    ["Gemini:Model"] = model,
                    ["Cloudinary:CloudName"] = "demo",
                    ["Cloudinary:FolderPrefix"] = "travelmate"
                });
            });
            builder.ConfigureLogging(logging => logging.AddProvider(_logs));
            builder.ConfigureServices(services =>
            {
                services.RemoveAll<IDbContextOptionsConfiguration<TravelMateDbContext>>();
                services.RemoveAll<DbContextOptions<TravelMateDbContext>>();
                services.RemoveAll<TravelMateDbContext>();
                services.AddDbContext<TravelMateDbContext>(options => options.UseSqlite(_connection));
                services.RemoveAll<ICloudinaryService>();
                services.AddSingleton<ICloudinaryService>(new FakeCloudinaryService());
                services.RemoveAll<IFirebaseUserProvisioner>();
                services.AddSingleton<IFirebaseUserProvisioner>(new NoFirebaseProvisioning());

                if (deadline is { } timeout)
                {
                    services.RemoveAll<GeminiClientOptions>();
                    services.AddSingleton(new GeminiClientOptions { Timeout = timeout });
                }

                services.AddSingleton<IHttpMessageHandlerBuilderFilter>(new StubTransportFilter(
                    () => new StubGeminiHandler(_requests, token => _reply(token))));
            });
        });

        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        await db.Database.EnsureCreatedAsync();
        db.Places.AddRange(
            CatalogPlace(FirstPlaceId, "Bãi biển Mỹ Khê", "beach"),
            CatalogPlace(SecondPlaceId, "Chợ Hàn", "food"),
            CatalogPlace(ForeignPlaceId, "Di tích Điện Biên Phủ", "culture", "dien-bien"),
            CatalogPlace(IneligiblePlaceId, "Unverified temple", "culture", verified: false));
        await db.SaveChangesAsync();

        _client = _factory.CreateClient(new WebApplicationFactoryClientOptions
        {
            BaseAddress = new Uri("https://localhost"),
            AllowAutoRedirect = false
        });
    }

    [Theory]
    [InlineData("hidden")]
    [InlineData("unverified")]
    [InlineData("invalid-source")]
    public async Task PlaceBecomesIneligibleDuringGeneration_FallsBackToRemainingCurrentInventory(string change)
    {
        await StartAsync();
        _reply = async token =>
        {
            using var scope = _factory.Services.CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var place = await db.Places.SingleAsync(p => p.Id == FirstPlaceId, token);
            if (change == "hidden") place.IsHidden = true;
            else if (change == "unverified") place.VerifiedOn = DateOnly.MinValue;
            else place.SourceUrl = "https://localhost/not-public";
            await db.SaveChangesAsync(token);
            return GeminiStops(ValidStops);
        };

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach"]));
        using var plan = await AssertPlanAsync(response, "catalog", 2);
        var stop = Assert.Single(plan.RootElement.GetProperty("stops").EnumerateArray());
        Assert.Equal(SecondPlaceId, stop.GetProperty("place").GetProperty("id").GetString());
        Assert.Equal(0, stop.GetProperty("day").GetInt32());
        Assert.Equal("09:00", stop.GetProperty("time").GetString());
        Assert.Single(_requests);
    }

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task AllEligiblePlacesHiddenDuringProviderCall_Returns422EvenOnProviderFailure(bool providerFails)
    {
        await StartAsync();
        _reply = async token =>
        {
            using var scope = _factory.Services.CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Places.Where(p => p.RegionId == "da-nang" && p.VerifiedOn > DateOnly.MinValue)
                .ExecuteUpdateAsync(update => update.SetProperty(p => p.IsHidden, true), token);
            return providerFails ? JsonResponse(HttpStatusCode.ServiceUnavailable, "private-upstream-error") : GeminiStops(ValidStops);
        };

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        Assert.Equal(HttpStatusCode.UnprocessableEntity, response.StatusCode);
        Assert.Single(_requests);
        var body = await response.Content.ReadAsStringAsync();
        Assert.DoesNotContain("private-upstream-error", body);
        Assert.DoesNotContain(FakeGeminiKey, body);
        using var problem = JsonDocument.Parse(body);
        Assert.False(problem.RootElement.TryGetProperty("stops", out _));
    }

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task ProviderCall_RefreshesCurrentCatalogFieldsForGeminiAndFallback(bool providerFails)
    {
        await StartAsync();
        _reply = async token =>
        {
            using var scope = _factory.Services.CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var place = await db.Places.SingleAsync(p => p.Id == FirstPlaceId, token);
            place.Name = "Updated catalog name";
            place.Description = "Updated by the catalog during generation";
            place.SourceUrl = "https://catalog.example/current-source";
            place.Latitude = 15.1234;
            await db.SaveChangesAsync(token);
            return providerFails ? JsonResponse(HttpStatusCode.InternalServerError, "private-upstream-error") : GeminiStops(ValidStops);
        };

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        using var plan = await AssertPlanAsync(response, providerFails ? "catalog" : "gemini", 2);
        var place = plan.RootElement.GetProperty("stops").EnumerateArray()
            .Single(stop => stop.GetProperty("place").GetProperty("id").GetString() == FirstPlaceId).GetProperty("place");
        Assert.Equal("Updated catalog name", place.GetProperty("name").GetString());
        Assert.Equal("Updated by the catalog during generation", place.GetProperty("description").GetString());
        Assert.Equal("https://catalog.example/current-source", place.GetProperty("sourceUrl").GetString());
        Assert.Equal(15.1234, place.GetProperty("latitude").GetDouble());
        Assert.Single(_requests);
    }

    [Fact]
    public async Task AnonymousGenerate_ReturnsFullVerifiedCatalogPlaces_WithoutPersistingADraft()
    {
        await StartAsync();
        using (var fixtureScope = _factory.Services.CreateScope())
        {
            var fixtureDb = fixtureScope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var place = await fixtureDb.Places.SingleAsync(p => p.Id == FirstPlaceId);
            place.SuggestedVisitTime = "Morning";
            place.SuggestedDuration = "One hour";
            fixtureDb.PlaceReferenceBudgets.Add(new PlaceReferenceBudget
            {
                PlaceId = FirstPlaceId, MinVndPerPerson = 100_000, MaxVndPerPerson = 200_000, Includes = "Editorial allowance"
            });
            await fixtureDb.SaveChangesAsync();
        }
        _reply = _ => Task.FromResult(GeminiStops(ValidStops));

        using var firstCatalogPlace = JsonDocument.Parse(await _client.GetStringAsync($"/api/places/{FirstPlaceId}"));
        using var secondCatalogPlace = JsonDocument.Parse(await _client.GetStringAsync($"/api/places/{SecondPlaceId}"));
        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach", "food", "culture"]));
        using var plan = await AssertPlanAsync(response, "gemini", 2);
        var stops = plan.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        Assert.Equal(2, stops.Length);
        AssertCatalogStop(stops[0], 0, "09:00", FirstPlaceId, firstCatalogPlace.RootElement);
        AssertCatalogStop(stops[1], 1, "14:30", SecondPlaceId, secondCatalogPlace.RootElement);
        Assert.Equal("Morning", firstCatalogPlace.RootElement.GetProperty("suggestedVisitTime").GetString());
        Assert.True(firstCatalogPlace.RootElement.TryGetProperty("referenceBudget", out _));
        Assert.False(stops[0].GetProperty("place").TryGetProperty("suggestedVisitTime", out _));
        Assert.False(stops[0].GetProperty("place").TryGetProperty("suggestedDuration", out _));
        Assert.False(stops[0].GetProperty("place").TryGetProperty("referenceBudget", out _));

        var outbound = Assert.Single(_requests);
        Assert.Equal(HttpMethod.Post, outbound.Method);
        Assert.Equal(Uri.UriSchemeHttps, outbound.Uri.Scheme);
        Assert.Equal(GeminiHost, outbound.Uri.Host);
        using var outboundJson = JsonDocument.Parse(outbound.Body);
        var config = outboundJson.RootElement.GetProperty("generationConfig");
        Assert.Equal("application/json", config.GetProperty("responseMimeType").GetString());
        var schema = config.GetProperty("responseSchema");
        Assert.Equal("OBJECT", schema.GetProperty("type").GetString());
        Assert.Equal("stops", Assert.Single(schema.GetProperty("required").EnumerateArray()).GetString());
        var array = schema.GetProperty("properties").GetProperty("stops");
        Assert.Equal("ARRAY", array.GetProperty("type").GetString());
        var item = array.GetProperty("items");
        Assert.Equal("OBJECT", item.GetProperty("type").GetString());
        Assert.Equal(new[] { "day", "placeId", "time" }, item.GetProperty("required").EnumerateArray().Select(k => k.GetString()).Order());
        Assert.Equal(FakeGeminiKey, Assert.Single(outbound.Headers["x-goog-api-key"]));
        Assert.DoesNotContain(FakeGeminiKey, Uri.UnescapeDataString(outbound.Uri.AbsoluteUri));
        Assert.DoesNotContain("key=", outbound.Uri.Query, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain(FakeGeminiKey, outbound.Body);
        Assert.DoesNotContain(FakeGeminiKey, plan.RootElement.GetRawText());
        Assert.Contains(FirstPlaceId, outbound.Body);
        Assert.Contains(SecondPlaceId, outbound.Body);
        Assert.DoesNotContain(ForeignPlaceId, outbound.Body);
        Assert.DoesNotContain(IneligiblePlaceId, outbound.Body);
        Assert.DoesNotContain("16.0592", outbound.Body);
        Assert.DoesNotContain("108.2484", outbound.Body);
        Assert.DoesNotContain("catalog.example", outbound.Body);
        AssertNoLogsContaining(FakeGeminiKey);

        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.False(await db.Users.AnyAsync());
        Assert.False(await db.Trips.AnyAsync());
        Assert.False(await db.TripStops.AnyAsync());
        Assert.False(await db.TripExpenses.AnyAsync());
        Assert.Equal(4, await db.Places.CountAsync());
    }

    [Fact]
    public async Task Generate_DoesNotForwardIdentityAuthOrDeviceCoordinates()
    {
        await StartAsync();
        var inboundOnly = new Dictionary<string, string>
        {
            ["X-Dev-Uid"] = "planner-test-private-uid",
            ["X-Dev-Email"] = "planner-private@example.com",
            ["Authorization"] = "Bearer synthetic-inbound-token",
            ["Cookie"] = "session=synthetic-inbound-cookie",
            ["X-Device-Latitude"] = "11.234567",
            ["X-Device-Longitude"] = "102.345678"
        };
        using var request = new HttpRequestMessage(HttpMethod.Post, Endpoint) { Content = JsonContent.Create(ValidInput()) };
        foreach (var (name, value) in inboundOnly)
            request.Headers.Add(name, value);

        using var response = await _client.SendAsync(request);
        using var plan = await AssertPlanAsync(response, "gemini", 2);

        var outbound = Assert.Single(_requests);
        var responseBody = await response.Content.ReadAsStringAsync();
        var headerValues = string.Join('\n', outbound.Headers.Values.SelectMany(values => values));
        foreach (var (name, value) in inboundOnly)
        {
            Assert.False(outbound.Headers.ContainsKey(name));
            Assert.DoesNotContain(value, headerValues, StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain(value, Uri.UnescapeDataString(outbound.Uri.AbsoluteUri), StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain(value, outbound.Body, StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain(value, responseBody, StringComparison.OrdinalIgnoreCase);
        }
        AssertNoLogsContaining(inboundOnly.Values.ToArray());
    }

    [Theory]
    [InlineData(1, 1, 1L, "relaxed")]
    [InlineData(30, 20, 999_999_999_999L, "active")]
    public async Task Generate_AcceptsInclusiveLimitsAndAllInterestCodes(int days, int people, long budget, string pace)
    {
        await StartAsync();
        _reply = _ => Task.FromResult(days == 1
            ? GeminiStops("""{"stops":[{"day":0,"time":"23:59","placeId":"dn-my-khe"}]}""")
            : JsonResponse(HttpStatusCode.ServiceUnavailable, "synthetic provider unavailable"));

        using var response = await _client.PostAsJsonAsync(Endpoint, new
        {
            regionId = "da-nang", days, people, budget, pace,
            interests = new[] { "beach", "nature", "food", "culture" }
        });

        using var plan = await AssertPlanAsync(response, days == 1 ? "gemini" : "catalog", days);
        Assert.Single(_requests); // Thirty days alone does not bypass Gemini when only two candidates exist.
        var stops = plan.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        if (days == 1)
        {
            var stop = Assert.Single(stops);
            Assert.Equal(0, stop.GetProperty("day").GetInt32());
            Assert.Equal("23:59", stop.GetProperty("time").GetString());
        }
        else
        {
            Assert.Equal(new[] { 0, 29 }, stops.Select(stop => stop.GetProperty("day").GetInt32()));
            Assert.All(stops, stop => Assert.Equal("09:00", stop.GetProperty("time").GetString()));
            Assert.Equal(Enumerable.Range(1, 28), plan.RootElement.GetProperty("openDays").EnumerateArray().Select(day => day.GetInt32()));
        }
    }

    [Fact]
    public async Task Generate_ValidGeminiProposalOnDay29_PreservesLastDayAndExactOpenDays()
    {
        await StartAsync();
        _reply = _ => Task.FromResult(GeminiStops("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":29,"time":"23:59","placeId":"dn-cho-han"}]}"""));
        var input = JsonSerializer.SerializeToNode(ValidInput())!.AsObject();
        input["days"] = 30;

        using var response = await _client.PostAsJsonAsync(Endpoint, input);
        using var plan = await AssertPlanAsync(response, "gemini", 30);
        var stops = plan.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        Assert.Equal(new[] { 0, 29 }, stops.Select(stop => stop.GetProperty("day").GetInt32()));
        Assert.Equal(new[] { "09:00", "23:59" }, stops.Select(stop => stop.GetProperty("time").GetString()));
        Assert.Equal(new[] { FirstPlaceId, SecondPlaceId },
            stops.Select(stop => stop.GetProperty("place").GetProperty("id").GetString()));
        Assert.Equal(Enumerable.Range(1, 28), plan.RootElement.GetProperty("openDays").EnumerateArray().Select(day => day.GetInt32()));
        Assert.Single(_requests);
    }

    [Theory]
    [InlineData("relaxed", 1)]
    [InlineData("balanced", 2)]
    [InlineData("active", 3)]
    public async Task CatalogFallback_RespectsPaceWithSufficientInventory(string pace, int stopsPerDay)
    {
        await StartAsync();
        using (var fixtureScope = _factory.Services.CreateScope())
        {
            var fixtureDb = fixtureScope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            fixtureDb.Places.AddRange(Enumerable.Range(0, 6)
                .Select(i => CatalogPlace($"dn-pace-{i:00}", $"Pace catalog place {i}", i % 2 == 0 ? "nature" : "culture")));
            await fixtureDb.SaveChangesAsync();
        }
        _reply = _ => Task.FromResult(JsonResponse(HttpStatusCode.ServiceUnavailable, "private-provider-error"));
        var input = JsonSerializer.SerializeToNode(ValidInput())!.AsObject();
        input["pace"] = pace;

        using var response = await _client.PostAsJsonAsync(Endpoint, input);
        using var plan = await AssertPlanAsync(response, "catalog", 2);
        var stops = plan.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        Assert.Equal(2 * stopsPerDay, stops.Length);
        string[] expectedTimes = stopsPerDay switch
        {
            1 => ["09:00"],
            2 => ["09:00", "14:00"],
            _ => ["09:00", "13:00", "16:00"]
        };
        foreach (var day in Enumerable.Range(0, 2))
            Assert.Equal(expectedTimes, stops.Where(stop => stop.GetProperty("day").GetInt32() == day)
                .Select(stop => stop.GetProperty("time").GetString()));
        Assert.Single(_requests);
        AssertNoLogsContaining(FakeGeminiKey, "private-provider-error");
    }

    [Theory]
    [InlineData(429)]
    [InlineData(500)]
    public async Task NonProviderServiceFailure_PropagatesInsteadOfReturningCatalogFallback(int status)
    {
        await StartAsync();
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var failure = new AppServiceException(status, "Non-provider failure", "Synthetic failure outside the fallback contract.");
        var planner = new PlannerService(db, new FailingPlannerProvider(failure));
        var input = new TravelMate.Api.DTOs.Planner.GeneratePlanRequest
        {
            RegionId = "da-nang", Days = 2, People = 2, Budget = 3_500_000L, Pace = "balanced",
            Interests = ["beach", "food"]
        };

        var exception = await Assert.ThrowsAsync<AppServiceException>(() => planner.GenerateAsync(input, CancellationToken.None));
        Assert.Same(failure, exception);
        Assert.Empty(_requests);
        Assert.False(await db.Trips.AnyAsync());
        Assert.False(await db.TripStops.AnyAsync());
        Assert.False(await db.TripExpenses.AnyAsync());
    }

    private sealed class FailingPlannerProvider(AppServiceException failure) : IGeminiClient
    {
        public Task<IReadOnlyList<GeminiStop>> GenerateAsync(PlannerPreferences preferences,
            IReadOnlyList<PlannerCandidate> candidates, CancellationToken cancellationToken) => throw failure;
    }

    [Theory]
    [InlineData("regionId", "\" \"")]
    [InlineData("regionId", "null")]
    [InlineData("days", "0")]
    [InlineData("days", "31")]
    [InlineData("days", "\"2\"")]
    [InlineData("people", "0")]
    [InlineData("people", "21")]
    [InlineData("budget", "0")]
    [InlineData("budget", "-1")]
    [InlineData("budget", "1000000000000")]
    [InlineData("budget", "1.5")]
    [InlineData("pace", "\"extreme\"")]
    [InlineData("interests", "null")]
    [InlineData("interests", "[\"beach\",\"unknown-interest\"]")]
    [InlineData("interests", "[\"beach\",\"beach\"]")]
    [InlineData("regionId", "\"unknown-region\"")]
    [InlineData("uid", "\"planner-test-private-uid\"")]
    [InlineData("email", "\"planner-private@example.com\"")]
    [InlineData("latitude", "11.234567")]
    [InlineData("longitude", "102.345678")]
    public async Task Generate_InvalidRequestFields_Return400WithoutCallingGemini(string field, string value)
    {
        await StartAsync();
        var input = JsonSerializer.SerializeToNode(ValidInput())!.AsObject();
        input[field] = JsonNode.Parse(value);

        using var response = await _client.PostAsJsonAsync(Endpoint, input);
        Assert.Equal(HttpStatusCode.BadRequest, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Theory]
    [InlineData("{}")]
    [InlineData("{\"regionId\":")]
    public async Task Generate_MissingFieldsOrInvalidJson_Returns400WithoutCallingGemini(string json)
    {
        await StartAsync();
        using var content = new StringContent(json, Encoding.UTF8, "application/json");
        using var response = await _client.PostAsync(Endpoint, content);
        Assert.Equal(HttpStatusCode.BadRequest, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_KnownRegionWithoutEligibleCandidates_Returns422WithoutCallingGemini()
    {
        await StartAsync();
        using (var scope = _factory.Services.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Places.Where(p => p.RegionId == "da-nang")
                .ExecuteUpdateAsync(update => update.SetProperty(p => p.VerifiedOn, DateOnly.MinValue));
        }
        // The region is known and active, but only another region has verified inventory.
        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["culture"]));
        Assert.Equal(HttpStatusCode.UnprocessableEntity, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_EntirelyHiddenRegion_Returns400WithoutCallingGemini()
    {
        await StartAsync();
        using (var scope = _factory.Services.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Places.Where(p => p.RegionId == "da-nang")
                .ExecuteUpdateAsync(update => update.SetProperty(p => p.IsHidden, true));
        }

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        Assert.Equal(HttpStatusCode.BadRequest, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_InterestsRankRatherThanExcludeOtherCategories()
    {
        await StartAsync(key: "");
        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach"]));
        using var plan = await AssertPlanAsync(response, "catalog", 2);
        Assert.Equal(new[] { FirstPlaceId, SecondPlaceId }, plan.RootElement.GetProperty("stops").EnumerateArray()
            .Select(stop => stop.GetProperty("place").GetProperty("id").GetString()));
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_MoreThan24RequiredDaysAndCandidates_BypassesGemini()
    {
        await StartAsync();
        using (var scope = _factory.Services.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            db.Places.AddRange(Enumerable.Range(0, 23)
                .Select(i => CatalogPlace($"dn-extra-{i:00}", $"Extra catalog place {i}", i % 2 == 0 ? "nature" : "culture")));
            await db.SaveChangesAsync();
        }
        var input = JsonSerializer.SerializeToNode(ValidInput())!.AsObject();
        input["days"] = 30;

        using var response = await _client.PostAsJsonAsync(Endpoint, input);
        using var plan = await AssertPlanAsync(response, "catalog", 30);
        var stops = plan.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        Assert.Equal(25, stops.Length);
        Assert.Equal(0, stops[0].GetProperty("day").GetInt32());
        Assert.Equal(29, stops[^1].GetProperty("day").GetInt32());
        Assert.Equal(5, plan.RootElement.GetProperty("openDays").GetArrayLength());
        Assert.Empty(_requests);
    }

    [Theory]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"invented-id"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"db-dien-bien-phu"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-unverified-temple"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":1,"time":"11:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":-1,"time":"09:00","placeId":"dn-my-khe"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":2,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"24:00","placeId":"dn-my-khe"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:60","placeId":"dn-my-khe"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"9:00","placeId":"dn-my-khe"},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe","place":{"name":"fake provider place"}},{"day":1,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":1,"time":"12:00","placeId":"invented-id"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":1,"time":"09:00","placeId":"dn-my-khe"},{"day":0,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":0,"time":"14:30","placeId":"dn-cho-han"}]}""")]
    public async Task Generate_InvalidProviderItinerary_ReturnsCanonicalCatalogFallback(string stopsJson)
    {
        await StartAsync();
        _reply = _ => Task.FromResult(GeminiStops(stopsJson));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach", "food", "culture"]));
        await AssertCatalogFallbackAsync(response);
    }

    [Theory]
    [InlineData("not-json", false)]
    [InlineData("""{"candidates":[]}""", false)]
    [InlineData("""{"candidates":[{"finishReason":"STOP","content":{"parts":[{}]}}]}""", false)]
    [InlineData("not-an-itinerary", true)]
    [InlineData("""{"stops":[]}""", true)]
    [InlineData("""[{"day":0,"time":"09:00","placeId":"dn-my-khe"}]""", true)]
    public async Task Generate_MalformedGeminiEnvelopeOrText_ReturnsCanonicalCatalogFallback(string payload, bool wrapAsGeminiText)
    {
        await StartAsync();
        _reply = _ => Task.FromResult(wrapAsGeminiText ? GeminiStops(payload) : JsonResponse(HttpStatusCode.OK, payload));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        await AssertCatalogFallbackAsync(response);
    }

    [Theory]
    [InlineData(HttpStatusCode.InternalServerError)]
    [InlineData(HttpStatusCode.TooManyRequests)]
    [InlineData(HttpStatusCode.GatewayTimeout)]
    public async Task Generate_ProviderErrors_AreSanitizedAndReturnCatalogFallback(HttpStatusCode upstream)
    {
        await StartAsync();
        const string privateError = "provider-private-error-detail";
        _reply = _ => Task.FromResult(JsonResponse(upstream, JsonSerializer.Serialize(new
        {
            error = new { message = $"{privateError}: {FakeGeminiKey}" }
        })));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        await AssertCatalogFallbackAsync(response, privateDetails: [privateError]);
    }

    [Theory]
    [InlineData("")]
    [InlineData("   ")]
    public async Task Generate_NoConfiguredApiKey_ReturnsCatalogFallbackWithoutCallingGemini(string key)
    {
        await StartAsync(key: key);

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        await AssertCatalogFallbackAsync(response, expectedRequests: 0);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_SendsRequestToConfiguredFlashLiteModel()
    {
        await StartAsync(model: "gemini-3.5-flash-lite");

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        using var plan = await AssertPlanAsync(response, "gemini", 2);
        var outbound = Assert.Single(_requests);
        Assert.EndsWith("/models/gemini-3.5-flash-lite:generateContent", outbound.Uri.AbsolutePath);
    }

    [Fact]
    public async Task Generate_DisallowedModel_ReturnsCatalogFallbackWithoutCallingGemini()
    {
        await StartAsync(model: "../evil-model");

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        await AssertCatalogFallbackAsync(response, expectedRequests: 0);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_GeminiDeadline_ReturnsCatalogFallbackAndCancelsOutboundRequest()
    {
        await StartAsync(deadline: TimeSpan.FromMilliseconds(250));
        var observedCancellation = false;
        _reply = async token =>
        {
            try
            {
                await Task.Delay(Timeout.InfiniteTimeSpan, token);
            }
            finally
            {
                observedCancellation = token.IsCancellationRequested;
            }
            throw new InvalidOperationException("The simulated upstream wait must be canceled.");
        };
        using var testDeadline = new CancellationTokenSource(TimeSpan.FromSeconds(5));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(), testDeadline.Token);
        await AssertCatalogFallbackAsync(response);
        Assert.True(observedCancellation);
        Assert.False(testDeadline.IsCancellationRequested);
    }

    [Fact]
    public async Task Generate_CallerCancellation_PropagatesInsteadOfReturningCatalogFallback()
    {
        await StartAsync();
        using var callerCancellation = new CancellationTokenSource();
        _reply = _ =>
        {
            callerCancellation.Cancel();
            return Task.FromResult(GeminiStops(ValidStops));
        };
        using var scope = _factory.Services.CreateScope();
        var planner = scope.ServiceProvider.GetRequiredService<PlannerService>();
        var input = new TravelMate.Api.DTOs.Planner.GeneratePlanRequest
        {
            RegionId = "da-nang", Days = 2, People = 2, Budget = 3_500_000L, Pace = "balanced",
            Interests = ["beach", "food"]
        };

        // A canceled caller has no HTTP-status contract and must never receive a successful fallback draft.
        var exception = await Assert.ThrowsAnyAsync<OperationCanceledException>(() => planner.GenerateAsync(input, callerCancellation.Token));
        Assert.Equal(callerCancellation.Token, exception.CancellationToken);
        Assert.Single(_requests);
    }

    [Fact]
    public async Task Generate_EndpointRateLimitReturns429BeforeSendingAnotherGeminiRequest()
    {
        await StartAsync();
        var successes = 0;
        for (var attempt = 0; attempt < 32; attempt++)
        {
            using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
            if (response.StatusCode == HttpStatusCode.TooManyRequests)
            {
                Assert.True(successes > 0);
                Assert.Equal(successes, _requests.Count);
                return;
            }

            using var plan = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
            Assert.Equal(HttpStatusCode.OK, response.StatusCode);
            Assert.Equal("gemini", plan.RootElement.GetProperty("source").GetString());
            successes++;
        }

        Assert.Fail("Expected the planner to rate-limit repeated requests.");
    }

    private async Task<JsonDocument> AssertPlanAsync(HttpResponseMessage response, string source, int days)
    {
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        var document = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
        var root = document.RootElement;
        Assert.Equal(new[] { "openDays", "source", "stops" }, root.EnumerateObject().Select(property => property.Name).Order());
        Assert.Equal(source, root.GetProperty("source").GetString());
        var stops = root.GetProperty("stops").EnumerateArray().ToArray();
        Assert.NotEmpty(stops);
        var ids = new HashSet<string>(StringComparer.Ordinal);
        var previousSlot = -1;
        foreach (var stop in stops)
        {
            var day = stop.GetProperty("day").GetInt32();
            var time = stop.GetProperty("time").GetString()!;
            Assert.InRange(day, 0, days - 1);
            Assert.True(TimeOnly.TryParseExact(time, "HH:mm", System.Globalization.CultureInfo.InvariantCulture,
                System.Globalization.DateTimeStyles.None, out var parsedTime));
            var slot = day * 1440 + parsedTime.Hour * 60 + parsedTime.Minute;
            Assert.True(slot > previousSlot, "Stops must be strictly chronological with no duplicate time slots.");
            previousSlot = slot;
            var id = stop.GetProperty("place").GetProperty("id").GetString()!;
            Assert.True(ids.Add(id), "A catalog place must not be scheduled twice.");
            using var canonical = JsonDocument.Parse(await _client.GetStringAsync($"/api/places/{id}"));
            AssertCatalogStop(stop, day, time, id, canonical.RootElement);
        }
        Assert.All(stops.GroupBy(stop => stop.GetProperty("day").GetInt32()), group => Assert.InRange(group.Count(), 1, 4));
        Assert.Equal(Enumerable.Range(0, days).Except(stops.Select(stop => stop.GetProperty("day").GetInt32())),
            root.GetProperty("openDays").EnumerateArray().Select(day => day.GetInt32()));
        return document;
    }

    private static void AssertCatalogStop(JsonElement stop, int expectedDay, string expectedTime, string placeId, JsonElement canonical)
    {
        Assert.Equal(3, stop.GetPropertyCount());
        Assert.Equal(expectedDay, stop.GetProperty("day").GetInt32());
        Assert.Equal(expectedTime, stop.GetProperty("time").GetString());
        var place = stop.GetProperty("place");
        Assert.Equal(placeId, place.GetProperty("id").GetString());
        // Detail-only visit guidance/reference budgets are intentionally not part of planner projection equality.
        string[] sharedFields = ["id", "name", "description", "category", "regionId", "regionName", "countryCode",
            "latitude", "longitude", "sourceUrl", "verifiedOn", "imageUrl", "imageSourceUrl", "imageCredit", "imageLicense", "categoryName"];
        foreach (var field in sharedFields)
        {
            var canonicalHasField = canonical.TryGetProperty(field, out var expected);
            Assert.Equal(canonicalHasField, place.TryGetProperty(field, out var actual));
            if (canonicalHasField)
                Assert.True(JsonElement.DeepEquals(expected, actual), $"Planner must use the current canonical {field}.");
        }
    }

    private async Task AssertCatalogFallbackAsync(HttpResponseMessage response, int expectedRequests = 1, params string[] privateDetails)
    {
        using var document = await AssertPlanAsync(response, "catalog", 2);
        Assert.Equal(expectedRequests, _requests.Count);
        var stops = document.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        Assert.Equal(new[] { FirstPlaceId, SecondPlaceId }.Order(),
            stops.Select(stop => stop.GetProperty("place").GetProperty("id").GetString()).Order());
        Assert.Equal(new[] { 0, 1 }, stops.Select(stop => stop.GetProperty("day").GetInt32()));
        Assert.All(stops, stop => Assert.Equal("09:00", stop.GetProperty("time").GetString()));
        foreach (var detail in privateDetails.Append(FakeGeminiKey))
            Assert.DoesNotContain(detail, document.RootElement.GetRawText());
        AssertNoLogsContaining(privateDetails.Append(FakeGeminiKey).ToArray());
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.False(await db.Users.AnyAsync());
        Assert.False(await db.Trips.AnyAsync());
        Assert.False(await db.TripStops.AnyAsync());
        Assert.False(await db.TripExpenses.AnyAsync());
    }

    private void AssertNoLogsContaining(params string[] privateDetails)
    {
        foreach (var message in _logs.Messages)
            foreach (var detail in privateDetails)
                Assert.DoesNotContain(detail, message);
    }

    private static object ValidInput(string[]? interests = null) => new
    {
        regionId = "da-nang", days = 2, people = 2, budget = 3_500_000L, pace = "balanced",
        interests = interests ?? ["beach", "food"]
    };

    private static Place CatalogPlace(string id, string name, string category, string region = "da-nang", bool verified = true) => new()
    {
        Id = id,
        Name = name,
        Description = $"Verified catalog description for {name}",
        Category = category,
        RegionId = region,
        RegionName = region == "da-nang" ? "Đà Nẵng" : "Điện Biên",
        CountryCode = "VN",
        Latitude = 16.0592,
        Longitude = 108.2484,
        SourceUrl = $"https://catalog.example/places/{id}",
        VerifiedOn = verified ? new DateOnly(2024, 11, 15) : DateOnly.MinValue,
        ImageUrl = $"https://catalog.example/images/{id}.jpg",
        ImageSourceUrl = $"https://catalog.example/credits/{id}",
        ImageCredit = "Fixture Contributor",
        ImageLicense = "CC BY-SA 4.0"
    };

    private static HttpResponseMessage GeminiStops(string text) => new(HttpStatusCode.OK)
    {
        Content = JsonContent.Create(new
        {
            candidates = new[] { new { finishReason = "STOP", content = new { role = "model", parts = new[] { new { text } } } } }
        })
    };

    private static HttpResponseMessage JsonResponse(HttpStatusCode status, string body) => new(status)
    {
        Content = new StringContent(body, Encoding.UTF8, "application/json")
    };

    private sealed record OutboundRequest(HttpMethod Method, Uri Uri, Dictionary<string, string[]> Headers, string Body);

    private sealed class StubGeminiHandler(
        ConcurrentQueue<OutboundRequest> requests,
        Func<CancellationToken, Task<HttpResponseMessage>> reply) : HttpMessageHandler
    {
        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var headers = request.Headers.ToDictionary(h => h.Key, h => h.Value.ToArray(), StringComparer.OrdinalIgnoreCase);
            if (request.Content is not null)
                foreach (var header in request.Content.Headers)
                    headers[header.Key] = header.Value.ToArray();
            var body = request.Content is null ? "" : await request.Content.ReadAsStringAsync();
            var uri = request.RequestUri!;
            requests.Enqueue(new OutboundRequest(request.Method, uri, headers, body));
            Assert.Equal(GeminiHost, uri.Host); // Fail closed; no factory-created client can reach the network.
            return await reply(cancellationToken);
        }
    }

    private sealed class StubTransportFilter(Func<HttpMessageHandler> createStub) : IHttpMessageHandlerBuilderFilter
    {
        public Action<HttpMessageHandlerBuilder> Configure(Action<HttpMessageHandlerBuilder> next) => builder =>
        {
            // Replace the transport after registrations, including any typed client's own primary handler.
            next(builder);
            builder.PrimaryHandler?.Dispose();
            builder.PrimaryHandler = createStub();
        };
    }

    private sealed class NoFirebaseProvisioning : IFirebaseUserProvisioner
    {
        public Task CreateAsync(FirebaseAdmin.Auth.UserRecordArgs args, CancellationToken cancellationToken) =>
            throw new InvalidOperationException("Planner tests must not provision Firebase users or load ADC.");
        public Task DeleteCreatedAsync(string uid, CancellationToken cancellationToken) =>
            throw new InvalidOperationException("Planner tests must not mutate Firebase users or load ADC.");
    }

    private sealed class RecordingLoggerProvider : ILoggerProvider
    {
        public ConcurrentQueue<string> Messages { get; } = new();
        public ILogger CreateLogger(string categoryName) => new RecordingLogger(Messages);
        public void Dispose() { }

        private sealed class RecordingLogger(ConcurrentQueue<string> messages) : ILogger
        {
            public IDisposable? BeginScope<TState>(TState state) where TState : notnull => null;
            public bool IsEnabled(LogLevel logLevel) => true;
            public void Log<TState>(LogLevel logLevel, EventId eventId, TState state, Exception? exception, Func<TState, Exception?, string> formatter) =>
                messages.Enqueue($"{formatter(state, exception)} {exception}");
        }
    }
}
