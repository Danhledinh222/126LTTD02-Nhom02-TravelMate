using System.Text.Json;
using TravelMate.Api.DTOs.Trips;
using TravelMate.Api.Entities;

namespace TravelMate.Api.Helpers;

/// <summary>Ánh xạ giữa Entity SQL Server và DTO trả về API.</summary>
public static class TripMapper
{
    private static readonly JsonSerializerOptions JsonOpts = new() { PropertyNameCaseInsensitive = true };

    public static TripResponse ToResponse(Trip trip) => new(
        Id: trip.Id,
        OwnerUid: trip.OwnerUid,
        Name: trip.Name,
        DestinationId: trip.DestinationId,
        DestinationName: trip.DestinationName,
        StartDate: trip.StartDate,
        EndDate: trip.EndDate,
        EndedOn: trip.EndedOn,
        CoverImageUrl: trip.CoverImageUrl,
        Budget: trip.Budget,
        People: trip.People,
        TravelType: trip.TravelType,
        Interests: ParseInterests(trip.InterestsJson),
        Pace: trip.Pace,
        UpdatedAt: trip.UpdatedAt,
        Stops: trip.Stops.OrderBy(s => s.Day).ThenBy(s => s.Position).Select(ToStopResponse).ToList(),
        Expenses: trip.Expenses.OrderBy(e => e.Position).Select(ToExpenseResponse).ToList()
    );

    public static TripSummaryResponse ToSummary(Trip trip) => new(
        Id: trip.Id,
        Name: trip.Name,
        DestinationId: trip.DestinationId,
        DestinationName: trip.DestinationName,
        StartDate: trip.StartDate,
        EndDate: trip.EndDate,
        EndedOn: trip.EndedOn,
        CoverImageUrl: trip.CoverImageUrl,
        Budget: trip.Budget,
        People: trip.People,
        UpdatedAt: trip.UpdatedAt
    );

    public static StopResponse ToStopResponse(TripStop s) => new(
        s.Id, s.Position, s.Title, s.Category, s.ImageName, s.ImageUrl, s.Cost, s.Day, s.Time, s.Description, s.PlaceId,
        s.Latitude, s.Longitude);

    public static ExpenseResponse ToExpenseResponse(TripExpense e) => new(
        e.Id, e.Position, e.Title, e.Amount, e.Date, e.StopId, e.Note);

    public static List<string> ParseInterests(string json)
    {
        try { return JsonSerializer.Deserialize<List<string>>(json, JsonOpts) ?? []; }
        catch { return []; }
    }

    public static string SerializeInterests(List<string>? interests) =>
        JsonSerializer.Serialize(interests ?? []);
}
