using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.Entities;
using TravelMate.Api.Helpers;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Đồng bộ và truy vấn hồ sơ người dùng trong SQL Server từ Firebase UID đã xác thực.</summary>
public sealed class AuthService(
    TravelMateDbContext db,
    IMediaCleanupService mediaCleanupService,
    IConfiguration configuration) : IAuthService
{
    public async Task<UserResponse> SyncCurrentUserAsync(
        string uid,
        string email,
        string displayName,
        string? pictureUrl,
        LoginRequest? request,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(email))
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Thiếu email", "Token không chứa email hợp lệ.");

        // Không tự động lấy ảnh đại diện từ nhà cung cấp đăng nhập (ví dụ Google) hay legacy request.AvatarUrl.
        _ = pictureUrl;
        _ = request?.AvatarUrl;

        var rawName = request?.Name?.Trim() is { Length: > 0 } n ? n : displayName;
        var name    = rawName.Trim();
        if (name.Length > 150)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Tên không hợp lệ", "Tên hiển thị tối đa 150 ký tự.");

        var user = await UpsertUserAsync(uid, email, name, cancellationToken);
        return ToUserResponse(user);
    }

    public async Task<UserResponse> GetMeAsync(string uid, CancellationToken cancellationToken = default)
    {
        var user = await FindExactUserAsync(uid, asNoTracking: true, cancellationToken)
                   ?? throw new AppServiceException(
                       StatusCodes.Status404NotFound,
                       "Chưa có hồ sơ",
                       "Tài khoản chưa được đồng bộ trên server. Hãy gọi POST /api/auth/login trước.");

        EnsureNotBlocked(user);
        return ToUserResponse(user);
    }

    public async Task<UserResponse> UpdateProfileAsync(
        string uid,
        UpdateProfileRequest request,
        CancellationToken cancellationToken = default)
    {
        if (request is null)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Dữ liệu không hợp lệ", "Thiếu thông tin cập nhật hồ sơ.");

        var trimmedName = request.Name?.Trim() ?? string.Empty;
        if (string.IsNullOrWhiteSpace(trimmedName))
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Tên không hợp lệ", "Tên hiển thị không được để trống.");
        if (trimmedName.Length > 150)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Tên không hợp lệ", "Tên hiển thị tối đa 150 ký tự.");

        var normalizedLocation = string.IsNullOrWhiteSpace(request.Location) ? null : request.Location.Trim();
        if (normalizedLocation is not null && normalizedLocation.Length > 200)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Địa điểm không hợp lệ", "Địa điểm tối đa 200 ký tự.");

        var requestedAvatar = request.HasAvatarUrl
            ? ValidateOptionalAvatarUrl(request.AvatarUrl)
            : null;

        var user = await FindExactUserAsync(uid, asNoTracking: false, cancellationToken)
                   ?? throw new AppServiceException(
                       StatusCodes.Status404NotFound,
                       "Chưa có hồ sơ",
                       "Tài khoản chưa được đồng bộ trên server. Hãy gọi POST /api/auth/login trước.");

        EnsureNotBlocked(user);

        var previousAvatar = string.IsNullOrWhiteSpace(user.AvatarUrl) ? null : user.AvatarUrl.Trim();
        var nextAvatar     = previousAvatar;

        if (request.HasAvatarUrl)
        {
            nextAvatar = requestedAvatar;
            if (nextAvatar is not null
                && !string.Equals(nextAvatar, previousAvatar, StringComparison.Ordinal)
                && CloudinaryAssetHelper.TryGetOwnedPublicId(nextAvatar, configuration, uid, requiredFolder: "avatars") is null)
            {
                throw new AppServiceException(
                    StatusCodes.Status400BadRequest,
                    "Ảnh đại diện không hợp lệ",
                    "AvatarUrl phải là URL ảnh đại diện Cloudinary hợp lệ thuộc tài khoản hiện tại.");
            }
        }

        user.Name      = trimmedName;
        user.Location  = normalizedLocation;
        user.AvatarUrl = nextAvatar;
        user.UpdatedAt = NextUpdatedAt(user.UpdatedAt);

        try
        {
            await mediaCleanupService.ExecuteWithAssetLocksAsync(
                [nextAvatar],
                () => db.SaveChangesAsync(cancellationToken),
                cancellationToken);
        }
        catch (DbUpdateConcurrencyException)
        {
            var exists = await FindExactUserAsync(uid, asNoTracking: true, CancellationToken.None) is not null;
            if (!exists)
                throw new AppServiceException(StatusCodes.Status404NotFound, "Chưa có hồ sơ", "Không tìm thấy hồ sơ tài khoản.");
            throw new AppServiceException(StatusCodes.Status409Conflict, "Xung đột cập nhật", "Hồ sơ vừa được cập nhật đồng thời, vui lòng thử lại.");
        }

        if (request.HasAvatarUrl
            && previousAvatar is not null
            && !string.Equals(previousAvatar, nextAvatar, StringComparison.Ordinal))
        {
            await mediaCleanupService.CleanupUnreferencedAssetsAsync(
                uid,
                [previousAvatar],
                requiredFolder: "avatars");
        }

        return ToUserResponse(user);
    }

    private static string? ValidateOptionalAvatarUrl(string? avatarUrl)
    {
        var rawAvatar = string.IsNullOrWhiteSpace(avatarUrl) ? null : avatarUrl.Trim();
        if (rawAvatar is not null && (!Uri.TryCreate(rawAvatar, UriKind.Absolute, out var uri) ||
                                      uri.Scheme != Uri.UriSchemeHttps ||
                                      rawAvatar.Length > 500))
        {
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Ảnh đại diện không hợp lệ", "AvatarUrl phải là URL HTTPS tối đa 500 ký tự.");
        }

        return rawAvatar;
    }

    private async Task<AppUser> UpsertUserAsync(
        string uid,
        string email,
        string name,
        CancellationToken cancellationToken)
    {
        var trimmedEmail = email.Trim();
        if (trimmedEmail.Length > 256)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Email không hợp lệ", "Email vượt quá 256 ký tự.");

        var user = await FindExactUserAsync(uid, asNoTracking: false, cancellationToken);
        if (user is null)
        {
            user = new AppUser
            {
                Uid       = uid,
                Email     = trimmedEmail,
                Name      = string.IsNullOrWhiteSpace(name) ? trimmedEmail.Split('@')[0] : name,
                Location  = null,
                AvatarUrl = null
            };
            db.Users.Add(user);
        }
        else
        {
            EnsureNotBlocked(user);

            user.Email = trimmedEmail;
            // Không ghi đè tên/ảnh/vị trí đã chỉnh sửa của người dùng; chỉ điền tên nếu dữ liệu cũ bị trống.
            if (string.IsNullOrWhiteSpace(user.Name) && !string.IsNullOrWhiteSpace(name))
                user.Name = name;
            user.UpdatedAt = NextUpdatedAt(user.UpdatedAt);
        }

        await db.SaveChangesAsync(cancellationToken);
        return user;
    }

    private async Task<AppUser?> FindExactUserAsync(string uid, bool asNoTracking, CancellationToken cancellationToken)
    {
        if (string.IsNullOrWhiteSpace(uid) || uid.Length > 128)
            return null;

        var query = db.WithExactUid(uid);
        if (asNoTracking)
            query = query.AsNoTracking();

        var candidates = await query.ToListAsync(cancellationToken);
        return candidates.SingleOrDefault(u => string.Equals(u.Uid, uid, StringComparison.Ordinal));
    }

    private static void EnsureNotBlocked(AppUser user)
    {
        if (user.DeletedAt is not null)
            throw new AppServiceException(StatusCodes.Status403Forbidden, "Tài khoản đã bị xóa", "Tài khoản này đã bị quản trị viên xóa.");
        if (user.IsLocked)
            throw new AppServiceException(StatusCodes.Status403Forbidden, "Tài khoản bị khóa", "Tài khoản này đã bị quản trị viên khóa.");
    }

    private static DateTime NextUpdatedAt(DateTime previous)
    {
        var previousUtc = DateTime.SpecifyKind(previous, DateTimeKind.Utc);
        var now = DateTime.UtcNow;
        return now > previousUtc ? now : previousUtc.AddTicks(1);
    }

    private static UserResponse ToUserResponse(AppUser user) =>
        new(user.Uid, user.Email, user.Name, user.Role, user.Location, user.AvatarUrl, user.IsLocked);
}
