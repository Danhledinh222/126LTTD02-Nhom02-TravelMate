using Microsoft.AspNetCore.Authorization;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Data;

namespace TravelMate.Api.Authorization;

public sealed class AdminRequirement : IAuthorizationRequirement
{
    public const string PolicyName = "AdminOnly";
}

internal sealed class AdminAuthorizationHandler(TravelMateDbContext db)
    : AuthorizationHandler<AdminRequirement>
{
    protected override async Task HandleRequirementAsync(
        AuthorizationHandlerContext context,
        AdminRequirement requirement)
    {
        // Firebase and the development auth scheme both provide the verified UID as the subject.
        var identity = context.User.Identities.FirstOrDefault(i => i.IsAuthenticated);
        var uid = identity?.FindFirst("sub")?.Value;
        if (string.IsNullOrWhiteSpace(uid) || uid.Length > 128 || uid != uid.Trim())
            return;

        var cancellationToken = (context.Resource as HttpContext)?.RequestAborted ?? CancellationToken.None;
        var user = await db.Users.AsNoTracking()
            .Where(u => u.Uid == uid)
            .Select(u => new { u.Uid, u.Role, u.IsLocked })
            .SingleOrDefaultAsync(cancellationToken);

        // Compare the stored values, not token roles or SQL's case/padding rules for strings.
        if (user is { IsLocked: false } &&
            string.Equals(user.Uid, uid, StringComparison.Ordinal) &&
            string.Equals(user.Role, "admin", StringComparison.Ordinal))
        {
            context.Succeed(requirement);
        }
    }
}
