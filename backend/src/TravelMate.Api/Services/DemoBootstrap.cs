using System.Data;
using System.Data.Common;
using System.Diagnostics;
using System.Net;
using System.Text.RegularExpressions;
using Microsoft.Data.SqlClient;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Diagnostics;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.Extensions.Logging.Abstractions;
using TravelMate.Api.Data;

namespace TravelMate.Api.Services;

/// <summary>Runs guarded local demo initialization before the host starts listening.</summary>
public interface IDemoInitializer
{
    Task InitializeAsync(WebApplication app, CancellationToken token);
}

/// <summary>Local-only startup; absence of the flag leaves normal API hosting unchanged.</summary>
public sealed partial class DemoBootstrap : IDemoInitializer
{
    private const string ProfileTarget = "Server=localhost;Database=TravelMateDemoDb;Integrated Security=True;TrustServerCertificate=True;Pooling=False";

    // Match the raw string: parsing a builder would discard duplicate keys and normalize aliases.
    [GeneratedRegex(@"\AServer=localhost;Database=TMDemo_[0-9a-f]{32};Integrated Security=True;TrustServerCertificate=True;Pooling=False\z")]
    private static partial Regex DisposableTarget();

    [GeneratedRegex(@"\Ahttp://(?<host>localhost|127\.0\.0\.1|\[::1\]):(?<port>[1-9][0-9]{0,4})\z")]
    private static partial Regex LoopbackUrl();

    private DemoBootstrap(string connectionString, string powershell, string placesScript, string reviewsScript, string verifySql)
    {
        ConnectionString = connectionString;
        _database = new SqlConnectionStringBuilder(connectionString).InitialCatalog;
        _verifySql = verifySql;
        _powershell = powershell;
        _placesScript = placesScript;
        _reviewsScript = reviewsScript;
    }

    private readonly string _database;
    private readonly string _verifySql;
    private readonly string _powershell;
    private readonly string _placesScript;
    private readonly string _reviewsScript;
    public string ConnectionString { get; }

    public static DemoBootstrap? Configure(WebApplicationBuilder builder)
    {
        var config = builder.Configuration;
        var rawFlag = config["TravelMateDemo:Enabled"];
        if (string.IsNullOrWhiteSpace(rawFlag)) return null;
        if (!bool.TryParse(rawFlag.Trim(), out var enabled))
            throw new InvalidOperationException("TravelMateDemo:Enabled must be 'true' or 'false'.");
        if (!enabled) return null;

        if (!builder.Environment.IsDevelopment() || config.GetValue<bool>("Firebase:AllowDevAuth"))
            throw new InvalidOperationException("TravelMate Demo requires Development with Firebase:AllowDevAuth disabled.");

        var target = config.GetConnectionString("TravelMate");
        if (target is null || (target != ProfileTarget && !DisposableTarget().IsMatch(target)))
            throw new InvalidOperationException("TravelMate Demo refused the SQL target. Use the exact demo launch profile; do not supply other databases, credentials or attached files.");

        var endpoint = LoopbackUrl().Match(config[WebHostDefaults.ServerUrlsKey] ?? "");
        if (!endpoint.Success || !int.TryParse(endpoint.Groups["port"].Value, out var port) || port > 65535 ||
            config.GetSection("Kestrel:Endpoints").Exists() ||
            !string.IsNullOrEmpty(config["HTTP_PORTS"]) || !string.IsNullOrEmpty(config["HTTPS_PORTS"]) ||
            !string.IsNullOrEmpty(config["ASPNETCORE_HTTP_PORTS"]) || !string.IsNullOrEmpty(config["ASPNETCORE_HTTPS_PORTS"]) ||
            !string.IsNullOrEmpty(config["ASPNETCORE_HTTPS_PORT"]))
            throw new InvalidOperationException("TravelMate Demo requires one explicit loopback HTTP URL and no additional Kestrel endpoints or port bindings.");

        if (!OperatingSystem.IsWindows())
            throw new PlatformNotSupportedException("TravelMate Demo requires Windows with a local default SQL Server instance and Windows PowerShell 5.1.");

        var scripts = Path.GetFullPath(Path.Combine(builder.Environment.ContentRootPath, "..", "..", "scripts"));
        var places = Path.Combine(scripts, "import-places.ps1");
        var reviews = Path.Combine(scripts, "import-demo-reviews.ps1");
        var powershell = Path.Combine(Environment.SystemDirectory, "WindowsPowerShell", "v1.0", "powershell.exe");
        var verifyFile = Path.Combine(scripts, "confirm-local-sql-target.sql");
        if (!File.Exists(places) || !File.Exists(reviews) || !File.Exists(powershell) ||
            !File.Exists(verifyFile) || !File.Exists(Path.Combine(scripts, "Confirm-LocalSqlTarget.ps1")))
            throw new InvalidOperationException("TravelMate Demo requires Windows PowerShell 5.1 and the complete backend scripts directory. Run the API project from the backend source checkout.");

        // Pin the socket, not just the setting: do not load endpoints added by appsettings reload.
        var host = endpoint.Groups["host"].Value;
        builder.WebHost.PreferHostingUrls(false).ConfigureKestrel(options =>
        {
            options.Configure(new ConfigurationBuilder().Build(), reloadOnChange: false);
            if (host == "localhost") options.ListenLocalhost(port);
            else options.Listen(host == "[::1]" ? IPAddress.IPv6Loopback : IPAddress.Loopback, port);
        });

        // Defense in depth: mask host Cloudinary settings as well as disabling the write service.
        config.AddInMemoryCollection(new Dictionary<string, string?>
        {
            ["Cloudinary:CloudName"] = "",
            ["Cloudinary:ApiKey"] = "",
            ["Cloudinary:ApiSecret"] = ""
        });
        return new DemoBootstrap(target, powershell, places, reviews, File.ReadAllText(verifyFile));
    }

