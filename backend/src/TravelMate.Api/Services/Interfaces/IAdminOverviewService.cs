using TravelMate.Api.DTOs.Admin;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Nghiệp vụ tổng hợp số liệu bảng điều khiển quản trị.</summary>
public interface IAdminOverviewService
{
    Task<AdminOverviewResponse> GetOverviewAsync(CancellationToken cancellationToken = default);
}
