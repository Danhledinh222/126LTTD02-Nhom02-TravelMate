using System.Net;
using System.Net.Http.Json;
using System.Text;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Tests.Fakes;

namespace TravelMate.Api.Tests;

public sealed class AuthApiIntegrationTests : IAsyncLifetime
{
    private readonly SqliteConnection _connection = new("DataSource=:memory:");
    private WebApplicationFactory<Program> _factory = null!;
    private FakeCloudinaryService _fakeCloudinary = null!;
    private HttpClient _client = null!;

    public async Task InitializeAsync()
    {
        await _connection.OpenAsync();
        _connection.CreateCollation("Latin1_General_100_BIN2", StringComparer.Ordinal.Compare);
        _fakeCloudinary = new FakeCloudinaryService();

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
                    services.AddSingleton<ICloudinaryService>(_fakeCloudinary);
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

    private async Task<HttpResponseMessage> SendJsonAsync(HttpMethod method, string path, string uid, string jsonBody)
    {
        using var req = new HttpRequestMessage(method, path);
        req.Headers.Add("X-Dev-Uid", uid);
        req.Content = new StringContent(jsonBody, Encoding.UTF8, "application/json");
        return await _client.SendAsync(req);
    }

    [Fact]
    public async Task PutMe_OmittedAvatarRetainsExisting_ExplicitNullClearsAndCleansUp_AndValidatesOwnership()
    {
        var uid = "ApiUser1";

        // 1. Login ignores legacy avatarUrl and creates empty location/avatar
        using (var loginRes = await SendJsonAsync(HttpMethod.Post, "/api/auth/login", uid,
            """{"name":"Initial","avatarUrl":"https://lh3.googleusercontent.com/a/google=s96-c"}"""))
        {
            Assert.Equal(HttpStatusCode.OK, loginRes.StatusCode);
            var user = await loginRes.Content.ReadFromJsonAsync<UserResponse>();
            Assert.NotNull(user);
            Assert.Null(user!.Location);
            Assert.Null(user.AvatarUrl);
        }

        // 2. Rejects non-owned / wrong-folder / non-HTTPS avatarUrl on PUT /api/auth/me
        foreach (var badUrl in new[]
        {
            "http://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/ApiUser1/a.jpg",
            "https://lh3.googleusercontent.com/a/google=s96-c",
            "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/OtherUser/a.jpg",
            "https://res.cloudinary.com/demo/image/upload/v1/travelmate/trips/ApiUser1/a.jpg"
        })
        {
            using var badRes = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid,
                $$"""{"name":"Edited","location":"Hanoi","avatarUrl":"{{badUrl}}"}""");
            Assert.Equal(HttpStatusCode.BadRequest, badRes.StatusCode);
        }

        // 3. Sets owned Cloudinary avatar and location
        var avatar1 = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/ApiUser1/av1.jpg";
        using (var setRes = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid,
            $$"""{"name":"Edited","location":"  Da Nang  ","avatarUrl":"{{avatar1}}"}"""))
        {
            Assert.Equal(HttpStatusCode.OK, setRes.StatusCode);
            var user = await setRes.Content.ReadFromJsonAsync<UserResponse>();
            Assert.Equal("Edited", user!.Name);
            Assert.Equal("Da Nang", user.Location);
            Assert.Equal(avatar1, user.AvatarUrl);
        }

