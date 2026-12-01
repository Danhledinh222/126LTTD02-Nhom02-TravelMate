using System.Collections.Concurrent;
using System.Net;
using System.Net.Http.Json;
using System.Text;
using System.Text.Json;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using Microsoft.Extensions.Http;
using Microsoft.Extensions.Logging;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Weather;
using TravelMate.Api.Entities;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Tests.Fakes;

namespace TravelMate.Api.Tests;

public sealed class WeatherApiIntegrationTests : IAsyncLifetime
{
    private const string FakeSecretKey = "SECRET_WEATHER_KEY_999";
    private readonly SqliteConnection _connection = new("DataSource=:memory:");
    private readonly StubOpenWeatherHandler _upstreamHandler = new();
    private readonly RecordingLoggerProvider _loggerProvider = new();
    private WebApplicationFactory<Program> _factory = null!;
    private HttpClient _client = null!;

    public async Task InitializeAsync()
    {
        await _connection.OpenAsync();
        _connection.CreateCollation("Latin1_General_100_BIN2", StringComparer.Ordinal.Compare);

        _factory = CreateFactory(FakeSecretKey, TimeSpan.FromMilliseconds(250));

        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        await db.Database.EnsureCreatedAsync();

        _client = _factory.CreateClient(new WebApplicationFactoryClientOptions
        {
            BaseAddress = new Uri("https://localhost"),
            AllowAutoRedirect = false
        });
    }

    public async Task DisposeAsync()
    {
        _client.Dispose();
        await _factory.DisposeAsync();
        await _connection.DisposeAsync();
    }

    private WebApplicationFactory<Program> CreateFactory(string? apiKey, TimeSpan upstreamTimeout) =>
        new WebApplicationFactory<Program>()
            .WithWebHostBuilder(builder =>
            {
                builder.UseEnvironment("Development");
                builder.UseSetting("ConnectionStrings:TravelMate", "Server=(localdb)\\MSSQLLocalDB;Database=UnusedTestDb;Trusted_Connection=True");
                builder.UseSetting("Firebase:ProjectId", "your-firebase-project-id");
                builder.UseSetting("Firebase:AllowDevAuth", "true");
                builder.UseSetting("Cloudinary:CloudName", "demo");
                builder.UseSetting("Cloudinary:FolderPrefix", "travelmate");
                builder.UseSetting("OpenWeather:ApiKey", apiKey ?? "");
                builder.ConfigureLogging(logging =>
                {
                    logging.AddProvider(_loggerProvider);
                });
                builder.ConfigureServices(services =>
                {
                    services.RemoveAll<IDbContextOptionsConfiguration<TravelMateDbContext>>();
                    services.RemoveAll<DbContextOptions<TravelMateDbContext>>();
                    services.RemoveAll<TravelMateDbContext>();
                    services.AddDbContext<TravelMateDbContext>(options => options.UseSqlite(_connection));

                    services.RemoveAll<ICloudinaryService>();
                    services.AddSingleton<ICloudinaryService>(new FakeCloudinaryService());

                    services.RemoveAll<OpenWeatherClientOptions>();
                    services.AddSingleton(new OpenWeatherClientOptions { Timeout = upstreamTimeout });

                    services.Configure<HttpClientFactoryOptions>(nameof(IOpenWeatherClient), opts =>
                    {
                        opts.HttpMessageHandlerBuilderActions.Add(handlerBuilder =>
                        {
                            handlerBuilder.PrimaryHandler = _upstreamHandler;
                        });
                    });
                });
            });

    private async Task SeedPlaceAsync()
    {
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        await db.Places.ExecuteDeleteAsync();
        db.Places.Add(new Place
        {
            Id = "dn-my-khe",
            Name = "Bãi biển Mỹ Khê",
            Description = "Bãi biển tại Đà Nẵng.",
            Category = "beach",
            RegionId = "da-nang",
            RegionName = "Đà Nẵng",
            CountryCode = "VN",
            Latitude = 16.0592,
            Longitude = 108.2484,
            SourceUrl = "https://vi.wikipedia.org/wiki/My_Khe",
            VerifiedOn = new DateOnly(2026, 11, 15)
        });
        await db.SaveChangesAsync();
    }

