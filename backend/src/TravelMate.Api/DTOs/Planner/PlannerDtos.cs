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

public sealed record PlannerResponse(IReadOnlyList<PlannerStopResponse> Stops);
public sealed record PlannerStopResponse(int Day, string Time, PlaceResponse Place);
