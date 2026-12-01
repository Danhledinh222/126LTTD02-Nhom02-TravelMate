using System.Data;
using System.Data.Common;
using System.Globalization;
using Microsoft.Data.SqlClient;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging.Abstractions;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Entities;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

/// <summary>Quản lý hồ sơ và quyền truy cập chỉ trong SQL; không thay đổi tài khoản Firebase.</summary>
public sealed class AdminUserManagementService(
    TravelMateDbContext db,
    DbContextOptions<TravelMateDbContext> dbOptions,
    ILogger<AdminUserManagementService> logger)
{
    private const string Active = "active";
    private const string Locked = "locked";
    private const string Deleted = "deleted";
    private const string NameEmailSearchCollation = "Latin1_General_100_CI_AS_KS_WS";

    public async Task<AdminManagedUserPageResponse> ListAsync(AdminUserListRequest request, CancellationToken cancellationToken)
    {
        var input = AdminUserManagementValidator.ValidateListQuery(request);
        var sqlServer = db.Database.IsSqlServer();
        var query = db.Users.AsNoTracking();

        if (input.RoleFilter != "all")
            query = query.WithExactRole(input.RoleFilter, sqlServer);

        query = input.StatusFilter switch
        {
            Active => query.Where(u => u.DeletedAt == null && !u.IsLocked),
            Locked => query.Where(u => u.DeletedAt == null && u.IsLocked),
            Deleted => query.Where(u => u.DeletedAt != null),
            _ => query
        };

        if (input.Q is { } term)
        {
            var uid = request.Q!; // The UID branch must match the original term, including any padding.
            if (sqlServer)
            {
                query = query.Where(u =>
                    (u.Uid == uid && EF.Functions.DataLength(u.Uid) == uid.Length * 2) ||
                    EF.Functions.Collate(u.Name, NameEmailSearchCollation).Contains(term) ||
                    EF.Functions.Collate(u.Email, NameEmailSearchCollation).Contains(term));
            }
            else
            {
                var foldedTerm = term.ToLowerInvariant();
                query = query.Where(u => u.Uid == uid ||
                    u.Name.ToLower().Contains(foldedTerm) || u.Email.ToLower().Contains(foldedTerm));
            }
        }

        var rows = await query.OrderBy(u => u.Name).ThenBy(u => u.Uid)
            .Skip((input.Page - 1) * input.PageSize)
            .Take(input.PageSize + 1)
            .ToListAsync(cancellationToken);

        return new AdminManagedUserPageResponse(rows.Take(input.PageSize).Select(ToResponse).ToList(),
            input.Page, input.PageSize, rows.Count > input.PageSize);
    }

    public async Task<AdminManagedUserResponse> GetByUidAsync(string uid, CancellationToken cancellationToken)
    {
        uid = AdminUserManagementValidator.ValidateExactUid(uid);
        var user = await db.WithExactUid(uid).AsNoTracking().SingleOrDefaultAsync(cancellationToken);
        return user is not null && string.Equals(user.Uid, uid, StringComparison.Ordinal)
            ? ToResponse(user)
            : throw NotFound();
    }

    public Task<AdminManagedUserResponse> UpdateProfileAsync(string actorUid, string uid,
        UpdateAdminUserProfileRequest request, CancellationToken cancellationToken)
    {
        var input = AdminUserManagementValidator.ValidateProfileUpdate(request);
        return MutateAsync(actorUid, uid, input.Version, Mutation.Profile, (user, _) =>
        {
            EnsureNotDeleted(user);
            user.Name = input.Name;
            user.Location = input.Location;
        }, cancellationToken);
    }

    public Task<AdminManagedUserResponse> UpdateRoleAsync(string actorUid, string uid,
        UpdateAdminUserRoleRequest request, CancellationToken cancellationToken)
    {
        var input = AdminUserManagementValidator.ValidateRoleUpdate(request);
        return MutateAsync(actorUid, uid, input.Version, Mutation.Role, (user, _) =>
        {
            EnsureNotDeleted(user);
            user.Role = input.Role;
        }, cancellationToken);
    }

    public Task<AdminManagedUserResponse> UpdateStatusAsync(string actorUid, string uid,
        UpdateAdminUserStatusRequest request, CancellationToken cancellationToken)
    {
        var input = AdminUserManagementValidator.ValidateStatusUpdate(request);
        return MutateAsync(actorUid, uid, input.Version, Mutation.Status, (user, updatedAt) =>
        {
            if (user.DeletedAt is not null && input.Status != Locked)
                throw Conflict("admin_user_state_conflict", "Chỉ có thể khôi phục tài khoản đã xóa về trạng thái khóa.");

            if (input.Status == Deleted)
            {
                user.DeletedAt = updatedAt;
            }
            else
            {
                user.DeletedAt = null;
                user.IsLocked = input.Status == Locked;
            }
        }, cancellationToken);
    }

    private async Task<AdminManagedUserResponse> MutateAsync(string actorUid, string uid, string version,
        Mutation operation, Action<AppUser, DateTime> apply, CancellationToken requestAborted)
    {
        uid = AdminUserManagementValidator.ValidateExactUid(uid);
        if (string.IsNullOrWhiteSpace(actorUid) || actorUid.Length > AdminUserManagementValidator.MaxUidLength || actorUid != actorUid.Trim())
            throw Forbidden();

        // Keep EF/provider exception messages (which may contain profile data) out of the mutation audit.
        var options = new DbContextOptionsBuilder<TravelMateDbContext>(dbOptions)
            .UseLoggerFactory(NullLoggerFactory.Instance).EnableSensitiveDataLogging(false).Options;
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(requestAborted);
        timeout.CancelAfter(TimeSpan.FromSeconds(30));
        var token = timeout.Token;
        for (var attempt = 0; ; attempt++)
        {
            try
            {
                await using var writeDb = new TravelMateDbContext(options);
                await using var transaction = await writeDb.Database.BeginTransactionAsync(IsolationLevel.Serializable, token);
                if (writeDb.Database.IsSqlServer())
                {
                    // Serialize these writes across API instances. Acquire the transaction-owned lock before reading
                    // the actor/target; otherwise two admins changing each other can deadlock upgrading read locks.
                    await writeDb.Database.ExecuteSqlRawAsync(
                        """
                        DECLARE @lockResult int;
                        EXEC @lockResult = sys.sp_getapplock
                            @Resource = N'TravelMate.AdminUserManagement', @LockMode = 'Exclusive',
                            @LockOwner = 'Transaction', @LockTimeout = 5000;
                        IF @lockResult < 0 THROW 51001, 'Account management lock unavailable.', 1;
                        """, token);
                }

                var actor = await writeDb.WithExactUid(actorUid).AsNoTracking().SingleOrDefaultAsync(token);
                if (actor is null || !string.Equals(actor.Uid, actorUid, StringComparison.Ordinal) || !actor.IsActiveAdmin)
                    throw Forbidden();

                var target = await writeDb.WithExactUid(uid).SingleOrDefaultAsync(token);
                if (target is null || !string.Equals(target.Uid, uid, StringComparison.Ordinal))
                    throw NotFound();

                if (operation != Mutation.Profile && string.Equals(actor.Uid, target.Uid, StringComparison.Ordinal))
                    throw Conflict("admin_user_self_protected", "Không thể tự thay đổi vai trò hoặc trạng thái tài khoản.");
                if (!string.Equals(FormatVersion(target.UpdatedAt), version, StringComparison.Ordinal))
                    throw VersionConflict();

                var wasActiveAdmin = target.IsActiveAdmin;
                var now = DateTime.UtcNow;
                var updatedAt = now > target.UpdatedAt ? now : target.UpdatedAt.AddTicks(1);
                apply(target, updatedAt);
                if (wasActiveAdmin && !target.IsActiveAdmin)
                {
                    var otherAdminsQuery = writeDb.Users.AsNoTracking()
                        .Where(u => u.DeletedAt == null && !u.IsLocked)
                        .WithExactRole("admin", writeDb.Database.IsSqlServer());
                    var otherAdmins = writeDb.Database.IsSqlServer()
                        ? otherAdminsQuery.Where(u => u.Uid != target.Uid || EF.Functions.DataLength(u.Uid) != target.Uid.Length * 2)
                        : otherAdminsQuery.Where(u => u.Uid != target.Uid);
                    if (!await otherAdmins.AnyAsync(token))
                        throw Conflict("admin_user_last_admin", "Phải giữ ít nhất một quản trị viên đang hoạt động.");
                }

                target.UpdatedAt = updatedAt;
                await writeDb.SaveChangesAsync(token);
                await transaction.CommitAsync(token);

                logger.LogInformation("Admin account mutation committed. Operation {Operation}, actor UID {ActorUid}, target UID {TargetUid}.",
                    operation, actor.Uid, target.Uid);
                return ToResponse(target);
            }
            catch (DbUpdateConcurrencyException)
            {
                throw VersionConflict();
            }
            catch (Exception ex) when (attempt == 0 && !token.IsCancellationRequested && IsSqlDeadlock(ex))
            {
                // SQL Server rolled back the victim. Restart from the actor check and version check.
            }
            catch (Exception ex) when (!requestAborted.IsCancellationRequested &&
                                       ex is DbException or DbUpdateException or TimeoutException or OperationCanceledException)
            {
                logger.LogWarning("Admin account mutation could not be confirmed. Operation {Operation}, actor UID {ActorUid}, target UID {TargetUid}.",
                    operation, actorUid, uid);
                throw new AppServiceException(StatusCodes.Status503ServiceUnavailable, "Không thể xác nhận cập nhật",
                    "Vui lòng tải lại tài khoản trước khi thử lại.");
            }
        }
    }

    private static bool IsSqlDeadlock(Exception ex) => ex is SqlException { Number: 1205 }
        or DbUpdateException { InnerException: SqlException { Number: 1205 } };

    private static void EnsureNotDeleted(AppUser user)
    {
        if (user.DeletedAt is not null)
            throw Conflict("admin_user_state_conflict", "Cần khôi phục tài khoản trước khi cập nhật.");
    }

    private static AdminManagedUserResponse ToResponse(AppUser user) => new(
        user.Uid, user.Email, user.Name, user.Location, user.Role,
        user.DeletedAt is not null ? Deleted : user.IsLocked ? Locked : Active,
        FormatVersion(user.UpdatedAt));

    private static string FormatVersion(DateTime updatedAt) =>
        DateTime.SpecifyKind(updatedAt, DateTimeKind.Utc).ToString("O", CultureInfo.InvariantCulture);

    private static AppServiceException NotFound() =>
        new(StatusCodes.Status404NotFound, "Không tìm thấy", "Không tìm thấy tài khoản.");

    private static AppServiceException Forbidden() =>
        new(StatusCodes.Status403Forbidden, "Không có quyền cập nhật", "Tài khoản hiện tại không có quyền quản trị.");

    private static AppServiceException VersionConflict() =>
        Conflict("admin_user_version_conflict", "Tài khoản đã được cập nhật. Vui lòng tải lại trước khi lưu.");

    private static AppServiceException Conflict(string code, string detail) =>
        new(StatusCodes.Status409Conflict, "Xung đột cập nhật tài khoản", detail,
            new Dictionary<string, object?> { ["code"] = code });

    private enum Mutation { Profile, Role, Status }
}
