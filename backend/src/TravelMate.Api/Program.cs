using System.Globalization;
using System.Threading.RateLimiting;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection.Extensions;
using Microsoft.OpenApi;
using TravelMate.Api.Authorization;
using TravelMate.Api.Data;
using TravelMate.Api.Middleware;
using TravelMate.Api.Services;
using TravelMate.Api.Services.Interfaces;

var builder = WebApplication.CreateBuilder(args);
var demo = DemoBootstrap.Configure(builder);
var connectionString = demo?.ConnectionString ?? builder.Configuration.GetConnectionString("TravelMate")
    ?? throw new InvalidOperationException("Hãy đặt ConnectionStrings__TravelMate để kết nối SQL Server.");

builder.Services.AddDbContext<TravelMateDbContext>(options =>
{
    options.UseSqlServer(connectionString);
    demo?.GuardDatabaseConnections(options);
});
builder.Services.AddFirebaseAuthentication(builder.Configuration, builder.Environment);
if (demo is not null)
{
    // Keep real Firebase token validation, but disable ADC/Firebase Admin provisioning in Demo.
    builder.Services.RemoveAll<IFirebaseUserProvisioner>();
    builder.Services.AddSingleton<IFirebaseUserProvisioner, DemoDisabledFirebaseProvisioner>();
    builder.Services.AddSingleton<IDemoInitializer>(demo);
}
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
if (demo is null)
    builder.Services.AddScoped<ICloudinaryService, CloudinaryService>();
else
    builder.Services.AddSingleton<ICloudinaryService, DemoDisabledCloudinaryService>();
builder.Services.AddScoped<IMediaCleanupService, MediaCleanupService>();
builder.Services.AddProblemDetails();
builder.Services.AddExceptionHandler<ApiExceptionHandler>();
builder.Services.AddControllers();
builder.Services.AddSwaggerGen(options =>
{
    options.SwaggerDoc("v1", new OpenApiInfo
    {
        Title = demo is not null ? "TravelMate API [LOCAL DEMO]" : "TravelMate API",
        Version = "v1",
        Description = demo is not null
            ? "Dữ liệu minh họa nằm trong database riêng trên SQL Server cục bộ. API quản trị yêu cầu Firebase ID token hợp lệ khớp với tài khoản admin đang hoạt động trong database demo. Demo không tạo sẵn admin; DevAuth, tạo/xóa tài khoản Firebase và ghi Cloudinary đều bị tắt."
            : null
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
if (demo is null)
    app.UseHttpsRedirection();

if (app.Environment.IsDevelopment())
{
    app.UseSwagger();
    app.UseSwaggerUI(options =>
    {
        options.SwaggerEndpoint("v1/swagger.json", demo is not null ? "TravelMate API v1 [LOCAL DEMO]" : "TravelMate API v1");
        if (demo is not null)
            options.DocumentTitle = "TravelMate API — LOCAL DEMO";
    });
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
// Public build/environment descriptor for Settings; independent of accounts, SQL rows and venue visibility.
app.MapGet("/api/environment", (HttpContext context) =>
{
    context.Response.Headers.CacheControl = "no-store";
    return new { demoEnvironment = demo is not null };
}).AllowAnonymous();

if (demo is not null)
    await app.Services.GetRequiredService<IDemoInitializer>().InitializeAsync(app, app.Lifetime.ApplicationStopping);

await app.RunAsync();

public partial class Program;
