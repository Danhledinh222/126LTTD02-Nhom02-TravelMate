namespace TravelMate.Api.DTOs.Trips;

/// <summary>Payload tạo mới hoặc cập nhật toàn bộ chuyến đi.</summary>
public sealed record UpsertTripRequest(
    string Name,
    string DestinationId,
    string DestinationName,
    string StartDate,
    string EndDate,
    string? EndedOn,
    string? CoverImageUrl,
    long Budget,
    int People,
    string TravelType,
    List<string> Interests,
    string Pace,
    List<UpsertStopRequest>? Stops,
    List<UpsertExpenseRequest>? Expenses
);

public sealed record UpsertStopRequest(
    Guid? Id,
    int Position,
    string Title,
    string Category,
    string? ImageName,
    string? ImageUrl,
    long Cost,
    int Day,
    string Time,
    string Description,
    string? PlaceId
);

public sealed record UpsertExpenseRequest(
    Guid? Id,
    int Position,
    string Title,
    long Amount,
    string Date,
    Guid? StopId,
    string Note
);

/// <summary>Chi tiết đầy đủ chuyến đi trả về cho client.</summary>
public sealed record TripResponse(
    Guid Id,
    string OwnerUid,
    string Name,
    string DestinationId,
    string DestinationName,
    string StartDate,
    string EndDate,
    string? EndedOn,
    string? CoverImageUrl,
    long Budget,
    int People,
    string TravelType,
    List<string> Interests,
    string Pace,
    DateTime UpdatedAt,
    List<StopResponse> Stops,
    List<ExpenseResponse> Expenses
);

public sealed record StopResponse(
    Guid Id,
    int Position,
    string Title,
    string Category,
    string? ImageName,
    string? ImageUrl,
    long Cost,
    int Day,
    string Time,
    string Description,
    string? PlaceId
);

public sealed record ExpenseResponse(
    Guid Id,
    int Position,
    string Title,
    long Amount,
    string Date,
    Guid? StopId,
    string Note
);

/// <summary>Bản tóm tắt chuyến đi dùng cho danh sách.</summary>
public sealed record TripSummaryResponse(
    Guid Id,
    string Name,
    string DestinationId,
    string DestinationName,
    string StartDate,
    string EndDate,
    string? EndedOn,
    string? CoverImageUrl,
    long Budget,
    int People,
    DateTime UpdatedAt
);
