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
        var candidates = await db.WithExactUid(uid)
            .AsNoTracking()
            .Select(u => new { u.Uid, u.Role, u.IsLocked, u.DeletedAt })
            .ToListAsync(cancellationToken);

        var user = candidates.SingleOrDefault(u => string.Equals(u.Uid, uid, StringComparison.Ordinal));

        // Compare the stored values, not token roles or SQL's case/padding rules for strings.
        if (user is { IsLocked: false, DeletedAt: null } &&
            string.Equals(user.Role, "admin", StringComparison.Ordinal))
        {
            context.Succeed(requirement);
        }
    }
}