    [Theory]
    [InlineData("current")]
    [InlineData("forecast")]
    public async Task HiddenPlaceId_IsNotPubliclyResolvable(string action)
    {
        await SeedPlaceAsync();
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        var place = await db.Places.SingleAsync();
        place.IsHidden = true;
        await db.SaveChangesAsync();
        using var response = await _client.PostAsJsonAsync($"/api/weather/{action}", new { placeId = place.Id });
        Assert.Equal(HttpStatusCode.NotFound, response.StatusCode);
    }

    [Fact]
    public async Task AnonymousCurrentAndForecast_AcceptPlaceIdAndCoordinates_WithFixedUpstreamRoutesAndNoPersistence()
    {
        await SeedPlaceAsync();
        _upstreamHandler.Reset();
        _loggerProvider.Clear();

        _upstreamHandler.Handler = (req, _) =>
        {
            var path = req.RequestUri!.AbsolutePath;
            if (path.EndsWith("/weather", StringComparison.Ordinal))
            {
                return JsonResponse(HttpStatusCode.OK, """
                {
                  "coord": { "lon": 108.2484, "lat": 16.0592 },
                  "weather": [{ "id": 801, "description": "mây thưa", "icon": "02d" }],
                  "main": { "temp": 28.4, "feels_like": 31.0, "humidity": 76 },
                  "wind": { "speed": 3.5 },
                  "dt": 1764410400,
                  "timezone": 25200,
                  "name": "Da Nang",
                  "cod": 200
                }
                """);
            }

            return JsonResponse(HttpStatusCode.OK, """
            {
              "cod": "200",
              "city": { "name": "Da Nang", "timezone": 25200, "coord": { "lat": 16.0592, "lon": 108.2484 } },
              "list": [
                {
                  "dt": 1764421200,
                  "main": { "temp": 27.1 },
                  "weather": [{ "id": 500, "description": "mưa nhẹ", "icon": "10d" }],
                  "wind": { "speed": 2.5 },
                  "pop": 0.45
                }
              ]
            }
            """);
        };

        // 1. PlaceId lookup (anonymous)
        var currentByPlace = await _client.PostAsJsonAsync("/api/weather/current", new { placeId = "dn-my-khe" });
        Assert.Equal(HttpStatusCode.OK, currentByPlace.StatusCode);
        var currentRaw = await currentByPlace.Content.ReadAsStringAsync();
        Assert.DoesNotContain(FakeSecretKey, currentRaw);
        Assert.DoesNotContain("16.0592", currentRaw);
        Assert.DoesNotContain("108.2484", currentRaw);

        var currentDto = JsonSerializer.Deserialize<CurrentWeatherResponse>(currentRaw);
        Assert.NotNull(currentDto);
        Assert.Equal(200, currentDto!.Cod);
        Assert.Equal(1764410400L, currentDto.Dt);
        Assert.Equal(25200, currentDto.Timezone);
        Assert.Equal(28.4, currentDto.Main!.Temp);
        Assert.Equal(31.0, currentDto.Main.FeelsLike);
        Assert.Equal(76.0, currentDto.Main.Humidity);
        Assert.Equal(3.5, currentDto.Wind!.Speed);
        Assert.Single(currentDto.Weather);
        Assert.Equal(801, currentDto.Weather[0].Id);

        // 2. Manual/trip coordinate lookup (anonymous)
        var forecastByCoords = await _client.PostAsJsonAsync("/api/weather/forecast", new { latitude = 11.9404, longitude = 108.4583 });
        Assert.Equal(HttpStatusCode.OK, forecastByCoords.StatusCode);
        var forecastRaw = await forecastByCoords.Content.ReadAsStringAsync();
        Assert.DoesNotContain(FakeSecretKey, forecastRaw);
        Assert.DoesNotContain("11.9404", forecastRaw);
        Assert.DoesNotContain("108.4583", forecastRaw);

        var forecastDto = JsonSerializer.Deserialize<ForecastWeatherResponse>(forecastRaw);
        Assert.NotNull(forecastDto);
        Assert.Equal("200", forecastDto!.Cod);
        Assert.Equal(25200, forecastDto.City.Timezone);
        Assert.Single(forecastDto.List);
        Assert.Equal(0.45, forecastDto.List[0].Pop);

        // Verify fixed upstream OpenWeather routes & query parameters
        Assert.Equal(2, _upstreamHandler.Requests.Count);
        var weatherReqUri = _upstreamHandler.Requests[0];
        Assert.Equal("https", weatherReqUri.Scheme);
        Assert.Equal("api.openweathermap.org", weatherReqUri.Host);
        Assert.Equal("/data/2.5/weather", weatherReqUri.AbsolutePath);
        Assert.Contains("lat=16.0592", weatherReqUri.Query);
        Assert.Contains("lon=108.2484", weatherReqUri.Query);
        Assert.Contains("units=metric", weatherReqUri.Query);
        Assert.Contains("lang=vi", weatherReqUri.Query);
        Assert.Contains($"appid={FakeSecretKey}", weatherReqUri.Query);

        var forecastReqUri = _upstreamHandler.Requests[1];
        Assert.Equal("https", forecastReqUri.Scheme);
        Assert.Equal("api.openweathermap.org", forecastReqUri.Host);
        Assert.Equal("/data/2.5/forecast", forecastReqUri.AbsolutePath);
        Assert.Contains("lat=11.9404", forecastReqUri.Query);
        Assert.Contains("lon=108.4583", forecastReqUri.Query);

        // Verify logs never contain API key, OpenWeather query string, or coordinates (default HttpClient logs removed)
        AssertNoSensitiveLogs(_loggerProvider.Messages, "16.0592", "108.2484", "11.9404", "108.4583");

        // Verify no DB mutations occurred
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.Equal(0, await db.Users.CountAsync());
        Assert.Equal(0, await db.Trips.CountAsync());
        Assert.Equal(1, await db.Places.CountAsync());
    }

