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
            if (!string.IsNullOrWhiteSpace(uid))
            {
                var isLocked = await db.Users
                    .AsNoTracking()
                    .Where(u => u.Uid == uid)
                    .Select(u => u.IsLocked)
                    .FirstOrDefaultAsync(context.RequestAborted);

                if (isLocked)
                {
                    context.Response.StatusCode = StatusCodes.Status403Forbidden;
                    await context.Response.WriteAsJsonAsync(new ProblemDetails
                    {
                        Status = StatusCodes.Status403Forbidden,
                        Title  = "Tài khoản bị khóa",
                        Detail = "Tài khoản này đã bị quản trị viên khóa."
                    }, context.RequestAborted);
                    return;
                }
            }
        }

        await next(context);
    }
}