    public async Task InitializeAsync(WebApplication app, CancellationToken token)
    {
        var logger = app.Logger;
        var timer = Stopwatch.StartNew();
        logger.LogInformation("TravelMate Demo: applying local SQL Server migrations.");
        await using var scope = app.Services.CreateAsyncScope();
        var db = scope.ServiceProvider.GetRequiredService<TravelMateDbContext>();
        // EF may rewrite the connection string (e.g. application name). Compare the configured,
        // pre-provider value, never a builder-normalized or partially matched string.
        var options = RelationalOptionsExtension.Extract(db.GetService<IDbContextOptions>());
        if (!db.Database.IsSqlServer() || options.ConnectionString != ConnectionString)
            throw new InvalidOperationException("TravelMate Demo refused a DbContext different from its validated SQL Server target.");
        await using var migrationDb = new TravelMateDbContext(new DbContextOptionsBuilder<TravelMateDbContext>()
            .UseSqlServer(ConnectionString)
            .AddInterceptors(new LocalSqlGuard(_database, _verifySql, allowMaster: true))
            .UseLoggerFactory(NullLoggerFactory.Instance)
            .EnableSensitiveDataLogging(false)
            .Options);
        try
        {
            await migrationDb.Database.MigrateAsync(token);
        }
        catch (SqlException e)
        {
            // Do not log provider messages, which can include Windows account names and paths.
            throw new InvalidOperationException($"TravelMate Demo SQL Server migration failed (SQL error {e.Number}). Check the local SQL Server and see backend/DEMO-RUN.md.");
        }
        foreach (var script in new[] { _placesScript, _reviewsScript })
        {
            logger.LogInformation("TravelMate Demo: running {Script}.", Path.GetFileName(script));
            await RunImportAsync(_powershell, script, token);
        }
        logger.LogInformation("TravelMate Demo ready in {ElapsedMs} ms. Admin requires a verified Firebase UID matching an active admin in the demo database. Firebase provisioning and Cloudinary writes are disabled.", timer.ElapsedMilliseconds);
    }

