using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;

namespace TravelMate.Api.Middleware;

/// <summary>Chặn các yêu cầu từ tài khoản đã bị quản trị viên khóa.</summary>
public sealed class LockedUserMiddleware(RequestDelegate next)
{
    public async Task InvokeAsync(HttpContext context, TravelMateDbContext db)
    {
        if (context.User.Identity?.IsAuthenticated == true)
        {
            var uid = context.User.TryGetUid();
            if (!string.IsNullOrWhiteSpace(uid) && uid.Length <= 128)
            {
                var candidates = await db.WithExactUid(uid)
                    .AsNoTracking()
                    .Select(u => new { u.Uid, u.IsLocked, u.DeletedAt })
                    .ToListAsync(context.RequestAborted);

                var user = candidates.SingleOrDefault(u => string.Equals(u.Uid, uid, StringComparison.Ordinal));
                if (user is not null && (user.IsLocked || user.DeletedAt is not null))
                {
                    context.Response.StatusCode = StatusCodes.Status403Forbidden;
                    context.Response.Headers.CacheControl = "no-store";
                    await context.Response.WriteAsJsonAsync(new ProblemDetails
                    {
                        Status = StatusCodes.Status403Forbidden,
                        Title  = user.DeletedAt is not null ? "Tài khoản đã bị xóa" : "Tài khoản bị khóa",
                        Detail = user.DeletedAt is not null
                            ? "Tài khoản này đã bị quản trị viên xóa."
                            : "Tài khoản này đã bị quản trị viên khóa."
                    }, context.RequestAborted);
                    return;
                }
            }
        }

        await next(context);
    }
}
