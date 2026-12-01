using System.Text;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using TravelMate.Api.Data;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Tests.Fakes;

namespace TravelMate.Api.Tests;

/// <summary>An isolated relational database and test auth scheme per test, with no external media service.</summary>
public abstract class AuthenticatedApiTestBase : IAsyncLifetime
{
    private readonly SqliteConnection _connection = new("DataSource=:memory:");
    private WebApplicationFactory<Program> _factory = null!;
    private protected FakeCloudinaryService FakeCloudinary { get; } = new();
    protected HttpClient Client { get; private set; } = null!;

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
                    services.AddSingleton<ICloudinaryService>(FakeCloudinary);
                    ConfigureTestServices(services);
                });
            });

        using var scope = _factory.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        await db.Database.EnsureCreatedAsync();
        Client = _factory.CreateClient(new WebApplicationFactoryClientOptions
        {
            BaseAddress = new Uri("https://localhost"), AllowAutoRedirect = false
        });
    }

    public async Task DisposeAsync()
    {
        Client.Dispose();
        await _factory.DisposeAsync();
        await _connection.DisposeAsync();
    }

    protected virtual void ConfigureTestServices(IServiceCollection services) { }

    protected IServiceScope CreateScope() => _factory.Services.CreateScope();

    protected async Task<HttpResponseMessage> SendJsonAsync(HttpMethod method, string path, string uid, string jsonBody)
    {
        using var request = new HttpRequestMessage(method, path);
        request.Headers.Add("X-Dev-Uid", uid);
        request.Content = new StringContent(jsonBody, Encoding.UTF8, "application/json");
        return await Client.SendAsync(request);
    }

    protected async Task<HttpResponseMessage> SendEmptyAsync(HttpMethod method, string path, string uid)
    {
        using var request = new HttpRequestMessage(method, path);
        request.Headers.Add("X-Dev-Uid", uid);
        return await Client.SendAsync(request);
    }
}
