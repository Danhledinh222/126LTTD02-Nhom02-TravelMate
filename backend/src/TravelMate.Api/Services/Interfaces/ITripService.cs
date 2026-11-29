using TravelMate.Api.DTOs.Trips;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Nghiệp vụ quản lý chuyến đi theo chủ sở hữu.</summary>
public interface ITripService
{
    Task<List<TripSummaryResponse>> GetAllAsync(string ownerUid, CancellationToken cancellationToken = default);
    Task<TripResponse> GetByIdAsync(string ownerUid, Guid tripId, CancellationToken cancellationToken = default);
    Task<TripResponse> CreateAsync(string ownerUid, UpsertTripRequest request, CancellationToken cancellationToken = default);
    Task<TripResponse> UpdateAsync(string ownerUid, Guid tripId, UpsertTripRequest request, CancellationToken cancellationToken = default);
    Task DeleteAsync(string ownerUid, Guid tripId, CancellationToken cancellationToken = default);
}
