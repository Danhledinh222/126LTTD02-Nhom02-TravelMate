using TravelMate.Api.Common;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Services;

namespace TravelMate.Api.Validation;

internal static class AdminUserManagementValidator
{
    public const int MaxUidLength = 128;
    public const int MaxQueryLength = 256;
    public const int MaxNameLength = 150;
    public const int MaxLocationLength = 200;

    internal sealed record ValidatedListQuery(
        string? Q,
        string RoleFilter,
        string StatusFilter,
        int Page,
        int PageSize);

    internal sealed record ValidatedProfileUpdate(
        string Name,
        string? Location,
        string Version);

    internal sealed record ValidatedRoleUpdate(
        string Role,
        string Version);

    internal sealed record ValidatedStatusUpdate(
        string Status,
        string Version);

    public static string ValidateExactUid(string? uid)
    {
        if (string.IsNullOrWhiteSpace(uid) || uid.Length > MaxUidLength || uid.Any(char.IsControl))
            throw Invalid("UID người dùng không hợp lệ.");
        return uid;
    }

    public static ValidatedListQuery ValidateListQuery(AdminUserListRequest? request)
    {
        request ??= new AdminUserListRequest();
        var (page, pageSize) = PlaceService.ValidatePagination(request.Page, request.PageSize);

        string? normalizedQ = null;
        if (request.Q is not null)
        {
            if (request.Q.Length > MaxQueryLength)
                throw Invalid($"Từ khóa tìm kiếm không được vượt quá {MaxQueryLength} ký tự.");
            if (request.Q.Any(char.IsControl))
                throw Invalid("Từ khóa tìm kiếm chứa ký tự không hợp lệ.");
            var trimmed = request.Q.Trim();
            if (trimmed.Length > 0)
                normalizedQ = trimmed;
        }

        var roleFilter = string.IsNullOrEmpty(request.Role) ? "all" : request.Role;
        if (roleFilter is not ("all" or "user" or "admin"))
            throw Invalid("Bộ lọc vai trò chỉ chấp nhận all, user hoặc admin.");

        var statusFilter = string.IsNullOrEmpty(request.Status) ? "all" : request.Status;
        if (statusFilter is not ("all" or "active" or "locked" or "deleted"))
            throw Invalid("Bộ lọc trạng thái chỉ chấp nhận all, active, locked hoặc deleted.");

        return new ValidatedListQuery(normalizedQ, roleFilter, statusFilter, page, pageSize);
    }

    public static ValidatedProfileUpdate ValidateProfileUpdate(UpdateAdminUserProfileRequest? request)
    {
        if (request is null)
            throw Invalid("Thiếu thông tin cập nhật hồ sơ.");

        var trimmedName = request.Name?.Trim();
        if (string.IsNullOrEmpty(trimmedName) || trimmedName.Length > MaxNameLength)
            throw Invalid($"Tên hiển thị phải có từ 1 đến {MaxNameLength} ký tự.");
        if (trimmedName.Any(char.IsControl))
            throw Invalid("Tên hiển thị chứa ký tự không hợp lệ.");

        string? normalizedLocation = null;
        if (!string.IsNullOrWhiteSpace(request.Location))
        {
            var trimmedLocation = request.Location.Trim();
            if (trimmedLocation.Length > MaxLocationLength)
                throw Invalid($"Địa điểm không được vượt quá {MaxLocationLength} ký tự.");
            if (trimmedLocation.Any(char.IsControl))
                throw Invalid("Địa điểm chứa ký tự không hợp lệ.");
            normalizedLocation = trimmedLocation;
        }

        var version = ValidateVersion(request.Version);
        return new ValidatedProfileUpdate(trimmedName, normalizedLocation, version);
    }

    public static ValidatedRoleUpdate ValidateRoleUpdate(UpdateAdminUserRoleRequest? request)
    {
        if (request is null)
            throw Invalid("Thiếu thông tin cập nhật vai trò.");

        if (request.Role is not ("user" or "admin"))
            throw Invalid("Vai trò chỉ chấp nhận chính xác 'user' hoặc 'admin'.");

        if (request.Role == "admin" && request.ConfirmAdmin != true)
            throw Invalid("Cần xác nhận confirmAdmin = true khi cấp quyền quản trị viên.");

        var version = ValidateVersion(request.Version);
        return new ValidatedRoleUpdate(request.Role, version);
    }

    public static ValidatedStatusUpdate ValidateStatusUpdate(UpdateAdminUserStatusRequest? request)
    {
        if (request is null)
            throw Invalid("Thiếu thông tin cập nhật trạng thái.");

        if (request.Status is not ("active" or "locked" or "deleted"))
            throw Invalid("Trạng thái chỉ chấp nhận chính xác 'active', 'locked' hoặc 'deleted'.");

        var version = ValidateVersion(request.Version);
        return new ValidatedStatusUpdate(request.Status, version);
    }

    private static string ValidateVersion(string? version)
    {
        if (string.IsNullOrWhiteSpace(version))
            throw Invalid("Phiên bản tài khoản (version) là bắt buộc.");
        return version;
    }

    internal static AppServiceException Invalid(string message) =>
        new(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", message);
}
