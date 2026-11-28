using System.Security.Claims;

namespace TravelMate.Api.Common;

/// <summary>Đọc thông tin người dùng đã xác thực từ JWT claims (Firebase hoặc TravelMate JWT).</summary>
public static class ClaimsPrincipalExtensions
{
    public static string? TryGetUid(this ClaimsPrincipal principal) =>
        principal.FindFirstValue("sub")
        ?? principal.FindFirstValue(ClaimTypes.NameIdentifier)
        ?? principal.FindFirstValue("user_id");

    public static string GetRequiredUid(this ClaimsPrincipal principal) =>
        principal.TryGetUid()
        ?? throw new UnauthorizedAccessException("Token không chứa định danh người dùng (uid).");

    public static string GetEmail(this ClaimsPrincipal principal) =>
        principal.FindFirstValue("email")
        ?? principal.FindFirstValue(ClaimTypes.Email)
        ?? string.Empty;

    public static string GetDisplayName(this ClaimsPrincipal principal) =>
        principal.FindFirstValue("name")
        ?? principal.FindFirstValue(ClaimTypes.Name)
        ?? string.Empty;
}
