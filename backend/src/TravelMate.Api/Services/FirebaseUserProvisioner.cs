using FirebaseAdmin;
using FirebaseAdmin.Auth;
using Google.Apis.Auth.OAuth2;
using TravelMate.Api.Services.Interfaces;

namespace TravelMate.Api.Services;

/// <summary>A named, host-owned Firebase Admin app. ADC discovery only runs on an authorized create.</summary>
public sealed class FirebaseUserProvisioner(
    string? projectId,
    Func<CancellationToken, Task<GoogleCredential>> loadCredential) : IFirebaseUserProvisioner, IDisposable
{
    private readonly SemaphoreSlim initialization = new(1);
    private FirebaseApp? app;

    private async Task<FirebaseAuth> GetAuthAsync(CancellationToken token)
    {
        // Never fall back to an ambient project, a DevAuth identity, or an emulator endpoint.
        if (projectId is null || !string.IsNullOrEmpty(Environment.GetEnvironmentVariable("FIREBASE_AUTH_EMULATOR_HOST")))
            throw AdminUserErrors.Unavailable();

        await initialization.WaitAsync(token);
        try
        {
            if (app is null)
            {
                var credential = await loadCredential(token);
                app = FirebaseApp.Create(new AppOptions { ProjectId = projectId, Credential = credential },
                    $"travelmate-provision-{Guid.NewGuid():N}");
            }
            return FirebaseAuth.GetAuth(app);
        }
        catch (Exception)
        {
            // ADC exceptions may include local paths or credentials. No Firebase write has started.
            throw AdminUserErrors.Unavailable();
        }
        finally { initialization.Release(); }
    }

    public async Task CreateAsync(UserRecordArgs args, CancellationToken cancellationToken)
    {
        var auth = await GetAuthAsync(cancellationToken);
        try
        {
            var created = await auth.CreateUserAsync(args, cancellationToken);
            if (created.Uid != args.Uid)
                throw new InvalidOperationException("Firebase did not confirm the requested UID.");
        }
        catch (FirebaseAuthException ex) when (
            ex.AuthErrorCode is AuthErrorCode.EmailAlreadyExists or AuthErrorCode.UidAlreadyExists ||
            ex.ErrorCode == ErrorCode.AlreadyExists)
        {
            throw AdminUserErrors.Conflict();
        }
        catch (FirebaseAuthException ex) when (ex.ErrorCode == ErrorCode.InvalidArgument && ex.AuthErrorCode is null)
        {
            throw AdminUserErrors.InvalidInput();
        }
        // CreateUserAsync also performs a lookup after the write. Even permission/network errors
        // here need reconciliation; an unsuccessful SDK call is NOT proof that nothing was created.
    }

    public async Task DeleteCreatedAsync(string uid, CancellationToken cancellationToken)
    {
        var auth = await GetAuthAsync(cancellationToken);
        try { await auth.DeleteUserAsync(uid, cancellationToken); }
        catch (FirebaseAuthException ex) when (ex.AuthErrorCode == AuthErrorCode.UserNotFound)
        {
            // Already absent, including a successful deletion whose first response was lost.
        }
    }

    public void Dispose()
    {
        app?.Delete();
        initialization.Dispose();
    }
}
