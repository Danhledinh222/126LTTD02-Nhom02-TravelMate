using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Trips;
using TravelMate.Api.Entities;
using TravelMate.Api.Helpers;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

/// <summary>Nghiệp vụ CRUD chuyến đi theo từng người dùng.</summary>
public sealed class TripService(
    TravelMateDbContext db,
    IMediaCleanupService mediaCleanupService) : ITripService
{
    private const int MaxFirebaseUidLength = 128;

    public async Task<List<TripSummaryResponse>> GetAllAsync(string ownerUid, CancellationToken cancellationToken = default)
    {
        ownerUid = ValidateOwnerUid(ownerUid);

        var trips = await db.OwnedTrips(ownerUid)
            .AsNoTracking()
            .OrderByDescending(t => t.UpdatedAt)
            .ToListAsync(cancellationToken);

        return trips.Select(TripMapper.ToSummary).ToList();
    }

    public async Task<TripResponse> GetByIdAsync(string ownerUid, Guid tripId, CancellationToken cancellationToken = default)
    {
        ownerUid = ValidateOwnerUid(ownerUid);

        var trip = await db.OwnedTrips(ownerUid)
            .AsNoTracking()
            .Include(t => t.Stops)
            .Include(t => t.Expenses)
            .FirstOrDefaultAsync(t => t.Id == tripId, cancellationToken)
            ?? throw new AppServiceException(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy chuyến đi.");

        return TripMapper.ToResponse(trip);
    }

    public async Task<TripResponse> CreateAsync(string ownerUid, UpsertTripRequest request, CancellationToken cancellationToken = default)
    {
        ownerUid = ValidateOwnerUid(ownerUid);
        ValidateRequest(request);

        var candidates = await db.WithExactUid(ownerUid)
            .AsNoTracking()
            .Select(u => new { u.Uid, u.IsLocked, u.DeletedAt })
            .ToListAsync(cancellationToken);
        var owner = candidates.SingleOrDefault(u => string.Equals(u.Uid, ownerUid, StringComparison.Ordinal));
        if (owner is null)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Chưa đồng bộ tài khoản", "Hãy gọi POST /api/auth/login trước.");
        if (owner.DeletedAt is not null)
            throw new AppServiceException(StatusCodes.Status403Forbidden, "Tài khoản đã bị xóa", "Tài khoản này đã bị quản trị viên xóa.");
        if (owner.IsLocked)
            throw new AppServiceException(StatusCodes.Status403Forbidden, "Tài khoản bị khóa", "Tài khoản này đã bị quản trị viên khóa.");

        var tripId = Guid.NewGuid();
        var (stops, stopIdMap) = CreateStopsForNewTrip(tripId, request.Stops);
        var expenses           = CreateExpensesForNewTrip(tripId, request.Expenses, stopIdMap);

        var trip = new Trip
        {
            Id              = tripId,
            OwnerUid        = ownerUid,
            Name            = request.Name.Trim(),
            DestinationId   = request.DestinationId.Trim(),
            DestinationName = request.DestinationName.Trim(),
            StartDate       = request.StartDate.Trim(),
            EndDate         = request.EndDate.Trim(),
            EndedOn         = NormalizeOptional(request.EndedOn),
            CoverImageUrl   = NormalizeOptional(request.CoverImageUrl),
            Budget          = request.Budget,
            People          = request.People,
            TravelType      = request.TravelType.Trim(),
            InterestsJson   = TripMapper.SerializeInterests(request.Interests),
            Pace            = request.Pace.Trim(),
            Stops           = stops,
            Expenses        = expenses
        };

        db.Trips.Add(trip);
        await mediaCleanupService.ExecuteWithAssetLocksAsync(
            CollectTripImageUrls(trip),
            () => db.SaveChangesAsync(cancellationToken),
            cancellationToken);

        return TripMapper.ToResponse(trip);
    }

    public async Task<TripResponse> UpdateAsync(string ownerUid, Guid tripId, UpsertTripRequest request, CancellationToken cancellationToken = default)
    {
        ownerUid = ValidateOwnerUid(ownerUid);
        ValidateRequest(request);

        var trip = await db.OwnedTrips(ownerUid)
            .Include(t => t.Stops)
            .Include(t => t.Expenses)
            .FirstOrDefaultAsync(t => t.Id == tripId, cancellationToken)
            ?? throw new AppServiceException(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy chuyến đi.");

        var previousUrls = CollectTripImageUrls(trip);

        trip.Name            = request.Name.Trim();
        trip.DestinationId   = request.DestinationId.Trim();
        trip.DestinationName = request.DestinationName.Trim();
        trip.StartDate       = request.StartDate.Trim();
        trip.EndDate         = request.EndDate.Trim();
        trip.EndedOn         = NormalizeOptional(request.EndedOn);
        trip.CoverImageUrl   = NormalizeOptional(request.CoverImageUrl);
        trip.Budget          = request.Budget;
        trip.People          = request.People;
        trip.TravelType      = request.TravelType.Trim();
        trip.InterestsJson   = TripMapper.SerializeInterests(request.Interests);
        trip.Pace            = request.Pace.Trim();
        trip.UpdatedAt       = NextUpdatedAt(trip.UpdatedAt);

        var stopIdMap = ReconcileStops(trip, request.Stops);
        ReconcileExpenses(trip, request.Expenses, stopIdMap);

        var currentUrls = CollectTripImageUrls(trip);
        try
        {
            await mediaCleanupService.ExecuteWithAssetLocksAsync(
                currentUrls,
                () => db.SaveChangesAsync(cancellationToken),
                cancellationToken);
        }
        catch (DbUpdateConcurrencyException)
        {
            var exists = await db.OwnedTrips(ownerUid).AsNoTracking().AnyAsync(t => t.Id == tripId, CancellationToken.None);
            if (!exists)
                throw new AppServiceException(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy chuyến đi.");
            throw new AppServiceException(StatusCodes.Status409Conflict, "Xung đột cập nhật", "Chuyến đi vừa được cập nhật đồng thời, vui lòng thử lại.");
        }

        var currentUrlSet = currentUrls.ToHashSet(StringComparer.Ordinal);
        var removedUrls = previousUrls
            .Where(url => !currentUrlSet.Contains(url))
            .ToList();
        if (removedUrls.Count > 0)
            await mediaCleanupService.CleanupUnreferencedAssetsAsync(ownerUid, removedUrls);

        return TripMapper.ToResponse(trip);
    }

    public async Task DeleteAsync(string ownerUid, Guid tripId, CancellationToken cancellationToken = default)
    {
        ownerUid = ValidateOwnerUid(ownerUid);

        var trip = await db.OwnedTrips(ownerUid)
            .Include(t => t.Stops)
            .FirstOrDefaultAsync(t => t.Id == tripId, cancellationToken)
            ?? throw new AppServiceException(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy chuyến đi.");

        var imageUrls = CollectTripImageUrls(trip);

        db.Trips.Remove(trip);
        try
        {
            await db.SaveChangesAsync(cancellationToken);
        }
        catch (DbUpdateConcurrencyException)
        {
            throw new AppServiceException(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy chuyến đi.");
        }

        if (imageUrls.Count > 0)
            await mediaCleanupService.CleanupUnreferencedAssetsAsync(ownerUid, imageUrls);
    }

    private static List<string> CollectTripImageUrls(Trip trip)
    {
        var urls = new List<string>();
        if (!string.IsNullOrWhiteSpace(trip.CoverImageUrl))
            urls.Add(trip.CoverImageUrl.Trim());

        foreach (var stop in trip.Stops)
        {
            if (!string.IsNullOrWhiteSpace(stop.ImageUrl))
                urls.Add(stop.ImageUrl.Trim());
        }

        return urls;
    }

    private static string ValidateOwnerUid(string ownerUid)
    {
        if (string.IsNullOrWhiteSpace(ownerUid)
            || ownerUid.Length > MaxFirebaseUidLength
            || char.IsWhiteSpace(ownerUid[0])
            || char.IsWhiteSpace(ownerUid[^1]))
        {
            throw new AppServiceException(
                StatusCodes.Status401Unauthorized,
                "Định danh người dùng không hợp lệ",
                "Token không chứa Firebase UID hợp lệ.");
        }

        return ownerUid;
    }

    private static void ValidateRequest(UpsertTripRequest request)
    {
        var validationError = TripRequestValidator.Validate(request);
        if (validationError is not null)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", validationError);
    }

    private static string? NormalizeOptional(string? value) =>
        string.IsNullOrWhiteSpace(value) ? null : value.Trim();

    private static DateTime NextUpdatedAt(DateTime previous)
    {
        var now = DateTime.UtcNow;
        return now > previous ? now : previous.AddTicks(1);
    }

    private static string NormalizeTime(string? value) =>
        string.IsNullOrWhiteSpace(value) ? "09:00" : value.Trim();

    private static (List<TripStop> Stops, Dictionary<Guid, Guid> StopIdMap) CreateStopsForNewTrip(
        Guid tripId,
        List<UpsertStopRequest>? stops)
    {
        var result    = new List<TripStop>();
        var stopIdMap = new Dictionary<Guid, Guid>();
        if (stops is null) return (result, stopIdMap);

        foreach (var s in stops)
        {
            var newId = Guid.NewGuid();
            if (s.Id is { } clientId && clientId != Guid.Empty)
                stopIdMap[clientId] = newId;

            result.Add(new TripStop
            {
                Id          = newId,
                TripId      = tripId,
                Position    = s.Position,
                Title       = s.Title.Trim(),
                Category    = s.Category.Trim(),
                ImageName   = NormalizeOptional(s.ImageName),
                ImageUrl    = NormalizeOptional(s.ImageUrl),
                Cost        = s.Cost,
                Day         = s.Day,
                Time        = NormalizeTime(s.Time),
                Description = s.Description?.Trim() ?? string.Empty,
                PlaceId     = NormalizeOptional(s.PlaceId),
                Latitude    = s.Latitude,
                Longitude   = s.Longitude
            });
        }

        return (result, stopIdMap);
    }

    private static List<TripExpense> CreateExpensesForNewTrip(
        Guid tripId,
        List<UpsertExpenseRequest>? expenses,
        Dictionary<Guid, Guid> stopIdMap)
    {
        var result = new List<TripExpense>();
        if (expenses is null) return result;

        foreach (var e in expenses)
        {
            result.Add(new TripExpense
            {
                Id       = Guid.NewGuid(),
                TripId   = tripId,
                Position = e.Position,
                Title    = e.Title.Trim(),
                Amount   = e.Amount,
                Date     = e.Date.Trim(),
                StopId   = ResolveMappedStopId(e.StopId, stopIdMap),
                Note     = e.Note?.Trim() ?? string.Empty
            });
        }

        return result;
    }

    private Dictionary<Guid, Guid> ReconcileStops(Trip trip, List<UpsertStopRequest>? stops)
    {
        var existingStopsById = trip.Stops.ToDictionary(s => s.Id);
        var keptStopIds       = new HashSet<Guid>();
        var stopIdMap         = new Dictionary<Guid, Guid>();

        if (stops is not null)
        {
            foreach (var s in stops)
            {
                if (s.Id is { } incomingId
                    && incomingId != Guid.Empty
                    && existingStopsById.TryGetValue(incomingId, out var existingStop)
                    && keptStopIds.Add(incomingId))
                {
                    stopIdMap[incomingId] = incomingId;

                    existingStop.Position    = s.Position;
                    existingStop.Title       = s.Title.Trim();
                    existingStop.Category    = s.Category.Trim();
                    existingStop.ImageName   = NormalizeOptional(s.ImageName);
                    existingStop.ImageUrl    = NormalizeOptional(s.ImageUrl);
                    existingStop.Cost        = s.Cost;
                    existingStop.Day         = s.Day;
                    existingStop.Time        = NormalizeTime(s.Time);
                    existingStop.Description = s.Description?.Trim() ?? string.Empty;
                    existingStop.PlaceId     = NormalizeOptional(s.PlaceId);
                    // Older clients omit both keys (even for an expense-only PUT). Nulls explicitly clear the pair.
                    if (s.LatitudeSpecified)
                    {
                        existingStop.Latitude = s.Latitude;
                        existingStop.Longitude = s.Longitude;
                    }
                }
                else
                {
                    var newId = Guid.NewGuid();
                    if (s.Id is { } clientId && clientId != Guid.Empty)
                        stopIdMap[clientId] = newId;

                    var newStop = new TripStop
                    {
                        Id          = newId,
                        TripId      = trip.Id,
                        Position    = s.Position,
                        Title       = s.Title.Trim(),
                        Category    = s.Category.Trim(),
                        ImageName   = NormalizeOptional(s.ImageName),
                        ImageUrl    = NormalizeOptional(s.ImageUrl),
                        Cost        = s.Cost,
                        Day         = s.Day,
                        Time        = NormalizeTime(s.Time),
                        Description = s.Description?.Trim() ?? string.Empty,
                        PlaceId     = NormalizeOptional(s.PlaceId),
                        Latitude    = s.Latitude,
                        Longitude   = s.Longitude
                    };

                    trip.Stops.Add(newStop);
                    db.TripStops.Add(newStop);
                }
            }
        }

        foreach (var existingStop in existingStopsById.Values)
        {
            if (!keptStopIds.Contains(existingStop.Id))
            {
                trip.Stops.Remove(existingStop);
                db.TripStops.Remove(existingStop);
            }
        }

        return stopIdMap;
    }

    private void ReconcileExpenses(
        Trip trip,
        List<UpsertExpenseRequest>? expenses,
        Dictionary<Guid, Guid> stopIdMap)
    {
        var existingExpensesById = trip.Expenses.ToDictionary(e => e.Id);
        var keptExpenseIds       = new HashSet<Guid>();

        if (expenses is not null)
        {
            foreach (var e in expenses)
            {
                var mappedStopId = ResolveMappedStopId(e.StopId, stopIdMap);

                if (e.Id is { } incomingId
                    && incomingId != Guid.Empty
                    && existingExpensesById.TryGetValue(incomingId, out var existingExpense)
                    && keptExpenseIds.Add(incomingId))
                {
                    existingExpense.Position = e.Position;
                    existingExpense.Title    = e.Title.Trim();
                    existingExpense.Amount   = e.Amount;
                    existingExpense.Date     = e.Date.Trim();
                    existingExpense.StopId   = mappedStopId;
                    existingExpense.Note     = e.Note?.Trim() ?? string.Empty;
                }
                else
                {
                    var newExpense = new TripExpense
                    {
                        Id       = Guid.NewGuid(),
                        TripId   = trip.Id,
                        Position = e.Position,
                        Title    = e.Title.Trim(),
                        Amount   = e.Amount,
                        Date     = e.Date.Trim(),
                        StopId   = mappedStopId,
                        Note     = e.Note?.Trim() ?? string.Empty
                    };

                    trip.Expenses.Add(newExpense);
                    db.TripExpenses.Add(newExpense);
                }
            }
        }

        foreach (var existingExpense in existingExpensesById.Values)
        {
            if (!keptExpenseIds.Contains(existingExpense.Id))
            {
                trip.Expenses.Remove(existingExpense);
                db.TripExpenses.Remove(existingExpense);
            }
        }
    }

    private static Guid? ResolveMappedStopId(Guid? stopId, Dictionary<Guid, Guid> stopIdMap)
    {
        if (stopId is null)
            return null;

        if (stopId.Value == Guid.Empty || !stopIdMap.TryGetValue(stopId.Value, out var resolved))
        {
            throw new AppServiceException(
                StatusCodes.Status400BadRequest,
                "Dữ liệu không hợp lệ",
                "Khoản chi tiêu liên kết đến điểm dừng không tồn tại trong chuyến đi.");
        }

        return resolved;
    }
}
