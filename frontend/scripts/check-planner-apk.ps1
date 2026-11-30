#requires -Version 5.1
<# Checks a built APK without echoing any secret. Verifies Gemini credentials/hosts are absent
   and the backend planner proxy route is compiled in. #>
[CmdletBinding()]
param([string]$Apk)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($Apk)) {
    $Apk = Join-Path $PSScriptRoot '..\app\build\outputs\apk\debug\app-debug.apk'
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$forbidden = @('generativelanguage.googleapis.com', 'GEMINI_API_KEY', 'Gemini__ApiKey', 'x-goog-api-key')
$keys = @($env:GEMINI_API_KEY, $env:Gemini__ApiKey)
$properties = Join-Path $PSScriptRoot '..\local.properties'
if (Test-Path -LiteralPath $properties) {
    $keys += Get-Content -LiteralPath $properties | Where-Object { $_ -match '^\s*GEMINI_API_KEY\s*=' } |
        ForEach-Object { ($_ -split '=', 2)[1].Trim() }
}
$forbidden += @($keys | Where-Object { ![string]::IsNullOrWhiteSpace($_) } | Select-Object -Unique)
$requiredRoute = '/api/planner/generate'
$foundRoute = $false
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
try {
    foreach ($entry in $zip.Entries) {
        $s = $entry.Open()
        $m = [IO.MemoryStream]::new()
        try {
            $s.CopyTo($m)
            $bytes = $m.ToArray()
            $text = [Text.Encoding]::ASCII.GetString($bytes)
            foreach ($needle in $forbidden) {
                $encoded = [Text.Encoding]::ASCII.GetString([Text.Encoding]::Unicode.GetBytes($needle))
                if ($text.Contains($needle) -or $text.Contains($encoded)) { throw "Forbidden Gemini client data in $($entry.FullName)." }
            }
            if ($text.Contains($requiredRoute)) { $foundRoute = $true }
        } finally { $s.Dispose(); $m.Dispose() }
    }
} finally { $zip.Dispose() }
if (!$foundRoute) { throw 'Expected planner proxy route /api/planner/generate missing.' }
Write-Output ('Planner APK audit passed. SHA256: ' + (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash)
