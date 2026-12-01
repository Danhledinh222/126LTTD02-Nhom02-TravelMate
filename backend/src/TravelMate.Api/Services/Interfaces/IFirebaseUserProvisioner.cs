using FirebaseAdmin.Auth;

namespace TravelMate.Api.Services.Interfaces;

/// <summary>Create-only; successful return confirms that Firebase created the requested UID.</summary>
public interface IFirebaseUserProvisioner
{
    Task CreateAsync(UserRecordArgs args, CancellationToken cancellationToken);
    Task DeleteCreatedAsync(string uid, CancellationToken cancellationToken);
}
