using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Truy vấn số liệu tổng quan quản trị từ SQL Server.</summary>
public sealed class AdminOverviewService(TravelMateDbContext db) : IAdminOverviewService
{
    internal static readonly string[] CanonicalCategories = ["beach", "nature", "food", "culture"];

    public async Task<AdminOverviewResponse> GetOverviewAsync(CancellationToken cancellationToken = default)
    {
        var userCount = await db.Users.AsNoTracking()
            .CountAsync(u => u.DeletedAt == null, cancellationToken);
        var lockedUserCount = await db.Users.AsNoTracking()
            .CountAsync(u => u.DeletedAt == null && u.IsLocked, cancellationToken);
        var categoryCounts = await db.ActivePlaces.AsNoTracking()
            .GroupBy(p => p.Category)
            .Select(g => new { Category = g.Key, Count = g.Count() })
            .ToListAsync(cancellationToken);

        var countByCode = new Dictionary<string, int>(StringComparer.OrdinalIgnoreCase);
        foreach (var entry in categoryCounts)
        {
            if (string.IsNullOrWhiteSpace(entry.Category))
                continue;

            var code = entry.Category.Trim();
            countByCode[code] = countByCode.GetValueOrDefault(code) + entry.Count;
        }

        var categories = CanonicalCategories
            .Select(code => new AdminCategoryCountResponse(code, countByCode.GetValueOrDefault(code)))
            .ToList();

        return new AdminOverviewResponse(userCount, lockedUserCount, categoryCounts.Sum(g => g.Count), categories);
    }
}
