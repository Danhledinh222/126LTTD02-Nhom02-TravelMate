using System.Security.Claims;
using Microsoft.AspNetCore.Authentication;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.IdentityModel.Tokens;

namespace TravelMate.Api.Services;

/// <summary>Cấu hình xác thực Firebase ID token (RS256 qua JWKS công khai của Google).</summary>
public static class FirebaseAuthenticationSetup
{
    public static IServiceCollection AddFirebaseAuthentication(
        this IServiceCollection services,
        IConfiguration configuration,
        IHostEnvironment environment)
    {
        var projectId    = configuration["Firebase:ProjectId"]?.Trim();
        var allowDevAuth = configuration.GetValue("Firebase:AllowDevAuth", false);

        var hasValidProjectId = !string.IsNullOrEmpty(projectId)
                                && !string.Equals(projectId, "your-firebase-project-id", StringComparison.Ordinal)
                                && projectId.All(c => char.IsAsciiLetterOrDigit(c) || c == '-');

        // Pin provisioning to the same project as JWT validation at startup (including config reloads).
        // DevAuth may be used with a test stub, but must never authorize writes to real Firebase.
        services.AddSingleton<Interfaces.IFirebaseUserProvisioner>(_ => new FirebaseUserProvisioner(
            hasValidProjectId ? projectId : null, Google.Apis.Auth.OAuth2.GoogleCredential.GetApplicationDefaultAsync));

        if (!hasValidProjectId)
        {
            if (environment.IsDevelopment() && allowDevAuth)
            {
                services
                    .AddAuthentication(DevAuthHandler.SchemeName)
                    .AddScheme<AuthenticationSchemeOptions, DevAuthHandler>(DevAuthHandler.SchemeName, _ => { });
                services.AddAuthorization();
                return services;
            }

            throw new InvalidOperationException("Hãy đặt Firebase__ProjectId thành mã dự án Firebase.");
        }

        var issuer = $"https://securetoken.google.com/{projectId}";
        services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme)
            .AddJwtBearer(options =>
            {
                options.Authority            = issuer;
                options.RequireHttpsMetadata = true;
                options.MapInboundClaims     = false;
                options.SaveToken            = false;
                options.TokenValidationParameters = new TokenValidationParameters
                {
                    ValidIssuer              = issuer,
                    ValidAudience            = projectId,
                    ValidAlgorithms          = [SecurityAlgorithms.RsaSha256],
                    ValidateIssuer           = true,
                    ValidateAudience         = true,
                    ValidateLifetime         = true,
                    ValidateIssuerSigningKey = true,
                    RequireSignedTokens      = true,
                    ClockSkew                = TimeSpan.FromMinutes(1)
                };
                options.Events = new JwtBearerEvents
                {
                    OnTokenValidated = context =>
                    {
                        var uid = context.Principal?.FindFirstValue("sub");
                        if (string.IsNullOrWhiteSpace(uid) || uid.Length > 128 || uid != uid.Trim() ||
                            !ValidTimestamp(context.Principal, "iat") || !ValidTimestamp(context.Principal, "auth_time"))
                        {
                            context.Fail("Firebase ID token không hợp lệ.");
                        }
                        return Task.CompletedTask;
                    }
                };
            });

        services.AddAuthorization();
        return services;
    }

    private static bool ValidTimestamp(ClaimsPrincipal? principal, string claim) =>
        long.TryParse(principal?.FindFirstValue(claim), out var timestamp) &&
        timestamp > 0 && timestamp <= DateTimeOffset.UtcNow.AddMinutes(1).ToUnixTimeSeconds();
}
