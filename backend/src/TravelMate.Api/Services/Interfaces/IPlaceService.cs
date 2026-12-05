using TravelMate.Api.DTOs.Places;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Nghiệp vụ truy vấn danh mục địa điểm công khai.</summary>
public interface IPlaceService
{
    Task<PlacePageResponse> GetPlacesAsync(DiscoveryPlaceListRequest request, CancellationToken cancellationToken = default);
    Task<PlacePageResponse> GetRelatedAsync(string id, CancellationToken cancellationToken = default);
    Task<PlaceResponse> GetByIdAsync(string id, CancellationToken cancellationToken = default);
    Task<IReadOnlyList<PlaceRegionResponse>> GetRegionsAsync(CancellationToken cancellationToken = default);
    Task<PlacePageResponse> GetNearbyAsync(NearbyPlacesRequest request, CancellationToken cancellationToken = default);
}
