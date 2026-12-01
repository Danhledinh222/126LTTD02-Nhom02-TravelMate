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
using TravelMate.Api.Data;
using TravelMate.Api.Entities;
using TravelMate.Api.Services;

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
    private const string ValidStops = """{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"}]}""";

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
            builder.ConfigureAppConfiguration((_, config) => config.AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["Gemini:ApiKey"] = key
            }));
            builder.ConfigureLogging(logging => logging.AddProvider(_logs));
            builder.ConfigureServices(services =>
            {
                services.RemoveAll<IDbContextOptionsConfiguration<TravelMateDbContext>>();
                services.RemoveAll<DbContextOptions<TravelMateDbContext>>();
                services.RemoveAll<TravelMateDbContext>();
                services.AddDbContext<TravelMateDbContext>(options => options.UseSqlite(_connection));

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

    [Fact]
    public async Task PlaceHiddenDuringGeneration_IsNotReturnedFromAnEarlierSnapshot()
    {
        await StartAsync();
        _reply = async token =>
        {
            using var scope = _factory.Services.CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            var place = await db.Places.SingleAsync(p => p.Id == FirstPlaceId, token);
            place.IsHidden = true;
            await db.SaveChangesAsync(token);
            return GeminiStops(ValidStops);
        };

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach"]));
        Assert.Equal(HttpStatusCode.UnprocessableEntity, response.StatusCode);
        Assert.Single(_requests);
    }

    [Fact]
    public async Task AnonymousGenerate_ReturnsFullVerifiedCatalogPlaces_WithoutPersistingADraft()
    {
        await StartAsync();
        _reply = _ => Task.FromResult(GeminiStops("""
            {"stops":[
                {"day":0,"time":"09:00","placeId":"dn-my-khe"},
                {"day":1,"time":"14:30","placeId":"dn-cho-han"}
            ]}
            """));

        using var firstCatalogPlace = JsonDocument.Parse(await _client.GetStringAsync($"/api/places/{FirstPlaceId}"));
        using var secondCatalogPlace = JsonDocument.Parse(await _client.GetStringAsync($"/api/places/{SecondPlaceId}"));
        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach", "food", "culture"]));
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        using var plan = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
        Assert.Equal("stops", Assert.Single(plan.RootElement.EnumerateObject()).Name);
        var stops = plan.RootElement.GetProperty("stops").EnumerateArray().ToArray();
        Assert.Equal(2, stops.Length);
        AssertCatalogStop(stops[0], 0, "09:00", FirstPlaceId, firstCatalogPlace.RootElement);
        AssertCatalogStop(stops[1], 1, "14:30", SecondPlaceId, secondCatalogPlace.RootElement);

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
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);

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
        _reply = _ => Task.FromResult(GeminiStops(
            $$"""{"stops":[{"day":{{days - 1}},"time":"23:59","placeId":"dn-my-khe"}]}"""));

        using var response = await _client.PostAsJsonAsync(Endpoint, new
        {
            regionId = "da-nang", days, people, budget, pace,
            interests = new[] { "beach", "nature", "food", "culture" }
        });

        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        Assert.Single(_requests);
        using var plan = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
        var stop = Assert.Single(plan.RootElement.GetProperty("stops").EnumerateArray());
        Assert.Equal(days - 1, stop.GetProperty("day").GetInt32());
        Assert.Equal("23:59", stop.GetProperty("time").GetString());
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
        // The requested region only has an unverified culture place; a verified one exists in another region.
        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["culture"]));
        Assert.Equal(HttpStatusCode.UnprocessableEntity, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Theory]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"invented-id"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"db-dien-bien-phu"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-unverified-temple"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":1,"time":"11:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":-1,"time":"09:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":2,"time":"09:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"24:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:60","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"9:00","placeId":"dn-my-khe"}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe","place":{"name":"fake provider place"}}]}""")]
    [InlineData("""{"stops":[{"day":0,"time":"09:00","placeId":"dn-my-khe"},{"day":0,"time":"12:00","placeId":"invented-id"}]}""")]
    public async Task Generate_InvalidProviderItinerary_Returns502WithoutFallback(string stopsJson)
    {
        await StartAsync();
        _reply = _ => Task.FromResult(GeminiStops(stopsJson));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput(["beach", "food", "culture"]));
        await AssertProviderFailureAsync(response, HttpStatusCode.BadGateway);
    }

    [Theory]
    [InlineData("not-json", false)]
    [InlineData("""{"candidates":[]}""", false)]
    [InlineData("""{"candidates":[{"finishReason":"STOP","content":{"parts":[{}]}}]}""", false)]
    [InlineData("not-an-itinerary", true)]
    [InlineData("""{"stops":[]}""", true)]
    [InlineData("""[{"day":0,"time":"09:00","placeId":"dn-my-khe"}]""", true)]
    public async Task Generate_MalformedGeminiEnvelopeOrText_Returns502(string payload, bool wrapAsGeminiText)
    {
        await StartAsync();
        _reply = _ => Task.FromResult(wrapAsGeminiText ? GeminiStops(payload) : JsonResponse(HttpStatusCode.OK, payload));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        await AssertProviderFailureAsync(response, HttpStatusCode.BadGateway);
    }

    [Theory]
    [InlineData(HttpStatusCode.InternalServerError, HttpStatusCode.BadGateway)]
    [InlineData(HttpStatusCode.TooManyRequests, HttpStatusCode.ServiceUnavailable)]
    [InlineData(HttpStatusCode.GatewayTimeout, HttpStatusCode.GatewayTimeout)]
    public async Task Generate_ProviderErrors_AreSanitizedAndNeverFallBack(HttpStatusCode upstream, HttpStatusCode expected)
    {
        await StartAsync();
        const string privateError = "provider-private-error-detail";
        _reply = _ => Task.FromResult(JsonResponse(upstream, JsonSerializer.Serialize(new
        {
            error = new { message = $"{privateError}: {FakeGeminiKey}" }
        })));

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        await AssertProviderFailureAsync(response, expected, privateError);
    }

    [Theory]
    [InlineData("")]
    [InlineData("   ")]
    public async Task Generate_NoConfiguredApiKey_Returns503WithoutGeminiOrMockPlan(string key)
    {
        await StartAsync(key: key);

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        Assert.Equal(HttpStatusCode.ServiceUnavailable, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_SendsRequestToConfiguredFlashLiteModel()
    {
        await StartAsync(model: "gemini-3.5-flash-lite");

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        var outbound = Assert.Single(_requests);
        Assert.EndsWith("/models/gemini-3.5-flash-lite:generateContent", outbound.Uri.AbsolutePath);
    }

    [Fact]
    public async Task Generate_DisallowedModel_Returns503WithoutCallingGemini()
    {
        await StartAsync(model: "../evil-model");

        using var response = await _client.PostAsJsonAsync(Endpoint, ValidInput());
        Assert.Equal(HttpStatusCode.ServiceUnavailable, response.StatusCode);
        Assert.Empty(_requests);
    }

    [Fact]
    public async Task Generate_GeminiDeadline_Returns504AndCancelsOutboundRequest()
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
        await AssertProviderFailureAsync(response, HttpStatusCode.GatewayTimeout);
        Assert.True(observedCancellation);
        Assert.False(testDeadline.IsCancellationRequested);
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

            Assert.Equal(HttpStatusCode.OK, response.StatusCode);
            successes++;
        }

        Assert.Fail("Expected the planner to rate-limit repeated requests.");
    }

    private static void AssertCatalogStop(JsonElement stop, int expectedDay, string expectedTime, string placeId, JsonElement canonical)
    {
        Assert.Equal(3, stop.GetPropertyCount());
        Assert.Equal(expectedDay, stop.GetProperty("day").GetInt32());
        Assert.Equal(expectedTime, stop.GetProperty("time").GetString());
        var place = stop.GetProperty("place");
        Assert.Equal(placeId, place.GetProperty("id").GetString());
        Assert.Equal("2024-11-15", place.GetProperty("verifiedOn").GetString());
        Assert.Equal($"https://catalog.example/places/{placeId}", place.GetProperty("sourceUrl").GetString());
        Assert.Equal("Fixture Contributor", place.GetProperty("imageCredit").GetString());
        Assert.Equal("CC BY-SA 4.0", place.GetProperty("imageLicense").GetString());
        Assert.True(JsonElement.DeepEquals(canonical, place), "Planner place must match the full catalog response.");
    }

    private async Task AssertProviderFailureAsync(HttpResponseMessage response, HttpStatusCode expected, params string[] privateDetails)
    {
        Assert.Equal(expected, response.StatusCode);
        Assert.Single(_requests);
        var body = await response.Content.ReadAsStringAsync();
        using var document = JsonDocument.Parse(body);
        Assert.False(document.RootElement.TryGetProperty("stops", out _));
        foreach (var detail in privateDetails.Append(FakeGeminiKey))
            Assert.DoesNotContain(detail, body);
        AssertNoLogsContaining(privateDetails.Append(FakeGeminiKey).ToArray());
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
