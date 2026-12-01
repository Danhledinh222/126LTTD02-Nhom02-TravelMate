#requires -Version 5.1
<# Verify that Android calls the Admin API, not the Firebase Admin SDK.
   Firebase Android client config (project ID, client API key, app ID) is expected. #>
[CmdletBinding()]
param([string]$Apk)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($Apk)) {
    $Apk = Join-Path $PSScriptRoot '..\app\build\outputs\apk\debug\app-debug.apk'
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$markers = @('-----BEGIN PRIVATE KEY-----', '-----BEGIN RSA PRIVATE KEY-----',
    'GOOGLE_APPLICATION_CREDENTIALS', 'com/google/firebase/auth/UserRecordArgs',
    'com/google/firebase/GoogleCredentials', 'firebase-adminsdk-', 'oauth2.googleapis.com/token')
$required = @('/api/admin/overview', '/api/admin/users', '/api/admin/places')
$found = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
try {
    foreach ($entry in $zip.Entries) {
        $stream = $entry.Open()
        $buffer = [IO.MemoryStream]::new()
        try {
            $stream.CopyTo($buffer)
            $text = [Text.Encoding]::ASCII.GetString($buffer.ToArray())
            foreach ($marker in $markers) {
                $wide = [Text.Encoding]::ASCII.GetString([Text.Encoding]::Unicode.GetBytes($marker))
                if ($text.Contains($marker) -or $text.Contains($wide)) {
                    throw "Forbidden server-only credential or Admin SDK marker in $($entry.FullName)."
                }
            }
            foreach ($route in $required) {
                if ($text.Contains($route)) { $null = $found.Add($route) }
            }
        } finally { $stream.Dispose(); $buffer.Dispose() }
    }
} finally { $zip.Dispose() }
if ($found.Count -ne $required.Count) { throw 'One or more expected Admin API routes are missing from Android.' }
Write-Output ('Admin APK audit passed. SHA256: ' + (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash)