    [Fact]
    public async Task InvalidInputsAndMissingPlace_Return400Or404WithoutEchoingCoordinatesOrCallingUpstream()
    {
        await SeedPlaceAsync();
        _upstreamHandler.Reset();

        var invalidPayloads = new[]
        {
            "{}",
            """{"placeId":""}""",
            """{"placeId":"   "}""",
            """{"placeId":"dn-my-khe","latitude":16.0592,"longitude":108.2484}""",
            """{"placeId":"dn-my-khe","latitude":16.0592}""",
            """{"latitude":16.0544}""",
            """{"longitude":108.2022}""",
            """{"latitude":null,"longitude":108.2022}""",
            """{"latitude":"16.0544","longitude":108.2022}""",
            """{"latitude":91.1234,"longitude":108.2022}""",
            """{"latitude":-90.001,"longitude":108.2022}""",
            """{"latitude":16.0544,"longitude":180.5678}""",
            """{"latitude":16.0544,"longitude":-180.001}"""
        };

        foreach (var endpoint in new[] { "/api/weather/current", "/api/weather/forecast" })
        {
            foreach (var payload in invalidPayloads)
            {
                using var content = new StringContent(payload, Encoding.UTF8, "application/json");
                using var res = await _client.PostAsync(endpoint, content);
                Assert.Equal(HttpStatusCode.BadRequest, res.StatusCode);

                var body = await res.Content.ReadAsStringAsync();
                Assert.DoesNotContain("91.1234", body);
                Assert.DoesNotContain("180.5678", body);
                Assert.DoesNotContain("16.0544", body);
                Assert.DoesNotContain("108.2022", body);
                Assert.DoesNotContain("16.0592", body);
                Assert.DoesNotContain("108.2484", body);
            }

            using var missingRes = await _client.PostAsJsonAsync(endpoint, new { placeId = "unknown-place" });
            Assert.Equal(HttpStatusCode.NotFound, missingRes.StatusCode);
        }

        Assert.Empty(_upstreamHandler.Requests);
    }

