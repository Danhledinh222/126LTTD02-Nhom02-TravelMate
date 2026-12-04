using System.Text.Json.Serialization;
using TravelMate.Api.DTOs.Places;

namespace TravelMate.Api.DTOs.Planner;

[JsonUnmappedMemberHandling(JsonUnmappedMemberHandling.Disallow)]
[JsonNumberHandling(JsonNumberHandling.Strict)]
public sealed class GeneratePlanRequest
{
    public required string RegionId { get; init; }
    public required int Days { get; init; }
    public required int People { get; init; }
    public required long Budget { get; init; }
    public required string Pace { get; init; }
    public required string[] Interests { get; init; }
}

/// <param name="Source">gemini for a validated model proposal; catalog for TravelMate's rule-based draft.</param>
/// <param name="Stops">Chronological, distinct published places. Days not represented are unscheduled.</param>
/// <param name="OpenDays">Zero-based days without a stop. No placeholder places are created.</param>
public sealed record PlannerResponse(string Source, IReadOnlyList<PlannerStopResponse> Stops, IReadOnlyList<int> OpenDays);
public sealed record PlannerStopResponse(int Day, string Time, PlaceResponse Place);
