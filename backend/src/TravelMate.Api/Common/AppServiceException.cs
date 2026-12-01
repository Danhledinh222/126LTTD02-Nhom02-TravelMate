namespace TravelMate.Api.Common;

/// <summary>Ngoại lệ nghiệp vụ có mã HTTP rõ ràng để middleware trả về ProblemDetails.</summary>
public sealed class AppServiceException(
    int statusCode,
    string title,
    string message,
    IReadOnlyDictionary<string, object?>? extensions = null) : Exception(message)
{
    public int StatusCode { get; } = statusCode;
    public string Title { get; } = title;
    public IReadOnlyDictionary<string, object?>? Extensions { get; } = extensions;
}
