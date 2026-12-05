namespace TravelMate.Api.DTOs.Admin;

/// <summary>Số liệu tổng quan hệ thống dành cho quản trị viên.</summary>
public sealed record AdminOverviewResponse(
    int UserCount,
    int LockedUserCount,
    int PlaceCount,
    IReadOnlyList<AdminCategoryCountResponse> Categories,
    int CategoryCount,
    int ReviewCount,
    int ReportedReviewCount,
    AdminAccountGrowthResponse AccountGrowth);

public sealed record AdminAccountGrowthResponse(DateOnly Month, IReadOnlyList<int> DailyNewUsers);

/// <summary>Số lượng địa điểm theo mã danh mục chuẩn.</summary>
public sealed record AdminCategoryCountResponse(
    string Code,
    int Count)
{
    public string? Name { get; init; }
}
