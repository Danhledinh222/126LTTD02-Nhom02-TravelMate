using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Entities;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

public sealed class AdminCategoryService(TravelMateDbContext db)
{
    private IQueryable<AdminCategoryResponse> Rows(string? code = null)
    {
        var query = db.PlaceCategories.AsNoTracking();
        if (code is not null) query = query.Where(c => c.Code == code);
        return query.OrderBy(c => c.Name).ThenBy(c => c.Code)
            .Select(c => new AdminCategoryResponse(c.Code, c.Name, c.Description, c.Icon, c.IsHidden,
                PlaceCategory.IsPlannerCode(c.Code), db.Places.Count(p => p.Category == c.Code), c.Version));
    }

    public Task<List<AdminCategoryResponse>> ListAsync(CancellationToken ct) => Rows().ToListAsync(ct);

    public async Task<AdminCategoryResponse> GetAsync(string code, CancellationToken ct)
    {
        AdminCategoryValidation.Code(code);
        return await Rows(code).FirstOrDefaultAsync(ct) ?? throw Missing();
    }

    public async Task<AdminCategoryResponse> CreateAsync(CreateAdminCategoryRequest request, CancellationToken ct)
    {
        var code = AdminCategoryValidation.Code(request.Code);
        var category = new PlaceCategory { Code = code, Name = "", NormalizedName = "" };
        SetFields(category, request);
        db.PlaceCategories.Add(category);
        await SaveAsync(category, ct);
        return await GetAsync(code, ct);
    }

    public async Task<AdminCategoryResponse> UpdateAsync(string code, UpdateAdminCategoryRequest request, CancellationToken ct)
    {
        var category = await ForWrite(code, request.Version, ct);
        SetFields(category, request);
        await SaveAsync(category, ct);
        return await GetAsync(code, ct);
    }

    public async Task<AdminCategoryResponse> VisibilityAsync(string code, SetAdminCategoryVisibilityRequest request, CancellationToken ct)
    {
        var category = await ForWrite(code, request.Version, ct);
        category.IsHidden = request.IsHidden ?? throw AdminCategoryValidation.Invalid("Trạng thái là bắt buộc.");
        if (category.IsHidden && PlaceCategory.IsPlannerCode(code)) throw Protected();
        category.Version = Guid.NewGuid();
        await SaveAsync(category, ct);
        return await GetAsync(code, ct);
    }

    public async Task DeleteAsync(string code, Guid? version, CancellationToken ct)
    {
        var category = await ForWrite(code, version, ct);
        if (PlaceCategory.IsPlannerCode(code)) throw Protected();
        if (await db.Places.AnyAsync(p => p.Category == code, ct)) throw InUse();
        db.PlaceCategories.Remove(category);
        await SaveAsync(category, ct);
    }

    private static void SetFields(PlaceCategory category, AdminCategoryFields fields)
    {
        category.Name = AdminCategoryValidation.Name(fields.Name);
        category.NormalizedName = PlaceSearchText.Normalize(category.Name);
        if (category.NormalizedName.Length is 0 or > 100) throw AdminCategoryValidation.Invalid("Tên danh mục không hợp lệ.");
        category.Description = AdminCategoryValidation.Description(fields.Description);
        category.Icon = AdminCategoryValidation.Icon(fields.Icon);
        category.Version = Guid.NewGuid();
    }

    private async Task<PlaceCategory> ForWrite(string code, Guid? rawVersion, CancellationToken ct)
    {
        AdminCategoryValidation.Code(code);
        var version = AdminCategoryValidation.Version(rawVersion);
        var row = await db.PlaceCategories.SingleOrDefaultAsync(c => c.Code == code, ct) ?? throw Missing();
        if (row.Version != version) throw Stale();
        return row;
    }

    private async Task SaveAsync(PlaceCategory category, CancellationToken ct)
    {
        var state = db.Entry(category).State;
        try { await db.SaveChangesAsync(ct); }
        catch (DbUpdateConcurrencyException) { throw Stale(); }
        catch (DbUpdateException)
        {
            if (state == EntityState.Deleted && await db.Places.AnyAsync(p => p.Category == category.Code, ct)) throw InUse();
            if (state != EntityState.Deleted && await db.PlaceCategories.AnyAsync(c =>
                (state == EntityState.Added && c.Code == category.Code) ||
                (c.Code != category.Code && c.NormalizedName == category.NormalizedName), ct))
                throw Conflict("category_duplicate", "Tên hoặc mã danh mục đã tồn tại.");
            throw;
        }
    }

    private static AppServiceException Missing() => new(404, "Không tìm thấy", "Không tìm thấy danh mục.");
    private static AppServiceException Stale() => Conflict("category_version_conflict", "Danh mục đã thay đổi. Vui lòng tải lại.");
    private static AppServiceException InUse() => Conflict("category_in_use", "Hãy chuyển tất cả địa điểm liên kết (kể cả địa điểm ẩn) trước khi xóa.");
    private static AppServiceException Protected() => Conflict("category_protected", "Không thể ẩn hoặc xóa mã danh mục dùng cho trình lập lịch.");
    private static AppServiceException Conflict(string code, string detail) => new(409, "Xung đột", detail,
        new Dictionary<string, object?> { ["code"] = code });
}
