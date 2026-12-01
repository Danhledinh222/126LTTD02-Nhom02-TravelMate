#requires -Version 5.1
# Offline regression for the parser shared by the live Admin and disposable catalog smokes.
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$parser = Join-Path $PSScriptRoot 'ConvertFrom-SmokeApiJson.ps1'
# Trailing zeros, the smallest tick, and a UTC offset catch accidental DateTime formatting.
$versions = @('2026-01-02T03:04:05.1234000Z', '2026-01-02T03:04:05.0000001Z', '2026-01-02T03:04:05.0000000+07:00')
foreach ($version in $versions) {
    $response = & $parser ('{"label":"a quoted \"version\"","isHidden":false,"version":"' + $version + '"}')
    if ($response.version -isnot [string] -or $response.version -cne $version -or $response.isHidden -isnot [bool]) {
        throw 'The parsed place response did not preserve its JSON types and exact version.'
    }
    $body = @{ version = $response.version } | ConvertTo-Json -Compress
    if ($body -cne ('{"version":"' + $version + '"}')) { throw 'The write request changed the opaque version.' }
}
Write-Host "PASS: $($versions.Count) exact version read/write round trips on PowerShell $($PSVersionTable.PSVersion)."
