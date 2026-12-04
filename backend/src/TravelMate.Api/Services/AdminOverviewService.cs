using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Truy vấn số liệu tổng quan quản trị từ SQL Server.</summary>
public sealed class AdminOverviewService(TravelMateDbContext db) : IAdminOverviewService
{
    public async Task<AdminOverviewResponse> GetOverviewAsync(CancellationToken cancellationToken = default)
    {
        // Same non-deleted SQL profiles as the user-management screen (locked profiles are included).
        var users = db.Users.AsNoTracking().Where(u => u.DeletedAt == null);
        var stats = await users.GroupBy(_ => 1)
            .Select(g => new { Total = g.Count(), Locked = g.Count(u => u.IsLocked) })
            .SingleOrDefaultAsync(cancellationToken);
        var today = DateTime.UtcNow;
        var start = new DateTime(today.Year, today.Month, 1, 0, 0, 0, DateTimeKind.Utc);
        var byDay = await users.Where(u => u.CreatedAt >= start && u.CreatedAt <= today)
            .GroupBy(u => u.CreatedAt.Day)
            .Select(g => new { Day = g.Key, Count = g.Count() })
            .ToDictionaryAsync(row => row.Day, row => row.Count, cancellationToken);
        var daily = Enumerable.Range(1, today.Day).Select(day => byDay.GetValueOrDefault(day)).ToArray();

        var placeCounts = await db.ActivePlaces.AsNoTracking()
            .GroupBy(p => p.Category)
            .Select(g => new { Category = g.Key, Count = g.Count() })
            .ToDictionaryAsync(row => row.Category, row => row.Count, cancellationToken);
        var categoryRows = await db.PlaceCategories.AsNoTracking().ToListAsync(cancellationToken);
        var categories = categoryRows.OrderBy(c => c.Code switch { "beach" => 0, "nature" => 1, "food" => 2, "culture" => 3, _ => 4 })
            .ThenBy(c => c.Name, StringComparer.OrdinalIgnoreCase)
            .Select(c => new AdminCategoryCountResponse(c.Code, placeCounts.GetValueOrDefault(c.Code)) { Name = c.Name })
            .ToList();
        var reviews = await db.ModerationQueue().AsNoTracking()
            .GroupBy(_ => 1).Select(g => new { Total = g.Count(), Reported = g.Count(r => r.Status == ReviewStatus.Reported) })
            .SingleOrDefaultAsync(cancellationToken);

        return new AdminOverviewResponse(stats?.Total ?? 0, stats?.Locked ?? 0, placeCounts.Values.Sum(), categories,
            categoryRows.Count, reviews?.Total ?? 0, reviews?.Reported ?? 0,
            new AdminAccountGrowthResponse(DateOnly.FromDateTime(start), daily));
    }
}
