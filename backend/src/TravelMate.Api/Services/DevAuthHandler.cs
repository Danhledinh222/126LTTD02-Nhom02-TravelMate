using System.Security.Claims;
using System.Text.Encodings.Web;
using Microsoft.AspNetCore.Authentication;
using Microsoft.Extensions.Options;

namespace TravelMate.Api.Services;

/// <summary>
/// Trình xác thực cục bộ chỉ bật ở Development khi AllowDevAuth=true và chưa đặt Firebase:ProjectId.
/// Nhận định danh test qua header X-Dev-Uid (tùy chọn X-Dev-Email, X-Dev-Name).
/// </summary>
public sealed class DevAuthHandler(
    IOptionsMonitor<AuthenticationSchemeOptions> options,
    ILoggerFactory logger,
    UrlEncoder encoder)
    : AuthenticationHandler<AuthenticationSchemeOptions>(options, logger, encoder)
{
    public const string SchemeName = "DevAuth";

    protected override Task<AuthenticateResult> HandleAuthenticateAsync()
    {
        if (!Request.Headers.TryGetValue("X-Dev-Uid", out var uidValues))
            return Task.FromResult(AuthenticateResult.NoResult());

        var uid = uidValues.FirstOrDefault()?.Trim();
        if (string.IsNullOrWhiteSpace(uid))
            return Task.FromResult(AuthenticateResult.Fail("Header X-Dev-Uid không hợp lệ."));

        var email = Request.Headers.TryGetValue("X-Dev-Email", out var e)
            ? e.FirstOrDefault()?.Trim() ?? $"{uid}@travelmate.dev"
            : $"{uid}@travelmate.dev";

        var name = Request.Headers.TryGetValue("X-Dev-Name", out var n)
            ? n.FirstOrDefault()?.Trim() ?? "TravelMate Dev"
            : "TravelMate Dev";

        var claims = new[]
        {
            new Claim("sub", uid),
            new Claim("email", email),
            new Claim("name", name)
        };

        var identity  = new ClaimsIdentity(claims, SchemeName);
        var principal = new ClaimsPrincipal(identity);
        return Task.FromResult(AuthenticateResult.Success(new AuthenticationTicket(principal, SchemeName)));
    }
}
