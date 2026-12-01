using System.Globalization;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Planner;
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

        // There is no separate Regions table; the public catalog is the authority for region IDs.
        var regionId = request.RegionId.Trim();
        var region = db.ActivePlaces.AsNoTracking().Where(p => p.RegionId == regionId);
        var categories = request.Interests.Length == 0 ? CategoryCodes : request.Interests;
        var today = DateOnly.FromDateTime(DateTime.UtcNow);
        var places = await region
            .Where(p => p.VerifiedOn > DateOnly.MinValue && p.VerifiedOn <= today &&
                p.SourceUrl.StartsWith("https://") && categories.Contains(p.Category))
            .OrderBy(p => p.Id)
            .Take(MaxCandidates)
            .ToListAsync(cancellationToken);
        if (places.Count == 0)
        {
            if (!await region.AnyAsync(cancellationToken))
                throw InvalidInput("Khu vực không tồn tại trong danh mục địa điểm.");
            throw new AppServiceException(StatusCodes.Status422UnprocessableEntity, "Không có địa điểm phù hợp",
                "Không tìm thấy địa điểm đã xác minh phù hợp trong khu vực này.");
        }

        var preferences = new PlannerPreferences(request.Days, request.People, request.Budget, request.Pace, request.Interests);
        var candidates = places.Select(p => new PlannerCandidate(p.Id, p.Name, p.Category)).ToArray();
        var proposedStops = await geminiClient.GenerateAsync(preferences, candidates, cancellationToken);

        if (proposedStops.Count == 0 || proposedStops.Count > Math.Min(candidates.Length, preferences.Days * PlannerPreferences.MaxStopsPerDay))
            throw GeminiClient.BadGateway();

        // A catalog editor can hide or change a candidate while the external call is in flight.
        // Re-read only the proposed IDs from the original candidates; never return a stale snapshot.
        var selectedIds = proposedStops.Select(s => s.PlaceId).Distinct(StringComparer.Ordinal).ToArray();
        var sentIds = candidates.Select(c => c.Id).ToHashSet(StringComparer.Ordinal);
        if (selectedIds.Any(id => !sentIds.Contains(id))) throw GeminiClient.BadGateway();
        var current = await region.Where(p => selectedIds.Contains(p.Id) && categories.Contains(p.Category) &&
                p.VerifiedOn > DateOnly.MinValue && p.VerifiedOn <= today && p.SourceUrl.StartsWith("https://"))
            .ToListAsync(cancellationToken);
        var catalog = current.ToDictionary(p => p.Id, StringComparer.Ordinal);
        if (catalog.Count != selectedIds.Length)
            throw new AppServiceException(StatusCodes.Status422UnprocessableEntity, "Danh mục đã thay đổi",
                "Địa điểm được chọn không còn phù hợp. Hãy tạo lại lịch trình.");

        var resolved = new List<PlannerStopResponse>(proposedStops.Count);
        var seenPlaces = new HashSet<string>(StringComparer.Ordinal);
        var previousDay = -1;
        var previousTime = TimeOnly.MinValue;
        var stopsToday = 0;
        foreach (var stop in proposedStops)
        {
            if (stop.Day < 0 || stop.Day >= preferences.Days || stop.Day < previousDay ||
                stop.Time.Length != 5 || !TimeOnly.TryParseExact(stop.Time, "HH:mm", CultureInfo.InvariantCulture,
                    DateTimeStyles.None, out var time) ||
                (stop.Day == previousDay && time <= previousTime) ||
                !catalog.TryGetValue(stop.PlaceId, out var place) || !seenPlaces.Add(stop.PlaceId))
                throw GeminiClient.BadGateway();

            stopsToday = stop.Day == previousDay ? stopsToday + 1 : 1;
            if (stopsToday > PlannerPreferences.MaxStopsPerDay)
                throw GeminiClient.BadGateway();

            resolved.Add(new PlannerStopResponse(stop.Day, stop.Time, PlaceService.ToResponse(place, distanceKm: null)));
            previousDay = stop.Day;
            previousTime = time;
        }

        return new PlannerResponse(resolved);
    }

    private static AppServiceException InvalidInput(string message) =>
        new(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", message);
}