    [Fact]
    public async Task UpstreamErrorsTimeoutsRedirectsAndOversizedBodies_AreSanitizedAndNeverLeakKey()
    {
        await SeedPlaceAsync();
        _loggerProvider.Clear();

        // 1. Upstream 401 echoing secret key -> 502 without leaking key or upstream body
        _upstreamHandler.Handler = (_, _) => new HttpResponseMessage(HttpStatusCode.Unauthorized)
        {
            Content = new StringContent($$"""{"cod":401,"message":"Invalid key {{FakeSecretKey}} for lat 16.0592"}""", Encoding.UTF8, "application/json")
        };
        var unauthRes = await _client.PostAsJsonAsync("/api/weather/current", new { placeId = "dn-my-khe" });
        Assert.Equal(HttpStatusCode.BadGateway, unauthRes.StatusCode);
        var unauthBody = await unauthRes.Content.ReadAsStringAsync();
        Assert.DoesNotContain(FakeSecretKey, unauthBody);
        Assert.DoesNotContain("Invalid key", unauthBody);
        Assert.DoesNotContain("16.0592", unauthBody);

        // 2. Upstream 429 -> 503
        _upstreamHandler.Handler = (_, _) => new HttpResponseMessage(HttpStatusCode.TooManyRequests)
        {
            Content = new StringContent("""{"cod":429,"message":"Too many requests"}""", Encoding.UTF8, "application/json")
        };
        var rateRes = await _client.PostAsJsonAsync("/api/weather/current", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.ServiceUnavailable, rateRes.StatusCode);

        // 3. Upstream 302 redirect -> 502 (redirects disabled)
        _upstreamHandler.Handler = (_, _) =>
        {
            var res = new HttpResponseMessage(HttpStatusCode.Found);
            res.Headers.Location = new Uri("https://evil.example/steal");
            return res;
        };
        var redirectRes = await _client.PostAsJsonAsync("/api/weather/current", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.BadGateway, redirectRes.StatusCode);

        // 4. Oversized streaming response (> 1,000,000 bytes without Content-Length) -> 502
        _upstreamHandler.Handler = (_, _) => new HttpResponseMessage(HttpStatusCode.OK)
        {
            Content = new StreamContent(new OversizedRepeatingStream(OpenWeatherClient.MaxResponseBytes + 8192))
        };
        var hugeRes = await _client.PostAsJsonAsync("/api/weather/forecast", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.BadGateway, hugeRes.StatusCode);

        // 5. Upstream timeout -> 504 sanitized
        _upstreamHandler.AsyncHandler = async (_, ct) =>
        {
            await Task.Delay(TimeSpan.FromSeconds(5), ct);
            return JsonResponse(HttpStatusCode.OK, "{}");
        };
        var timeoutRes = await _client.PostAsJsonAsync("/api/weather/current", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.GatewayTimeout, timeoutRes.StatusCode);
        var timeoutBody = await timeoutRes.Content.ReadAsStringAsync();
        Assert.DoesNotContain(FakeSecretKey, timeoutBody);
        Assert.DoesNotContain("openweathermap", timeoutBody, StringComparison.OrdinalIgnoreCase);

        // 6. Invalid JSON / wrong cod -> 502
        _upstreamHandler.AsyncHandler = null;
        _upstreamHandler.Handler = (_, _) => JsonResponse(HttpStatusCode.OK, """{"cod":404,"message":"city not found"}""");
        var badPayloadRes = await _client.PostAsJsonAsync("/api/weather/current", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.BadGateway, badPayloadRes.StatusCode);

        // 7. Upstream HttpRequestException embedding secret URL -> 502 without leaking URL/key in body or logs
        _upstreamHandler.Handler = (_, _) =>
            throw new HttpRequestException($"Failed https://api.openweathermap.org/data/2.5/weather?appid={FakeSecretKey}");
        var netErrRes = await _client.PostAsJsonAsync("/api/weather/current", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.BadGateway, netErrRes.StatusCode);
        var netErrBody = await netErrRes.Content.ReadAsStringAsync();
        Assert.DoesNotContain(FakeSecretKey, netErrBody);
        Assert.DoesNotContain("openweathermap", netErrBody, StringComparison.OrdinalIgnoreCase);

        AssertNoSensitiveLogs(_loggerProvider.Messages, "16.0592", "108.2484");
    }

