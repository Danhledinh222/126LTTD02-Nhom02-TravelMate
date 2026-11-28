using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Auth;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>Đồng bộ và truy vấn hồ sơ người dùng trong SQL Server từ Firebase UID đã xác thực.</summary>
public sealed class AuthService(TravelMateDbContext db) : IAuthService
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

        var rawName = request?.Name?.Trim() is { Length: > 0 } n ? n : displayName;
        var name    = rawName.Trim();
        if (name.Length > 150)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Tên không hợp lệ", "Tên hiển thị tối đa 150 ký tự.");

        var rawAvatar = request?.AvatarUrl?.Trim() is { Length: > 0 } a
            ? a
            : (string.IsNullOrWhiteSpace(pictureUrl) ? null : pictureUrl.Trim());

        if (rawAvatar is not null && (!Uri.TryCreate(rawAvatar, UriKind.Absolute, out var uri) ||
                                      uri.Scheme != Uri.UriSchemeHttps ||
                                      rawAvatar.Length > 500))
        {
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Ảnh đại diện không hợp lệ", "AvatarUrl phải là URL HTTPS tối đa 500 ký tự.");
        }

        var user = await UpsertUserAsync(uid, email, name, rawAvatar, cancellationToken);
        return ToUserResponse(user);
    }

    public async Task<UserResponse> GetMeAsync(string uid, CancellationToken cancellationToken = default)
    {
        var user = await db.Users.AsNoTracking().FirstOrDefaultAsync(u => u.Uid == uid, cancellationToken)
                   ?? throw new AppServiceException(
                       StatusCodes.Status404NotFound,
                       "Chưa có hồ sơ",
                       "Tài khoản chưa được đồng bộ trên server. Hãy gọi POST /api/auth/login trước.");

        return ToUserResponse(user);
    }

    private async Task<AppUser> UpsertUserAsync(
        string uid,
        string email,
        string name,
        string? avatarUrl,
        CancellationToken cancellationToken)
    {
        var trimmedEmail = email.Trim();
        if (trimmedEmail.Length > 256)
            throw new AppServiceException(StatusCodes.Status400BadRequest, "Email không hợp lệ", "Email vượt quá 256 ký tự.");

        var user = await db.Users.FirstOrDefaultAsync(u => u.Uid == uid, cancellationToken);
        if (user is null)
        {
            user = new AppUser
            {
                Uid       = uid,
                Email     = trimmedEmail,
                Name      = string.IsNullOrWhiteSpace(name) ? trimmedEmail.Split('@')[0] : name,
                AvatarUrl = avatarUrl
            };
            db.Users.Add(user);
        }
        else
        {
            if (user.IsLocked)
                throw new AppServiceException(StatusCodes.Status403Forbidden, "Tài khoản bị khóa", "Tài khoản này đã bị quản trị viên khóa.");

            user.Email = trimmedEmail;
            if (!string.IsNullOrWhiteSpace(name))
                user.Name = name;
            if (!string.IsNullOrWhiteSpace(avatarUrl))
                user.AvatarUrl = avatarUrl;
            user.UpdatedAt = DateTime.UtcNow;
        }

        await db.SaveChangesAsync(cancellationToken);
        return user;
    }

    private static UserResponse ToUserResponse(AppUser user) =>
        new(user.Uid, user.Email, user.Name, user.Role, user.AvatarUrl, user.IsLocked);
}