        // 4. Omitting avatarUrl retains existing avatar1 and does NOT delete from Cloudinary
        using (var retainRes = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid,
            """{"name":"Edited 2","location":"Hue"}"""))
        {
            Assert.Equal(HttpStatusCode.OK, retainRes.StatusCode);
            var user = await retainRes.Content.ReadFromJsonAsync<UserResponse>();
            Assert.Equal("Edited 2", user!.Name);
            Assert.Equal("Hue", user.Location);
            Assert.Equal(avatar1, user.AvatarUrl);
            Assert.Empty(_fakeCloudinary.DeletedPublicIds);
        }

        // 5. Updating to avatar2 cleans up avatar1
        var avatar2 = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/ApiUser1/av2.jpg";
        using (var swapRes = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid,
            $$"""{"name":"Edited 2","location":"Hue","avatarUrl":"{{avatar2}}"}"""))
        {
            Assert.Equal(HttpStatusCode.OK, swapRes.StatusCode);
            Assert.Equal(["travelmate/avatars/ApiUser1/av1"], _fakeCloudinary.DeletedPublicIds);
        }

        // 6. Explicit null clears location & avatarUrl and cleans up avatar2
        using (var clearRes = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid,
            """{"name":"Edited 3","location":null,"avatarUrl":null}"""))
        {
            Assert.Equal(HttpStatusCode.OK, clearRes.StatusCode);
            var user = await clearRes.Content.ReadFromJsonAsync<UserResponse>();
            Assert.Null(user!.Location);
            Assert.Null(user.AvatarUrl);
            Assert.Equal(
                ["travelmate/avatars/ApiUser1/av1", "travelmate/avatars/ApiUser1/av2"],
                _fakeCloudinary.DeletedPublicIds);
        }
    }

    [Fact]
    public async Task DeleteMedia_ProtectsReferencedAssetsAcrossOwners_AndDeletesUnreferencedOwnedAsset()
    {
        var uid   = "MediaUser1";
        var other = "MediaUser2";

        using (var r1 = await SendJsonAsync(HttpMethod.Post, "/api/auth/login", uid, "{}"))
            Assert.Equal(HttpStatusCode.OK, r1.StatusCode);
        using (var r2 = await SendJsonAsync(HttpMethod.Post, "/api/auth/login", other, "{}"))
            Assert.Equal(HttpStatusCode.OK, r2.StatusCode);

        var ownedAvatarUrl = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/MediaUser1/av_keep.jpg";
        var ownedAvatarId  = "travelmate/avatars/MediaUser1/av_keep";
        var ownedTripUrl   = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/trips/MediaUser1/trip_keep.jpg";
        var ownedTripId    = "travelmate/trips/MediaUser1/trip_keep";
        var unreferencedId = "travelmate/trips/MediaUser1/orphan_img";

        // Attach ownedAvatarUrl to MediaUser1's profile
        using (var putMe = await SendJsonAsync(HttpMethod.Put, "/api/auth/me", uid,
            $$"""{"name":"Media User","avatarUrl":"{{ownedAvatarUrl}}"}"""))
            Assert.Equal(HttpStatusCode.OK, putMe.StatusCode);

        // Attach ownedTripUrl to MediaUser2's trip stop (cross-owner reference)
        using (var createTrip = await SendJsonAsync(HttpMethod.Post, "/api/trips", other,
            $$"""
            {
              "name":"Shared image trip",
              "destinationId":"da-nang",
              "destinationName":"Da Nang",
              "startDate":"2027-01-10",
              "endDate":"2027-01-12",
              "budget":500000,
              "people":1,
              "travelType":"solo",
              "interests":["food"],
              "pace":"balanced",
              "stops":[{"position":0,"title":"Stop 1","category":"food","imageUrl":"{{ownedTripUrl}}","cost":0,"day":0,"time":"09:00","description":""}],
              "expenses":[]
            }
            """))
            Assert.Equal(HttpStatusCode.Created, createTrip.StatusCode);

        // Referenced by owner avatar -> 409 Conflict
        using (var delAvatar = await SendEmptyAsync(HttpMethod.Delete, $"/api/media/images?publicId={Uri.EscapeDataString(ownedAvatarId)}", uid))
            Assert.Equal(HttpStatusCode.Conflict, delAvatar.StatusCode);

        // Referenced by another user's trip stop -> 409 Conflict
        using (var delCross = await SendEmptyAsync(HttpMethod.Delete, $"/api/media/images?publicId={Uri.EscapeDataString(ownedTripId)}", uid))
            Assert.Equal(HttpStatusCode.Conflict, delCross.StatusCode);

        // Owned by someone else -> 403 Forbidden
        using (var delOther = await SendEmptyAsync(HttpMethod.Delete, $"/api/media/images?publicId={Uri.EscapeDataString(ownedTripId)}", other))
            Assert.Equal(HttpStatusCode.Forbidden, delOther.StatusCode);

        // Unreferenced owned asset -> 204 NoContent and deleted
        using (var delOrphan = await SendEmptyAsync(HttpMethod.Delete, $"/api/media/images?publicId={Uri.EscapeDataString(unreferencedId)}", uid))
            Assert.Equal(HttpStatusCode.NoContent, delOrphan.StatusCode);

        Assert.Equal([unreferencedId], _fakeCloudinary.DeletedPublicIds);
    }

    private async Task<HttpResponseMessage> SendEmptyAsync(HttpMethod method, string path, string uid)
    {
        using var req = new HttpRequestMessage(method, path);
        req.Headers.Add("X-Dev-Uid", uid);
        return await _client.SendAsync(req);
    }
}