    private static bool IsScrubbedEnvKey(string key) =>
        key.StartsWith("ConnectionStrings__", StringComparison.OrdinalIgnoreCase) ||
        key.StartsWith("Cloudinary__", StringComparison.OrdinalIgnoreCase) ||
        key.StartsWith("Firebase__", StringComparison.OrdinalIgnoreCase) ||
        key.StartsWith("OpenWeather__", StringComparison.OrdinalIgnoreCase) ||
        key.StartsWith("Gemini__", StringComparison.OrdinalIgnoreCase) ||
        key.Equals("GOOGLE_APPLICATION_CREDENTIALS", StringComparison.OrdinalIgnoreCase);

    internal void GuardDatabaseConnections(DbContextOptionsBuilder options) =>
        options.AddInterceptors(new LocalSqlGuard(_database, _verifySql, allowMaster: false));

    // A client-side alias can redirect even "localhost". A separate master preflight cannot
    // vouch for subsequent opens: verify each session before giving it to EF. Migrations alone
    // may open master to create the catalog; normal demo API connections must use the demo DB.
    private sealed class LocalSqlGuard(string database, string verifySql, bool allowMaster) : DbConnectionInterceptor
    {
        private SqlCommand CreateCheck(DbConnection connection)
        {
            if (connection is not SqlConnection sql) throw Refused();
            var target = new SqlConnectionStringBuilder(sql.ConnectionString);
            if (target.DataSource != "localhost" || !target.IntegratedSecurity ||
                (target.InitialCatalog != database && !(allowMaster && target.InitialCatalog == "master")))
                throw Refused();
            var command = sql.CreateCommand();
            command.CommandText = verifySql;
            command.Parameters.Add("@database", SqlDbType.NVarChar, 128).Value = target.InitialCatalog;
            command.Parameters.Add("@machine", SqlDbType.NVarChar, 128).Value = Environment.MachineName;
            return command;
        }

        private static InvalidOperationException Refused() => new(
            "TravelMate Demo refused a connection that did not confirm Windows authentication and the expected catalog on the local default SQL Server instance.");

        public override void ConnectionOpened(DbConnection connection, ConnectionEndEventData eventData)
        {
            try
            {
                using var check = CreateCheck(connection);
                if (check.ExecuteScalar() is not 1) throw Refused();
            }
            catch { connection.Close(); throw; }
        }

        public override async Task ConnectionOpenedAsync(DbConnection connection, ConnectionEndEventData eventData, CancellationToken cancellationToken = default)
        {
            try
            {
                await using var check = CreateCheck(connection);
                if (await check.ExecuteScalarAsync(cancellationToken) is not 1) throw Refused();
            }
            catch { await connection.CloseAsync(); throw; }
        }
    }

    private async Task RunImportAsync(string powershell, string script, CancellationToken token)
    {
        var info = new ProcessStartInfo(powershell)
        {
            UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            WorkingDirectory = Path.GetDirectoryName(script)!
        };
        foreach (var key in info.Environment.Keys.Where(IsScrubbedEnvKey).ToList())
            info.Environment.Remove(key);
        foreach (var arg in new[] { "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", script, "-ConnectionString", ConnectionString })
            info.ArgumentList.Add(arg);

        using var child = Process.Start(info) ?? throw new InvalidOperationException("Could not start the demo importer.");
        // Never forward arbitrary SQL/PowerShell diagnostics (which can contain user data), and
        // drain both pipes concurrently so a verbose script cannot deadlock startup.
        var stdout = child.StandardOutput.BaseStream.CopyToAsync(Stream.Null);
        var stderr = child.StandardError.BaseStream.CopyToAsync(Stream.Null);
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(token);
        deadline.CancelAfter(TimeSpan.FromMinutes(2));
        try { await child.WaitForExitAsync(deadline.Token); }
        catch (OperationCanceledException)
        {
            if (!child.HasExited) child.Kill(entireProcessTree: true);
            await child.WaitForExitAsync();
            token.ThrowIfCancellationRequested();
            throw new TimeoutException($"Demo import timed out: {Path.GetFileName(script)}.");
        }
        finally { await Task.WhenAll(stdout, stderr); }

        if (child.ExitCode != 0)
            throw new InvalidOperationException($"TravelMate Demo stopped: {Path.GetFileName(script)} failed (exit {child.ExitCode}). See backend/DEMO-RUN.md.");
    }
}