    [Fact]
    public async Task MissingApiKey_Returns503WithoutCallingUpstream()
    {
        await using var unconfiguredFactory = CreateFactory("", TimeSpan.FromSeconds(2));
        using (var scope = unconfiguredFactory.Services.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Database.EnsureCreatedAsync();
        }
        using var client = unconfiguredFactory.CreateClient(new WebApplicationFactoryClientOptions
        {
            BaseAddress = new Uri("https://localhost"),
            AllowAutoRedirect = false
        });

        _upstreamHandler.Reset();
        var res = await client.PostAsJsonAsync("/api/weather/current", new { latitude = 16.0592, longitude = 108.2484 });
        Assert.Equal(HttpStatusCode.ServiceUnavailable, res.StatusCode);
        Assert.Empty(_upstreamHandler.Requests);
    }

    private static HttpResponseMessage JsonResponse(HttpStatusCode status, string json) => new(status)
    {
        Content = new StringContent(json, Encoding.UTF8, "application/json")
    };

    private static void AssertNoSensitiveLogs(IEnumerable<string> messages, params string[] coordinates)
    {
        foreach (var msg in messages)
        {
            Assert.DoesNotContain(FakeSecretKey, msg);
            Assert.DoesNotContain("appid=", msg, StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain("api.openweathermap.org", msg, StringComparison.OrdinalIgnoreCase);
            foreach (var coord in coordinates)
                Assert.DoesNotContain(coord, msg);
        }
    }

    private sealed class StubOpenWeatherHandler : HttpMessageHandler
    {
        public List<Uri> Requests { get; } = [];
        public Func<HttpRequestMessage, CancellationToken, Task<HttpResponseMessage>>? AsyncHandler { get; set; }
        public Func<HttpRequestMessage, CancellationToken, HttpResponseMessage>? Handler { get; set; }

        public void Reset()
        {
            Requests.Clear();
            AsyncHandler = null;
            Handler = null;
        }

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            if (request.RequestUri is not null)
                Requests.Add(request.RequestUri);

            if (AsyncHandler is not null)
                return AsyncHandler(request, cancellationToken);

            if (Handler is not null)
                return Task.FromResult(Handler(request, cancellationToken));

            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.InternalServerError));
        }
    }

    private sealed class OversizedRepeatingStream(int totalBytes) : Stream
    {
        private static readonly byte[] Chunk = Encoding.UTF8.GetBytes("""{"weather":[{"id":800,"description":"clear","icon":"01d"}],""");
        private int _remaining = totalBytes;

        public override bool CanRead => true;
        public override bool CanSeek => false;
        public override bool CanWrite => false;
        public override long Length => throw new NotSupportedException();
        public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }
        public override void Flush() { }
        public override int Read(byte[] buffer, int offset, int count)
        {
            if (_remaining <= 0) return 0;
            var toCopy = Math.Min(count, _remaining);
            for (var i = 0; i < toCopy; i++)
                buffer[offset + i] = Chunk[i % Chunk.Length];
            _remaining -= toCopy;
            return toCopy;
        }
        public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
        public override void SetLength(long value) => throw new NotSupportedException();
        public override void Write(byte[] buffer, int offset, int count) => throw new NotSupportedException();
    }

    private sealed class RecordingLoggerProvider : ILoggerProvider
    {
        private readonly ConcurrentQueue<string> _messages = new();
        public IReadOnlyCollection<string> Messages => _messages.ToArray();
        public void Clear() { while (_messages.TryDequeue(out _)) { } }
        public ILogger CreateLogger(string categoryName) => new RecordingLogger(categoryName, _messages);
        public void Dispose() { }

        private sealed class RecordingLogger(string category, ConcurrentQueue<string> messages) : ILogger
        {
            public IDisposable? BeginScope<TState>(TState state) where TState : notnull => null;
            public bool IsEnabled(LogLevel logLevel) => true;
            public void Log<TState>(LogLevel logLevel, EventId eventId, TState state, Exception? exception, Func<TState, Exception?, string> formatter)
            {
                var line = $"{category}: {formatter(state, exception)}";
                if (exception is not null) line += $" | {exception}";
                messages.Enqueue(line);
            }
        }
    }
}
