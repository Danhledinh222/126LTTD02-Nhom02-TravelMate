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
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Places;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Tests.Fakes;

namespace TravelMate.Api.Tests;

public sealed class PlacesApiIntegrationTests : IAsyncLifetime
{
    private readonly SqliteConnection _connection = new("DataSource=:memory:");
    private WebApplicationFactory<Program> _factory = null!;
    private HttpClient _client = null!;

    public async Task InitializeAsync()
    {
        await _connection.OpenAsync();
        _connection.CreateCollation("Latin1_General_100_BIN2", StringComparer.Ordinal.Compare);

        _factory = new WebApplicationFactory<Program>()
            .WithWebHostBuilder(builder =>
            {
                builder.UseEnvironment("Development");
                builder.UseSetting("ConnectionStrings:TravelMate", "Server=(localdb)\\MSSQLLocalDB;Database=UnusedTestDb;Trusted_Connection=True");
                builder.UseSetting("Firebase:ProjectId", "your-firebase-project-id");
                builder.UseSetting("Firebase:AllowDevAuth", "true");
                builder.UseSetting("Cloudinary:CloudName", "demo");
                builder.UseSetting("Cloudinary:FolderPrefix", "travelmate");
                builder.ConfigureServices(services =>
                {
                    services.RemoveAll<IDbContextOptionsConfiguration<TravelMateDbContext>>();
                    services.RemoveAll<DbContextOptions<TravelMateDbContext>>();
                    services.RemoveAll<TravelMateDbContext>();
                    services.AddDbContext<TravelMateDbContext>(options => options.UseSqlite(_connection));

                    services.RemoveAll<ICloudinaryService>();
                    services.AddSingleton<ICloudinaryService>(new FakeCloudinaryService());
                });
            });

        using (var scope = _factory.Services.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
            await db.Database.EnsureCreatedAsync();
        }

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

    private async Task ClearPlacesAsync()
    {
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        await db.Places.ExecuteDeleteAsync();
    }

    private async Task SeedSampleRegionsAsync()
    {
        await ClearPlacesAsync();

        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();

        db.Places.AddRange(
            new Place
            {
                Id = "dn-my-khe",
                Name = "Bãi biển Mỹ Khê",
                Description = "Bãi biển cát trắng dài và sóng êm tại Đà Nẵng.",
                Category = "beach",
                RegionId = "da-nang",
                RegionName = "Đà Nẵng",
                CountryCode = "VN",
                Latitude = 16.0592,
                Longitude = 108.2484,
                SourceUrl = "https://vi.wikipedia.org/wiki/My_Khe",
                VerifiedOn = new DateOnly(2026, 11, 15),
                ImageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/MyKhe.jpg",
                ImageSourceUrl = "https://commons.wikimedia.org/wiki/File:MyKhe.jpg",
                ImageCredit = "Wikimedia Contributor",
                ImageLicense = "CC BY-SA 4.0"
            },
            new Place
            {
                Id = "dn-hai-van",
                Name = "Đèo Hải Vân",
                Description = "Cung đèo ven biển nối Đà Nẵng và Thừa Thiên Huế.",
                Category = "nature",
                RegionId = "da-nang",
                RegionName = "Đà Nẵng",
                CountryCode = "VN",
                Latitude = 16.1886,
                Longitude = 108.1306,
                SourceUrl = "https://vi.wikipedia.org/wiki/Deo_Hai_Van",
                VerifiedOn = new DateOnly(2026, 11, 15)
            },
            new Place
            {
                Id = "dn-banh-mi-phuong-branch",
                Name = "Chợ Hàn",
                Description = "Khu chợ trung tâm nổi tiếng với đặc sản mì Quảng và quà lưu niệm.",
                Category = "food",
                RegionId = "da-nang",
                RegionName = "Đà Nẵng",
                CountryCode = "VN",
                Latitude = 16.0680,
                Longitude = 108.2240,
                SourceUrl = "https://vi.wikipedia.org/wiki/Cho_Han",
                VerifiedOn = new DateOnly(2026, 11, 15)
            },
            new Place
            {
                Id = "db-dien-bien-phu",
                Name = "Di tích Điện Biên Phủ",
                Description = "Quần thể di tích lịch sử tại lòng chảo Mường Thanh.",
                Category = "culture",
                RegionId = "dien-bien",
                RegionName = "Điện Biên",
                CountryCode = "VN",
                Latitude = 21.3860,
                Longitude = 103.0160,
                SourceUrl = "https://vi.wikipedia.org/wiki/Dien_Bien_Phu",
                VerifiedOn = new DateOnly(2026, 11, 16)
            },
            new Place
            {
                Id = "db-pha-din",
                Name = "Đèo Pha Đin",
                Description = "Một trong tứ đại đỉnh đèo vùng Tây Bắc Việt Nam.",
                Category = "nature",
                RegionId = "dien-bien",
                RegionName = "Điện Biên",
                CountryCode = "VN",
                Latitude = 21.5847,
                Longitude = 103.5044,
                SourceUrl = "https://vi.wikipedia.org/wiki/Deo_Pha_Din",
                VerifiedOn = new DateOnly(2026, 11, 16)
            });

        await db.SaveChangesAsync();
    }

    [Fact]
    public async Task EmptyCatalog_ReturnsEmptyPagesEmptyRegionsAnd404ById()
    {
        await ClearPlacesAsync();

        var listRes = await _client.GetAsync("/api/places?regionId=&q=&category=&page=&pageSize=");
        Assert.Equal(HttpStatusCode.OK, listRes.StatusCode);
        var list = await listRes.Content.ReadFromJsonAsync<PlacePageResponse>();
        Assert.NotNull(list);
        Assert.Empty(list!.Items);
        Assert.Equal(1, list.Page);
        Assert.Equal(20, list.PageSize);
        Assert.False(list.HasMore);

        var regionsRes = await _client.GetAsync("/api/places/regions");
        Assert.Equal(HttpStatusCode.OK, regionsRes.StatusCode);
        var regions = await regionsRes.Content.ReadFromJsonAsync<List<PlaceRegionResponse>>();
        Assert.NotNull(regions);
        Assert.Empty(regions!);

        var nearbyRes = await _client.PostAsJsonAsync("/api/places/nearby", new
        {
            latitude = 16.0544,
            longitude = 108.2022
        });
        Assert.Equal(HttpStatusCode.OK, nearbyRes.StatusCode);
        var nearby = await nearbyRes.Content.ReadFromJsonAsync<PlacePageResponse>();
        Assert.NotNull(nearby);
        Assert.Empty(nearby!.Items);
        Assert.False(nearby.HasMore);

        var byIdRes = await _client.GetAsync("/api/places/non-existent");
        Assert.Equal(HttpStatusCode.NotFound, byIdRes.StatusCode);
    }

    [Fact]
    public async Task TwoFarApartRegions_NoDefaultCity_FiltersAndPaginatesDeterministically()
    {
        await SeedSampleRegionsAsync();

        // No regionId filter -> spans both Da Nang and Dien Bien (no default city)
        var allPage1Res = await _client.GetAsync("/api/places?page=1&pageSize=2");
        Assert.Equal(HttpStatusCode.OK, allPage1Res.StatusCode);
        var allPage1 = await allPage1Res.Content.ReadFromJsonAsync<PlacePageResponse>();
        Assert.NotNull(allPage1);
        Assert.Equal(2, allPage1!.Items.Count);
        Assert.Equal(1, allPage1.Page);
        Assert.Equal(2, allPage1.PageSize);
        Assert.True(allPage1.HasMore);

        var allPage2 = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?page=2&pageSize=2");
        var allPage3 = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?page=3&pageSize=2");
        Assert.NotNull(allPage2);
        Assert.NotNull(allPage3);
        Assert.True(allPage2!.HasMore);
        Assert.Single(allPage3!.Items);
        Assert.False(allPage3.HasMore);

        var combinedIds = allPage1.Items
            .Concat(allPage2.Items)
            .Concat(allPage3.Items)
            .Select(x => x.Id)
            .ToList();
        Assert.Equal(5, combinedIds.Count);
        Assert.Equal(5, combinedIds.Distinct().Count());

        // Repeat page 1 to verify deterministic ordering
        var repeatPage1 = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?page=1&pageSize=2");
        Assert.Equal(allPage1.Items.Select(x => x.Id), repeatPage1!.Items.Select(x => x.Id));

        // Region + category filters
        var dnNature = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?regionId=da-nang&category=NATURE");
        Assert.NotNull(dnNature);
        Assert.Single(dnNature!.Items);
        Assert.Equal("dn-hai-van", dnNature.Items[0].Id);
        Assert.Null(dnNature.Items[0].DistanceKm);

        var allNature = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?category=nature");
        Assert.NotNull(allNature);
        Assert.Equal(2, allNature!.Items.Count);
        Assert.Contains(allNature.Items, x => x.RegionId == "da-nang");
        Assert.Contains(allNature.Items, x => x.RegionId == "dien-bien");

        // Regions endpoint
        var regions = await _client.GetFromJsonAsync<List<PlaceRegionResponse>>("/api/places/regions");
        Assert.NotNull(regions);
        Assert.Equal(2, regions!.Count);
        Assert.Contains(regions, r => r.Id == "da-nang" && r.Name == "Đà Nẵng" && r.CountryCode == "VN");
        Assert.Contains(regions, r => r.Id == "dien-bien" && r.Name == "Điện Biên" && r.CountryCode == "VN");

        // Get by ID including optional image attribution fields & VerifiedOn DateOnly JSON format
        var rawById = await _client.GetStringAsync("/api/places/dn-my-khe");
        using var doc = JsonDocument.Parse(rawById);
        var root = doc.RootElement;
        Assert.Equal("dn-my-khe", root.GetProperty("id").GetString());
        Assert.Equal("2026-11-15", root.GetProperty("verifiedOn").GetString());
        Assert.Equal("Wikimedia Contributor", root.GetProperty("imageCredit").GetString());
        Assert.Equal("CC BY-SA 4.0", root.GetProperty("imageLicense").GetString());
        Assert.False(root.TryGetProperty("distanceKm", out _));
    }

    [Fact]
    public async Task Search_SupportsAccentInsensitiveQueriesIncludingVietnameseD()
    {
        await SeedSampleRegionsAsync();

        // Đèo Hải Vân via accentless "deo hai van"
        var haiVan = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=  deo   hai   van  ");
        Assert.NotNull(haiVan);
        Assert.Single(haiVan!.Items);
        Assert.Equal("dn-hai-van", haiVan.Items[0].Id);

        // Điện Biên via accentless "dien bien" (matches both places in Điện Biên)
        var dienBien = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=dien bien");
        Assert.NotNull(dienBien);
        Assert.Equal(2, dienBien!.Items.Count);
        Assert.All(dienBien.Items, p => Assert.Equal("dien-bien", p.RegionId));

        // Đèo Pha Đin via both accented and unaccented
        var phaDinNoAccent = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=deo pha din");
        var phaDinWithAccent = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=%C4%90%C3%A8o%20Pha%20%C4%90in");
        Assert.Single(phaDinNoAccent!.Items);
        Assert.Equal("db-pha-din", phaDinNoAccent.Items[0].Id);
        Assert.Equal(phaDinNoAccent.Items[0].Id, phaDinWithAccent!.Items[0].Id);

        // Description search without accents
        var miQuang = await _client.GetFromJsonAsync<PlacePageResponse>("/api/places?q=mi quang");
        Assert.Single(miQuang!.Items);
        Assert.Equal("dn-banh-mi-phuong-branch", miQuang.Items[0].Id);
    }

    [Fact]
    public async Task Nearby_ReturnsDistanceOrderedPlacesWithinRadius_WithoutPersistingLocation()
    {
        await SeedSampleRegionsAsync();

        // Center near Cho Han / My Khe in Da Nang, radius 10 km -> includes Cho Han & My Khe, excludes Deo Hai Van (~16.7 km) and Dien Bien (~790 km)
        var res = await _client.PostAsJsonAsync("/api/places/nearby", new
        {
            latitude = 16.0680,
            longitude = 108.2240,
            radiusKm = 10.0,
            page = 1,
            pageSize = 1
        });
        Assert.Equal(HttpStatusCode.OK, res.StatusCode);

        var page1 = await res.Content.ReadFromJsonAsync<PlacePageResponse>();
        Assert.NotNull(page1);
        Assert.Single(page1!.Items);
        Assert.True(page1.HasMore);
        Assert.Equal("dn-banh-mi-phuong-branch", page1.Items[0].Id);
        Assert.Equal(0.0, page1.Items[0].DistanceKm);

        var page2Res = await _client.PostAsJsonAsync("/api/places/nearby", new
        {
            latitude = 16.0680,
            longitude = 108.2240,
            radiusKm = 10.0,
            page = 2,
            pageSize = 1
        });
        var page2 = await page2Res.Content.ReadFromJsonAsync<PlacePageResponse>();
        Assert.NotNull(page2);
        Assert.Single(page2!.Items);
        Assert.False(page2.HasMore);
        Assert.Equal("dn-my-khe", page2.Items[0].Id);
        Assert.True(page2.Items[0].DistanceKm is > 2.0 and < 4.0);

        // Category filter on nearby
        var natureRes = await _client.PostAsJsonAsync("/api/places/nearby", new
        {
            latitude = 16.0680,
            longitude = 108.2240,
            radiusKm = 25.0,
            category = "nature"
        });
        var nature = await natureRes.Content.ReadFromJsonAsync<PlacePageResponse>();
        Assert.Single(nature!.Items);
        Assert.Equal("dn-hai-van", nature.Items[0].Id);

        // Verify no user/trip/place mutations occurred
        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        Assert.Equal(0, await db.Users.CountAsync());
        Assert.Equal(0, await db.Trips.CountAsync());
        Assert.Equal(5, await db.Places.CountAsync());
    }

    [Fact]
    public async Task InvalidCoordinatesRadiusAndPaginationLimits_Return400WithoutEchoingCoordinates()
    {
        await SeedSampleRegionsAsync();

        // Malformed / missing / out-of-range coordinates for POST /api/places/nearby
        var invalidPayloads = new[]
        {
            "{}",
            """{"latitude":16.0544}""",
            """{"longitude":108.2022}""",
            """{"latitude":null,"longitude":108.2022}""",
            """{"latitude":"16.0544","longitude":108.2022}""",
            """{"latitude":91.1234,"longitude":108.2022}""",
            """{"latitude":-90.001,"longitude":108.2022}""",
            """{"latitude":16.0544,"longitude":180.5678}""",
            """{"latitude":16.0544,"longitude":-180.001}""",
            """{"latitude":16.0544,"longitude":108.2022,"radiusKm":0}""",
            """{"latitude":16.0544,"longitude":108.2022,"radiusKm":0.05}""",
            """{"latitude":16.0544,"longitude":108.2022,"radiusKm":100.1}""",
            """{"latitude":16.0544,"longitude":108.2022,"page":0}""",
            """{"latitude":16.0544,"longitude":108.2022,"page":1001}""",
            """{"latitude":16.0544,"longitude":108.2022,"pageSize":0}""",
            """{"latitude":16.0544,"longitude":108.2022,"pageSize":101}"""
        };

        foreach (var payload in invalidPayloads)
        {
            using var content = new StringContent(payload, Encoding.UTF8, "application/json");
            using var res = await _client.PostAsync("/api/places/nearby", content);
            Assert.Equal(HttpStatusCode.BadRequest, res.StatusCode);

            var body = await res.Content.ReadAsStringAsync();
            Assert.DoesNotContain("91.1234", body);
            Assert.DoesNotContain("180.5678", body);
            Assert.DoesNotContain("16.0544", body);
            Assert.DoesNotContain("108.2022", body);
        }

        // Invalid pagination / query bounds for GET /api/places
        var longQuery = new string('a', 121);
        var longRegion = new string('r', 101);
        var longCategory = new string('c', 65);
        foreach (var invalidUrl in new[]
        {
            "/api/places?page=0",
            "/api/places?page=-1",
            "/api/places?page=1001",
            "/api/places?pageSize=0",
            "/api/places?pageSize=-5",
            "/api/places?pageSize=101",
            "/api/places?page=abc",
            $"/api/places?q={longQuery}",
            $"/api/places?regionId={longRegion}",
            $"/api/places?category={longCategory}"
        })
        {
            using var res = await _client.GetAsync(invalidUrl);
            Assert.Equal(HttpStatusCode.BadRequest, res.StatusCode);
        }
    }

    [Fact]
    public void SqlServerDbContextModel_HasPlacesDbSetAndNoPendingModelChanges()
    {
        var options = new DbContextOptionsBuilder<TravelMateDbContext>()
            .UseSqlServer("Server=(localdb)\\MSSQLLocalDB;Database=TravelMateDesignTimeCheck;Trusted_Connection=True")
            .Options;

        using var db = new TravelMateDbContext(options);
        Assert.False(db.Database.HasPendingModelChanges());

        var entityType = db.Model.FindEntityType(typeof(Place));
        Assert.NotNull(entityType);
        Assert.Equal("Places", entityType!.GetTableName());
        Assert.Equal("date", entityType.FindProperty(nameof(Place.VerifiedOn))!.GetColumnType());
        Assert.Equal(typeof(DateOnly), entityType.FindProperty(nameof(Place.VerifiedOn))!.ClrType);
    }
}
