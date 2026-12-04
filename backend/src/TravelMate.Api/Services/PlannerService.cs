using System.Globalization;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Planner;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

/// <summary>Lập lịch trình nháp từ danh mục địa điểm đã xác minh.</summary>
public sealed class PlannerService(TravelMateDbContext db, IGeminiClient geminiClient)
{
    internal const string RatePolicy = "planner-generate";
    internal const int MaxCandidates = 24;
    private static readonly string[] CategoryCodes = ["beach", "nature", "food", "culture"];

    public async Task<PlannerResponse> GenerateAsync(GeneratePlanRequest request, CancellationToken cancellationToken)
    {
        if (string.IsNullOrWhiteSpace(request.RegionId) || request.RegionId.Length > 100)
            throw InvalidInput("Cần cung cấp mã khu vực hợp lệ.");
        if (request.Days is < 1 or > 30)
            throw InvalidInput("Số ngày phải từ 1 đến 30.");
        if (request.People is < 1 or > TripRequestValidator.MaxPeople)
            throw InvalidInput("Số người phải từ 1 đến 20.");
        if (request.Budget is <= 0 or > TripRequestValidator.MaxMoneyAmount)
            throw InvalidInput("Ngân sách phải lớn hơn 0 và không vượt quá 999999999999.");
        if (request.Pace is not ("relaxed" or "balanced" or "active"))
            throw InvalidInput("Nhịp độ phải là relaxed, balanced hoặc active.");
        if (request.Interests is null || request.Interests.Length > CategoryCodes.Length ||
            request.Interests.Any(interest => !CategoryCodes.Contains(interest, StringComparer.Ordinal)) ||
            request.Interests.Distinct(StringComparer.Ordinal).Count() != request.Interests.Length)
            throw InvalidInput("Sở thích phải là danh sách không trùng lặp gồm các mã beach, nature, food hoặc culture.");

        var regionId = request.RegionId.Trim();
        var region = db.ActivePlaces.AsNoTracking().Include(p => p.CategoryEntry).Where(p => p.RegionId == regionId);
        var today = DateOnly.FromDateTime(DateTime.UtcNow);
        var eligible = region.Where(p => p.VerifiedOn > DateOnly.MinValue && p.VerifiedOn <= today &&
            p.SourceUrl.StartsWith("https://") && CategoryCodes.Contains(p.Category) &&
            p.Latitude >= -90 && p.Latitude <= 90 && p.Longitude >= -180 && p.Longitude <= 180 &&
            (p.Latitude != 0 || p.Longitude != 0));
        // Interests rank rather than exclude. Reserve room for one real stop per day even on long trips.
        var ranked = eligible.OrderByDescending(p => request.Interests.Contains(p.Category)).ThenBy(p => p.Id);
        async Task<List<Place>> ReadPoolAsync()
        {
            var limit = Math.Max(MaxCandidates, request.Days);
            var result = new List<Place>(limit);
            await foreach (var place in ranked.AsAsyncEnumerable().WithCancellation(cancellationToken))
            {
                if (!TripRequestValidator.IsValidPublicHttpsUrl(place.SourceUrl) ||
                    (place.ImageUrl != null && !TripRequestValidator.IsValidPublicHttpsUrl(place.ImageUrl))) continue;
                result.Add(place);
                if (result.Count == limit) break;
            }
            return result;
        }
        var places = await ReadPoolAsync();
        if (places.Count == 0)
        {
            if (!await region.AnyAsync(cancellationToken))
                throw InvalidInput("Khu vực không tồn tại trong danh mục địa điểm.");
            throw EmptyCatalog();
        }

        var preferences = new PlannerPreferences(request.Days, request.People, request.Budget, request.Pace, request.Interests);
        if (Math.Min(request.Days, places.Count) <= MaxCandidates)
        {
            var candidates = places.Take(MaxCandidates).Select(p => new PlannerCandidate(p.Id, p.Name, p.Category)).ToArray();
            IReadOnlyList<GeminiStop>? proposal = null;
            try
            {
                proposal = await geminiClient.GenerateAsync(preferences, candidates, cancellationToken);
            }
            catch (AppServiceException ex) when (ex.StatusCode is 502 or 503 or 504)
            {
                // Only provider failures fall back, never client cancellation, SQL errors or endpoint throttling.
            }
            cancellationToken.ThrowIfCancellationRequested();
            // Never serve stale snapshots after an external call, even when it failed.
            places = await ReadPoolAsync();
            if (places.Count == 0) throw EmptyCatalog();
            if (proposal != null && ResolveProposal(proposal, candidates, places, preferences) is { } stops)
                return Response("gemini", stops, request.Days);
        }

        return Response("catalog", BuildCatalogDraft(places, preferences), request.Days);
    }

