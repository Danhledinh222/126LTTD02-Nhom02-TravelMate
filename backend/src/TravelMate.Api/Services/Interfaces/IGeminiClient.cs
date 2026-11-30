namespace TravelMate.Api.Services.Interfaces;

// This is the entire application-data boundary for the provider. Never pass a request DTO,
// Place entity, HttpContext, or user/device data through it.
public sealed record PlannerPreferences(int Days, int People, long Budget, string Pace, string[] Interests)
{
    internal const int MaxStopsPerDay = 4;
}
public sealed record PlannerCandidate(string Id, string Name, string Category);
public sealed record GeminiStop(int Day, string Time, string PlaceId);

public interface IGeminiClient
{
    Task<IReadOnlyList<GeminiStop>> GenerateAsync(PlannerPreferences preferences,
        IReadOnlyList<PlannerCandidate> candidates, CancellationToken cancellationToken);
}
