// Compiled only into the temporary API copy by test-emulator-isolated.ps1 -LiveAvatar.
using System.Net;
using System.Text.RegularExpressions;
using CloudinaryDotNet;
using CloudinaryDotNet.Actions;
using Microsoft.EntityFrameworkCore;
using TravelMate.Api.Data;

internal static class LiveAvatarCloudinary
{
    private const string Cloud = "kcjavcwx";
    private const int ImageSize = 160;

    public static async Task<bool> TryRunAsync(string[] args, IConfiguration config)
    {
        if (args.Length != 1 || args[0] is not ("avatar-preflight" or "avatar-cleanup" or "avatar-cleanup-expect-one"))
            return false;

        try
        {
            var root = config["Cloudinary:FolderPrefix"] ?? "";
            if (!Regex.IsMatch(root, @"\Atm-avatar-[0-9a-f]{32}\z") || config["Cloudinary:CloudName"] != Cloud)
                throw new CheckFailed("Cloudinary cloud or disposable avatar namespace is not pinned.");

            var key = config["Cloudinary:ApiKey"]?.Trim();
            var secret = config["Cloudinary:ApiSecret"]?.Trim();
            if (string.IsNullOrWhiteSpace(key) || string.IsNullOrWhiteSpace(secret))
                throw new CheckFailed("Cloudinary is not configured for the disposable API.");

            var cloud = new Cloudinary(new Account(Cloud, key, secret)) { Api = { Secure = true, Timeout = 10_000 } };
            using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(50));
            var ct = deadline.Token;
            var assets = await ListAsync(cloud, root, ct);
            if (args[0] == "avatar-preflight")
            {
                if (assets.Length != 0)
                    throw new CheckFailed("Disposable Cloudinary namespace is not empty; no write attempted.");

                // Validate the exact destroy operation against a guaranteed-absent ID in the empty namespace.
                // This does not upload or remove an asset.
                var probe = await cloud.DestroyAsync(new DeletionParams($"{root}/avatars/preflight/absent") { Invalidate = true });
                if (probe.Error is not null || probe.Result != "not found")
                    throw new CheckFailed("Cloudinary did not confirm that the cleanup probe ID is absent.");
                Console.WriteLine("Live avatar preflight passed: empty isolated Cloudinary namespace, signed destroy probe returned not found.");
                return true;
            }

            if (assets.Length > 0)
            {
                // SQL is the same GUID-scoped disposable LocalDB used by the API. Refuse all deletes unless
                // every result matches the registered avatar test identity and the known fixture dimensions.
                var connection = config.GetConnectionString("TravelMate");
                if (connection is null || !Regex.IsMatch(connection,
                        @"\AServer=\(localdb\)\\(TMAndroid_[0-9a-f]{32});Database=\1;Integrated Security=True;TrustServerCertificate=True;Pooling=False\z"))
                    throw new CheckFailed("Avatar cleanup requires the isolated LocalDB connection.");

                using var db = new TravelMateDbContext(new DbContextOptionsBuilder<TravelMateDbContext>().UseSqlServer(connection).Options);
                var email = $"tm.live.avatar.{root["tm-avatar-".Length..]}@example.com";
                var uid = await db.Users.AsNoTracking().Where(user => user.Email == email).Select(user => user.Uid).SingleOrDefaultAsync(ct);
                if (uid is null || !Regex.IsMatch(uid, @"\A[A-Za-z0-9_-]+\z") || assets.Any(asset =>
                        asset.Width != ImageSize || asset.Height != ImageSize ||
                        !Regex.IsMatch(asset.PublicId ?? "", $@"\A{root}/avatars/{uid}/[A-Za-z0-9_-]+\z")))
                    throw new CheckFailed("Unexpected media in the isolated namespace; no deletion attempted.");

                foreach (var asset in assets)
                {
                    var deleted = await cloud.DestroyAsync(new DeletionParams(asset.PublicId) { Invalidate = true });
                    if (deleted.Error is not null || deleted.Result != "ok")
                        throw new CheckFailed("Cloudinary did not confirm exact asset destruction.");
                }
            }

            // Verify the provider's origin state, not an edge cache that may retain a stale response.
            var remaining = await ListAsync(cloud, root, ct);
            if (remaining.Length != 0)
                throw new CheckFailed("Cloudinary still lists assets after cleanup.");
            Console.WriteLine($"Live avatar cleanup: {assets.Length} exact asset(s) destroyed with CDN invalidation; signed Cloudinary list confirms 0 remain.");
            if (args[0] == "avatar-cleanup-expect-one" && assets.Length != 1)
                throw new CheckFailed("Expected one uploaded asset for the successful test run.");
        }
        catch (CheckFailed e)
        {
            Console.Error.WriteLine(e.Message);
            Environment.ExitCode = 100;
        }
        catch (Exception)
        {
            // SDK/HTTP/database exceptions may contain private configuration or request details.
            Console.Error.WriteLine("Live avatar Cloudinary check failed. Provider or database details withheld.");
            Environment.ExitCode = 100;
        }
        return true;
    }

    private static async Task<Resource[]> ListAsync(Cloudinary cloud, string root, CancellationToken ct)
    {
        var result = await cloud.ListResourcesAsync(new ListResourcesByPrefixParams
        {
            Prefix = $"{root}/", ResourceType = ResourceType.Image, Type = "upload", MaxResults = 10
        }, ct);
        if (result.StatusCode != HttpStatusCode.OK || result.Error is not null || result.Resources is null ||
            !string.IsNullOrEmpty(result.NextCursor))
            throw new CheckFailed("Signed Cloudinary resource listing failed or exceeded the disposable limit.");
        return result.Resources;
    }

    private sealed class CheckFailed(string message) : Exception(message);
}