    private static IReadOnlyList<PlannerStopResponse>? ResolveProposal(IReadOnlyList<GeminiStop> proposal,
        PlannerCandidate[] sent, List<Place> places, PlannerPreferences preferences)
    {
        var days = preferences.Days;
        if (proposal.Count < Math.Min(places.Count, days) || proposal.Count > Math.Min(sent.Length, days * PlannerPreferences.MaxStopsPerDay))
            return null;
        var sentIds = sent.Select(c => c.Id).ToHashSet(StringComparer.Ordinal);
        var current = places.ToDictionary(p => p.Id, StringComparer.Ordinal);
        var counts = new int[days];
        var previousSlot = -1;
        var resolved = new List<PlannerStopResponse>(proposal.Count);
        foreach (var stop in proposal)
        {
            if (stop.Day < 0 || stop.Day >= days || ++counts[stop.Day] > PlannerPreferences.MaxStopsPerDay ||
                !TimeOnly.TryParseExact(stop.Time, "HH:mm", CultureInfo.InvariantCulture, DateTimeStyles.None, out var time) ||
                !sentIds.Remove(stop.PlaceId) || !current.TryGetValue(stop.PlaceId, out var place)) return null;
            var slot = stop.Day * 1440 + time.Hour * 60 + time.Minute;
            if (slot <= previousSlot) return null;
            previousSlot = slot;
            resolved.Add(new PlannerStopResponse(stop.Day, stop.Time, PlaceService.ToResponse(place, null)));
        }
        return counts.Count(n => n > 0) == Math.Min(days, places.Count) ? resolved : null;
    }

    private static List<PlannerStopResponse> BuildCatalogDraft(List<Place> places, PlannerPreferences preferences)
    {
        var target = preferences.Pace switch { "relaxed" => 1, "balanced" => 2, _ => 3 };
        var total = Math.Min(places.Count, preferences.Days * target);
        var scheduledDays = Math.Min(total, preferences.Days);
        // Within each preference tier, alternate categories instead of filling the draft with just one.
        var selected = places.GroupBy(p => p.Category)
            .SelectMany(group => group.Select((place, rank) => new { place, rank }))
            .OrderByDescending(item => preferences.Interests.Contains(item.place.Category))
            .ThenBy(item => item.rank).ThenBy(item => item.place.Id, StringComparer.Ordinal)
            .Take(total).Select(item => item.place).ToList();
        var stops = new List<PlannerStopResponse>(total);
        for (var i = 0; i < scheduledDays; i++)
        {
            // Spread scarce inventory from first to last day; missing days remain editable and explicitly open.
            var day = scheduledDays == 1 ? 0 : i * (preferences.Days - 1) / (scheduledDays - 1);
            var count = total / scheduledDays + (i < total % scheduledDays ? 1 : 0);
            string[] times = count switch { 1 => ["09:00"], 2 => ["09:00", "14:00"], _ => ["09:00", "13:00", "16:00"] };
            Place? previous = null;
            foreach (var time in times)
            {
                // Keep stops on the same day near each other. This is not a driving-time or opening-hours estimate.
                var next = previous == null ? selected[0] : selected.MinBy(p => DistanceKey(previous, p))!;
                selected.Remove(next);
                stops.Add(new PlannerStopResponse(day, time, PlaceService.ToResponse(next, null)));
                previous = next;
            }
        }
        return stops;
    }

    private static double DistanceKey(Place from, Place to)
    {
        var dy = from.Latitude - to.Latitude;
        var dx = (from.Longitude - to.Longitude) * Math.Cos(from.Latitude * Math.PI / 180);
        return dx * dx + dy * dy;
    }

    private static PlannerResponse Response(string source, IReadOnlyList<PlannerStopResponse> stops, int days) =>
        new(source, stops, Enumerable.Range(0, days).Except(stops.Select(s => s.Day)).ToArray());

    private static AppServiceException EmptyCatalog() => new(StatusCodes.Status422UnprocessableEntity,
        "Chưa có địa điểm đã xác minh", "Không còn địa điểm đã xác minh đang hiển thị trong khu vực này.");

    private static AppServiceException InvalidInput(string message) =>
        new(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", message);
}
