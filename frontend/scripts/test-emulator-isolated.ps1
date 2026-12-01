#requires -Version 5.1
<# Run from any directory with the Android SDK/JDK configured and one disposable emulator connected.
   Uses an isolated, seeded LocalDB database. No Firebase writes or Gemini calls unless opted in.
   Refuses to reuse another process on the Android debug API port. #>
[CmdletBinding()]
param([switch]$LiveFirebaseUi, [switch]$LivePlanner, [switch]$PlannerOnly, [switch]$LiveAvatar)
# Avatar is an additional, external media write, never implied by the live Firebase suite.
if ($LiveAvatar -and (-not $LiveFirebaseUi -or $PlannerOnly)) { throw '-LiveAvatar requires -LiveFirebaseUi and a connected test run.' }
if ($PlannerOnly -and (-not $LivePlanner -or $LiveFirebaseUi)) { throw '-PlannerOnly requires -LivePlanner without -LiveFirebaseUi.' }
$ErrorActionPreference = 'Stop'
$frontend = Split-Path -Parent $PSScriptRoot
$backend = Join-Path (Split-Path -Parent $frontend) 'backend'
$dotnet = (Get-Command dotnet.exe).Source
$localDb = (Get-Command SqlLocalDB.exe).Source
$instance = 'TMAndroid_' + [Guid]::NewGuid().ToString('N')
$work = Join-Path ([IO.Path]::GetTempPath()) $instance
$proj = Join-Path $work 'TravelMate.Api'
$conn = "Server=(localdb)\$instance;Database=$instance;Integrated Security=True;TrustServerCertificate=True;Pooling=False"
$api = $null
$ownsInstance = $false
$settings = @{
    ConnectionStrings__TravelMate = $conn; Firebase__ProjectId = 'travelmate-5e48c'; Firebase__AllowDevAuth = 'false'
    DOTNET_SYSTEM_NET_DISABLEIPV6 = '1'; DOTNET_ENVIRONMENT = 'Production'; ASPNETCORE_ENVIRONMENT = 'Production'
    ASPNETCORE_HTTPS_PORT = $null; Logging__LogLevel__Default = 'Warning'
    ASPNETCORE_URLS = 'http://127.0.0.1:5118'; GOOGLE_APPLICATION_CREDENTIALS = $null
}
$old = @{}
$oldBase = $env:TRAVELMATE_API_BASE_URL
$oldSerial = $env:ANDROID_SERIAL
$avatarPreflightPassed = $false
$testsPassed = $false
if ($LiveAvatar) {
    $avatarRun = [Guid]::NewGuid().ToString('N')
    $settings.Cloudinary__CloudName = 'kcjavcwx'
    $settings.Cloudinary__FolderPrefix = "tm-avatar-$avatarRun"
    # The temporary app loads existing app User Secrets, if configured, only for this opt-in.
    # Neither the shell script nor the test reads or prints credentials.
    $settings.DOTNET_ENVIRONMENT = 'Development'
    $settings.ASPNETCORE_ENVIRONMENT = 'Development'
    $adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
    $devices = @(& $adb devices | Where-Object { $_ -match '^\S+\s+(device|offline|unauthorized)\s*$' })
    if ($LASTEXITCODE -ne 0 -or $devices.Count -ne 1 -or $devices[0] -notmatch '^emulator-5554\s+device\s*$') {
        throw '-LiveAvatar requires emulator-5554 to be the only attached device and online.'
    }
    $packages = @(& $adb -s emulator-5554 shell pm list packages -u com.example.travelmate)
    if ($LASTEXITCODE -ne 0 -or ($packages -match '^package:com\.example\.travelmate(?:\.test)?\s*$')) {
        throw '-LiveAvatar requires a disposable emulator without existing TravelMate packages or retained app data. Nothing was cleared.'
    }
}
try {
    if (Get-NetTCPConnection -LocalPort 5118 -State Listen -ErrorAction SilentlyContinue) { throw 'Port 5118 is in use; stop the existing API before testing.' }
    $null = New-Item -ItemType Directory -Path $proj
    Get-ChildItem -LiteralPath (Join-Path $backend 'src\TravelMate.Api') | Where-Object {
        ($_.PSIsContainer -and $_.Name -notin @('bin','obj','Properties')) -or $_.Extension -in @('.cs','.csproj')
    } | Copy-Item -Destination $proj -Recurse
    if ($LiveAvatar) {
        # Add the host-only cleanup command and a run marker ONLY to this disposable copy.
        Copy-Item (Join-Path $PSScriptRoot 'LiveAvatarCloudinary.cs') -Destination $proj
        $program = Join-Path $proj 'Program.cs'
        $source = [IO.File]::ReadAllText($program)
        $entry = 'var builder = WebApplication.CreateBuilder(args);'
        if (!$source.Contains($entry)) { throw 'Cannot install the disposable avatar preflight.' }
        $map = 'app.MapControllers();'
        if (!$source.Contains($map)) { throw 'Cannot install the disposable avatar run marker.' }
        $source = $source.Replace($entry, "$entry`nif (await LiveAvatarCloudinary.TryRunAsync(args, builder.Configuration)) return;")
        [IO.File]::WriteAllText($program, $source.Replace($map, "$map`napp.MapGet(`"/smoke/avatar-run`", () => `"$avatarRun`");"))
        if (-not $LivePlanner) { $settings.Gemini__ApiKey = ' ' }
        $settings.OpenWeather__ApiKey = ' '
    }
    foreach ($key in $settings.Keys) {
        $old[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process')
    }
    & $localDb create $instance -s | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not create disposable LocalDB instance.' }
    $ownsInstance = $true
    Push-Location $backend
    try {
        & $dotnet tool restore | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'dotnet tool restore failed.' }
        & $dotnet build $proj -c Debug --nologo --verbosity quiet
        if ($LASTEXITCODE -ne 0) { throw 'API build failed.' }
        & $dotnet ef database update --project $proj --no-build --connection $conn | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Disposable database migration failed.' }
    } finally { Pop-Location }
    $import = & (Join-Path $backend 'scripts\import-places.ps1') -ConnectionString $conn
    if ($import.Inserted -le 0) { throw 'Disposable catalog was not populated.' }
    if ($LivePlanner) {
        # Only the API child needs to load the backend .NET User Secrets for the opt-in Gemini smoke.
        $env:DOTNET_ENVIRONMENT = $env:ASPNETCORE_ENVIRONMENT = 'Development'
    }
    $dll = Join-Path $proj 'bin\Debug\net10.0\TravelMate.Api.dll'
    if ($LiveAvatar) {
        Push-Location $proj
        try {
            & $dotnet $dll avatar-preflight
            if ($LASTEXITCODE -ne 0) { throw 'Avatar preflight failed; no live account or media was written.' }
            $avatarPreflightPassed = $true
        } finally { Pop-Location }
    }
    $api = Start-Process -FilePath $dotnet -ArgumentList ('"' + $dll + '" --urls http://127.0.0.1:5118') -WorkingDirectory $proj -RedirectStandardOutput (Join-Path $work 'api.out') -RedirectStandardError (Join-Path $work 'api.err') -WindowStyle Hidden -PassThru
    $ready = $false
    $until = [DateTime]::UtcNow.AddSeconds(35)
    while ([DateTime]::UtcNow -lt $until -and -not $api.HasExited) {
        try {
            $regions = Invoke-RestMethod -Uri 'http://127.0.0.1:5118/api/places/regions' -TimeoutSec 2
            if (@($regions).Count -gt 0) { $ready = $true; break }
        } catch { Start-Sleep -Milliseconds 200 }
    }
    if (-not $ready) { throw 'Disposable API unavailable.' }
    if ($LivePlanner) { & (Join-Path $backend 'scripts\smoke-planner.ps1') }
    if ($PlannerOnly) { return }
    foreach ($key in $old.Keys) { [Environment]::SetEnvironmentVariable($key, $old[$key], 'Process') }
    $env:TRAVELMATE_API_BASE_URL = 'http://10.0.2.2:5118'
    $extraArgs = @()
    if ($LiveFirebaseUi) { $extraArgs += '-Pandroid.testInstrumentationRunnerArguments.travelmateLiveSmoke=true' }
    if ($LiveAvatar) {
        $env:ANDROID_SERIAL = 'emulator-5554'
        $extraArgs += "-Pandroid.testInstrumentationRunnerArguments.travelmateAvatarRun=$avatarRun"
    }
    Push-Location $frontend
    try {
        .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest --console=plain @extraArgs
        if ($LASTEXITCODE -ne 0) { throw 'Android build, lint, or tests failed. See app/build/reports.' }
        $testsPassed = $true
    } finally { Pop-Location }
} finally {
    # Stop the only writer before enumerating the run prefix, even if upload succeeded but PUT/UI failed.
    if ($api -and -not $api.HasExited) { Stop-Process -Id $api.Id; $api.WaitForExit() }
    $avatarCleanupFailed = $false
    if ($avatarPreflightPassed) {
        foreach ($key in $settings.Keys) { [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process') }
        Push-Location $proj
        try {
            $mode = if ($testsPassed) { 'avatar-cleanup-expect-one' } else { 'avatar-cleanup' }
            & $dotnet $dll $mode
            $avatarCleanupFailed = $LASTEXITCODE -ne 0
        } catch { $avatarCleanupFailed = $true } finally { Pop-Location }
    }
    $env:ANDROID_SERIAL = $oldSerial
    foreach ($key in $old.Keys) { [Environment]::SetEnvironmentVariable($key, $old[$key], 'Process') }
    $env:TRAVELMATE_API_BASE_URL = $oldBase
    if ($ownsInstance) {
        try {
            Add-Type -AssemblyName System.Data
            $sql = [Data.SqlClient.SqlConnection]::new("Server=(localdb)\$instance;Database=master;Integrated Security=True;TrustServerCertificate=True;Pooling=False")
            try {
                $sql.Open()
                $cmd = $sql.CreateCommand()
                $cmd.CommandText = "IF DB_ID(N'$instance') IS NOT NULL BEGIN ALTER DATABASE [$instance] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$instance]; END;"
                $null = $cmd.ExecuteNonQuery()
            } finally { $sql.Dispose() }
        } finally {
            & $localDb stop $instance -k | Out-Null
            & $localDb delete $instance | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'Could not remove disposable LocalDB instance.' }
        }
    }
    if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
    if ($avatarCleanupFailed) { throw "Exact avatar cleanup/count unconfirmed for tm-avatar-$avatarRun in kcjavcwx; investigate this run prefix only." }
}
