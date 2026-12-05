using System.Globalization;
using System.Threading.RateLimiting;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.Data.SqlClient;
using Microsoft.EntityFrameworkCore;
using Microsoft.OpenApi;
using TravelMate.Api.Authorization;
using TravelMate.Api.Data;
using TravelMate.Api.Middleware;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;

var builder = WebApplication.CreateBuilder(args);
// These retired settings must not silently start a host with real Firebase and Cloudinary writes.
if (builder.Configuration["TravelMateDemo:Enabled"] is string flag && (!bool.TryParse(flag, out var enabled) || enabled))
    throw new InvalidOperationException("TravelMateDemo:Enabled is no longer supported. Remove the setting to start the API.");
var connectionString = builder.Configuration.GetConnectionString("TravelMate")
    ?? throw new InvalidOperationException("Hãy đặt ConnectionStrings__TravelMate để kết nối SQL Server.");
var catalog = new SqlConnectionStringBuilder(connectionString).InitialCatalog.Trim();
if (catalog.Equals("TravelMateDemoDb", StringComparison.OrdinalIgnoreCase) ||
    (catalog.StartsWith("TMDemo_", StringComparison.OrdinalIgnoreCase) && Guid.TryParseExact(catalog.AsSpan(7), "N", out _)))
    throw new InvalidOperationException("The API cannot run against a retired demo database. Configure ConnectionStrings:TravelMate.");

builder.Services.AddDbContext<TravelMateDbContext>(options => options.UseSqlServer(connectionString));
builder.Services.AddFirebaseAuthentication(builder.Configuration, builder.Environment);
builder.Services.AddAuthorizationBuilder().AddPolicy(AdminRequirement.PolicyName, policy =>
    policy.RequireAuthenticatedUser().AddRequirements(new AdminRequirement()));
builder.Services.AddScoped<IAuthorizationHandler, AdminAuthorizationHandler>();
builder.Services.AddScoped<IAdminOverviewService, AdminOverviewService>();
builder.Services.AddScoped<AdminPlaceService>();
builder.Services.AddScoped<AdminCategoryService>();
builder.Services.AddScoped<AdminUserService>();
builder.Services.AddScoped<AdminUserManagementService>();
builder.Services.AddScoped<IAuthService, AuthService>();
builder.Services.AddScoped<ITripService, TripService>();
builder.Services.AddScoped<IPlaceService, PlaceService>();
builder.Services.AddSingleton(new OpenWeatherClientOptions());
builder.Services.AddScoped<IWeatherService, WeatherService>();
builder.Services.AddHttpClient<IOpenWeatherClient, OpenWeatherClient>(client =>
{
    client.BaseAddress = new Uri(OpenWeatherClient.BaseAddress, UriKind.Absolute);
    // The service's deadline covers the headers and body together.
    client.Timeout = Timeout.InfiniteTimeSpan;
})
.ConfigurePrimaryHttpMessageHandler(() => new SocketsHttpHandler
{
    AllowAutoRedirect = false,
    UseCookies = false,
    ConnectTimeout = TimeSpan.FromSeconds(5),
    // This client uses an appid query parameter. Do not emit request diagnostics or propagate trace headers.
    ActivityHeadersPropagator = null
})
.RemoveAllLoggers();
builder.Services.AddScoped<PlannerService>();
builder.Services.AddSingleton(new GeminiClientOptions());
builder.Services.AddHttpClient<IGeminiClient, GeminiClient>(client =>
{
    client.Timeout = Timeout.InfiniteTimeSpan; // GeminiClient sets a deadline including body reads.
})
.ConfigurePrimaryHttpMessageHandler(() => new SocketsHttpHandler
{
    AllowAutoRedirect = false,
    UseCookies = false,
    // Do not drain rejected responses: their bytes and duration may exceed our caps.
    MaxResponseDrainSize = 0,
    MaxResponseHeadersLength = 16, // KiB
    ActivityHeadersPropagator = null
})
.RemoveAllLoggers();
builder.Services.AddRateLimiter(options =>
{
    options.RejectionStatusCode = StatusCodes.Status429TooManyRequests;
    // One shared, finite bucket per instance keeps total paid traffic bounded even across IPs.
    options.AddTokenBucketLimiter(PlannerService.RatePolicy, limiter =>
    {
        limiter.TokenLimit = 10;
        limiter.TokensPerPeriod = 1;
        limiter.ReplenishmentPeriod = TimeSpan.FromSeconds(6);
        limiter.AutoReplenishment = true;
        limiter.QueueLimit = 0;
    });
    options.OnRejected = async (context, token) =>
    {
        if (context.Lease.TryGetMetadata(MetadataName.RetryAfter, out var retryAfter))
            context.HttpContext.Response.Headers.RetryAfter = Math.Ceiling(retryAfter.TotalSeconds).ToString(CultureInfo.InvariantCulture);
        await context.HttpContext.Response.WriteAsJsonAsync(new ProblemDetails
        {
            Status = StatusCodes.Status429TooManyRequests,
            Title = "Quá nhiều yêu cầu lập lịch trình",
            Detail = "Vui lòng thử lại sau."
        }, token);
    };
});
builder.Services.AddScoped<ICloudinaryService, CloudinaryService>();
builder.Services.AddScoped<IMediaCleanupService, MediaCleanupService>();
builder.Services.AddProblemDetails();
builder.Services.AddExceptionHandler<ApiExceptionHandler>();
builder.Services.AddControllers();
builder.Services.AddSwaggerGen(options =>
{
    options.SwaggerDoc("v1", new OpenApiInfo
    {
        Title = "TravelMate API",
        Version = "v1"
    });
    options.AddSecurityDefinition("Bearer", new OpenApiSecurityScheme
    {
        Type = SecuritySchemeType.Http,
        Scheme = "bearer",
        BearerFormat = "Firebase ID token",
        Description = "Dán Firebase ID token, không thêm tiền tố Bearer."
    });
    options.AddSecurityRequirement(doc => new OpenApiSecurityRequirement
    {
        [new OpenApiSecuritySchemeReference("Bearer", doc)] = []
    });
    options.IncludeXmlComments(Path.Combine(AppContext.BaseDirectory, "TravelMate.Api.xml"));
});

var app = builder.Build();
app.UseExceptionHandler();
app.UseHttpsRedirection();

if (app.Environment.IsDevelopment())
{
    app.UseSwagger();
    app.UseSwaggerUI(options => options.SwaggerEndpoint("v1/swagger.json", "TravelMate API v1"));
}

// Set this before authorization so challenge/forbid and exception responses are not cached either.
app.Use(async (context, next) =>
{
    if (context.Request.Path.StartsWithSegments("/api/admin/users", StringComparison.OrdinalIgnoreCase))
    {
        context.Response.OnStarting(() =>
        {
            context.Response.Headers.CacheControl = "no-store";
            return Task.CompletedTask;
        });
    }
    await next(context);
});

app.UseAuthentication();
app.UseAuthorization();
app.UseRateLimiter();
app.UseMiddleware<LockedUserMiddleware>();
app.MapControllers();

await app.RunAsync();

public partial class Program;
