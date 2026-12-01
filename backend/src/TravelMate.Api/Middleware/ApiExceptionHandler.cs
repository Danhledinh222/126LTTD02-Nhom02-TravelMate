using Microsoft.AspNetCore.Diagnostics;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Common;

namespace TravelMate.Api.Middleware;

/// <summary>Chuyển đổi ngoại lệ nghiệp vụ và lỗi hệ thống sang ProblemDetails thống nhất.</summary>
public sealed class ApiExceptionHandler(ILogger<ApiExceptionHandler> logger) : IExceptionHandler
{
    public async ValueTask<bool> TryHandleAsync(
        HttpContext httpContext,
        Exception exception,
        CancellationToken cancellationToken)
    {
        if (exception is AppServiceException appEx)
        {
            httpContext.Response.StatusCode = appEx.StatusCode;
            var problem = new ProblemDetails
            {
                Status = appEx.StatusCode,
                Title  = appEx.Title,
                Detail = appEx.Message
            };
            if (appEx.Extensions is not null)
            {
                foreach (var (key, value) in appEx.Extensions)
                    problem.Extensions[key] = value;
            }
            await httpContext.Response.WriteAsJsonAsync(problem, cancellationToken);
            return true;
        }

        if (exception is UnauthorizedAccessException)
        {
            httpContext.Response.StatusCode = StatusCodes.Status401Unauthorized;
            await httpContext.Response.WriteAsJsonAsync(new ProblemDetails
            {
                Status = StatusCodes.Status401Unauthorized,
                Title  = "Chưa xác thực",
                Detail = exception.Message
            }, cancellationToken);
            return true;
        }

        logger.LogError(exception, "Lỗi không mong muốn khi xử lý {Method} {Path}", httpContext.Request.Method, httpContext.Request.Path);

        httpContext.Response.StatusCode = StatusCodes.Status500InternalServerError;
        await httpContext.Response.WriteAsJsonAsync(new ProblemDetails
        {
            Status = StatusCodes.Status500InternalServerError,
            Title  = "Lỗi hệ thống",
            Detail = "Đã xảy ra lỗi khi xử lý yêu cầu."
        }, cancellationToken);
        return true;
    }
}
