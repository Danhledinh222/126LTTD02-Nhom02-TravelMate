using System.Data;
using System.Data.Common;
using System.Security.Cryptography;
using System.Text;
using FirebaseAdmin.Auth;
using Microsoft.Data.SqlClient;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging.Abstractions;
using TravelMate.Api.Common;
using TravelMate.Api.Data;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Entities;
using TravelMate.Api.Services.Interfaces;
using TravelMate.Api.Validation;

namespace TravelMate.Api.Services;

public sealed class AdminUserService(
    DbContextOptions<TravelMateDbContext> dbOptions,
    IFirebaseUserProvisioner firebase,
    ILogger<AdminUserService> logger)
{
    private static readonly TimeSpan WriteTimeout = TimeSpan.FromSeconds(30);

    public async Task<CreateAdminUserResponse> CreateAsync(
        string actorUid, CreateAdminUserRequest request, CancellationToken requestAborted)
    {
        var input = AdminCreateUserRequestValidator.ValidateAndNormalize(request);
        // A server-chosen Firebase UID doubles as the recovery reference if the SDK loses its reply.
        // A caller cannot choose an existing UID. No lookup by email, adoption, updates or custom claims.
        var uid = Guid.NewGuid().ToString("N");
        var user = new AppUser { Uid = uid, Email = input.Email, Name = input.Name, Role = input.Role };

        // EF otherwise logs SaveChanges exceptions *before* our catch; provider error text can contain row values.
        // Keep this suppression local to provisioning, with structured, non-sensitive audit events below.
        await using var db = new TravelMateDbContext(new DbContextOptionsBuilder<TravelMateDbContext>(dbOptions)
            .UseLoggerFactory(NullLoggerFactory.Instance).EnableSensitiveDataLogging(false).Options);
        using var preflight = CancellationTokenSource.CreateLinkedTokenSource(requestAborted);
        preflight.CancelAfter(WriteTimeout);
        try
        {
            if (await ExistsAsync(db, user, preflight.Token)) throw AdminUserErrors.Conflict();
        }
        catch (OperationCanceledException) when (requestAborted.IsCancellationRequested) { throw; }
        catch (Exception ex) when (ex is not AppServiceException) { throw AdminUserErrors.Unavailable(); }

        requestAborted.ThrowIfCancellationRequested();
        logger.LogInformation("Admin provision started. Actor hash {ActorHash}, Firebase UID {Uid}, role {Role}.",
            Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(actorUid))), uid, user.Role);
        // From the first external write onward, finish or compensate even if the HTTP client disconnects.
        using var createTimeout = new CancellationTokenSource(WriteTimeout);
        try
        {
            await firebase.CreateAsync(new UserRecordArgs
            {
                Uid = uid, Email = input.Email, DisplayName = input.Name, Password = input.Password, EmailVerified = true
            }, createTimeout.Token);
        }
        catch (AppServiceException) { throw; } // Known, sanitized rejection; we do not own an identity.
        catch (Exception) { throw Recovery(uid, "Firebase create unconfirmed"); }

        var result = await InsertProfileAsync(db, user);
        if (result == ProfileWrite.UidLinked) throw Recovery(uid, "SQL profile already linked");
        if (result != ProfileWrite.Created)
        {
            await DeleteIfUnlinkedAsync(db, uid);
            logger.LogWarning("Admin provision rolled back after SQL insert failed. Firebase UID {Uid}.", uid);
            throw result == ProfileWrite.Duplicate ? AdminUserErrors.Conflict() : AdminUserErrors.Unavailable();
        }

        logger.LogInformation("Admin provision completed. Firebase UID {Uid}, role {Role}.", uid, user.Role);
        return new CreateAdminUserResponse(uid, user.Email, user.Name, user.Role);
    }

    private enum ProfileWrite { Created, UidLinked, Duplicate, Rejected }

    private async Task<ProfileWrite> InsertProfileAsync(TravelMateDbContext db, AppUser user)
    {
        using var timeout = new CancellationTokenSource(WriteTimeout);
        var token = timeout.Token;
        var commitStarted = false;
        try
        {
            await using var transaction = await db.Database.BeginTransactionAsync(IsolationLevel.Serializable, token);
            // First login may have won, even with a different email. Never adopt, promote or delete that UID.
            if (await db.Users.AnyAsync(u => u.Uid == user.Uid, token)) return ProfileWrite.UidLinked;
            if (await db.Users.AnyAsync(u => u.Email.ToLower() == user.Email, token)) return ProfileWrite.Duplicate;

            db.Users.Add(user);
            try { await db.SaveChangesAsync(token); }
            catch (DbUpdateException ex) when (!token.IsCancellationRequested && IsInsertRejection(ex.InnerException))
            {
                // Confirm rollback before considering cleanup. A broken connection or an aborted
                // transaction that cannot acknowledge rollback goes to reconciliation instead.
                await transaction.RollbackAsync(token);
                return ex.InnerException is SqlException { Number: 2601 or 2627 } ? ProfileWrite.Duplicate : ProfileWrite.Rejected;
            }
            commitStarted = true;
            await transaction.CommitAsync(token);
            return ProfileWrite.Created;
        }
        catch (Exception)
        {
            // A failed recheck, rollback/disposal, or lost COMMIT reply is not a rejection.
            throw Recovery(user.Uid, commitStarted ? "SQL commit unconfirmed" : "SQL write unconfirmed");
        }
    }

    private static bool IsInsertRejection(Exception? error) => error switch
    {
        // Statement-level server errors, not transport errors, deadlocks or lock/command timeouts.
        SqlException sql => sql is { Class: >= 11 and <= 16, Number: > 0 and not (1205 or 1222), IsTransient: false },
        DbException db => !db.IsTransient,
        _ => false
    };

    private async Task DeleteIfUnlinkedAsync(TravelMateDbContext db, string uid)
    {
        using var timeout = new CancellationTokenSource(WriteTimeout);
        try
        {
            // The insert transaction has ended. Protect the UID key range through deletion so a login
            // cannot commit a profile in the gap between this fresh check and the Firebase call.
            await using var guard = await db.Database.BeginTransactionAsync(IsolationLevel.Serializable, timeout.Token);
            if (!await db.Users.AnyAsync(u => u.Uid == uid, timeout.Token))
            {
                await firebase.DeleteCreatedAsync(uid, timeout.Token);
                return;
            }
        }
        catch (Exception) { throw Recovery(uid, "Firebase rollback unconfirmed"); }
        throw Recovery(uid, "SQL profile already linked");
    }

    private static Task<bool> ExistsAsync(TravelMateDbContext db, AppUser user, CancellationToken token) =>
        db.Users.AsNoTracking().AnyAsync(u => u.Uid == user.Uid || u.Email.ToLower() == user.Email, token);

    private AppServiceException Recovery(string uid, string stage)
    {
        logger.LogError("Admin provision requires reconciliation: {Stage}. Compare Firebase and SQL for UID {Uid} before retrying.", stage, uid);
        return new AppServiceException(503, "Cần đối soát tài khoản",
            "Liên hệ người vận hành để đối chiếu Firebase và SQL theo mã tham chiếu trước khi thử lại.",
            new Dictionary<string, object?> { ["code"] = "provisioning_recovery_required", ["recoveryId"] = uid });
    }
}

internal static class AdminUserErrors
{
    public static AppServiceException Conflict() => new(409, "Tài khoản đã tồn tại", "Không thể tạo tài khoản trùng.");
    public static AppServiceException Unavailable() => new(503, "Không thể tạo tài khoản", "Dịch vụ tạo tài khoản tạm thời không khả dụng.");
    public static AppServiceException InvalidInput() => new(400, "Dữ liệu không hợp lệ", "Thông tin tài khoản không đáp ứng yêu cầu của Firebase.");
}
