#requires -Version 5.1
<# Checks a built APK without echoing any secret. The optional legacy key can be
   provided through OPEN_WEATHER_API_KEY in the audit shell (not the Android build). #>
[CmdletBinding()]
param([string]$Apk)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($Apk)) {
    $Apk = Join-Path $PSScriptRoot '..\app\build\outputs\apk\debug\app-debug.apk'
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$forbidden = @('api.openweathermap.org', 'OPEN_WEATHER_API_KEY')
$key = $env:OPEN_WEATHER_API_KEY
if ([string]::IsNullOrWhiteSpace($key)) {
    $properties = Join-Path $PSScriptRoot '..\local.properties'
    if (Test-Path -LiteralPath $properties) {
        $line = Get-Content -LiteralPath $properties | Where-Object { $_ -match '^\s*OPEN_WEATHER_API_KEY\s*=' } | Select-Object -First 1
        if ($line) { $key = ($line -split '=', 2)[1].Trim() }
    }
}
if (![string]::IsNullOrWhiteSpace($key)) { $forbidden += $key }
else { Write-Warning 'No baseline secret supplied: only the client key name, upstream host, and backend routes will be checked.' }
$routes = @{ '/api/weather/current' = $false; '/api/weather/forecast' = $false }
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
try {
    foreach ($entry in $zip.Entries) {
        $s = $entry.Open()
        $m = [IO.MemoryStream]::new()
        try {
            $s.CopyTo($m)
            $bytes = $m.ToArray()
            $text = [Text.Encoding]::ASCII.GetString($bytes)
            # Compiled Android resource strings can also be UTF-16LE aligned at either offset.
            foreach ($needle in $forbidden) {
                $encoded = [Text.Encoding]::ASCII.GetString([Text.Encoding]::Unicode.GetBytes($needle))
                if ($text.Contains($needle) -or $text.Contains($encoded)) { throw "Forbidden OpenWeather client data in $($entry.FullName)." }
            }
            foreach ($route in @($routes.Keys)) { if ($text.Contains($route)) { $routes[$route] = $true } }
        } finally { $s.Dispose(); $m.Dispose() }
    }
} finally { $zip.Dispose() }
if ($routes.ContainsValue($false)) { throw 'Expected weather proxy route missing.' }
Write-Output ('Weather APK audit passed. SHA256: ' + (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash)
