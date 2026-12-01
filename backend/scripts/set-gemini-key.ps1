#requires -Version 5.1
# Local development only. dotnet User Secrets is outside the repo, not an encrypted vault.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$project = Join-Path $PSScriptRoot '..\src\TravelMate.Api\TravelMate.Api.csproj'
$secret = Read-Host 'New Gemini API key (input hidden)' -AsSecureString
try {
    if ($secret.Length -eq 0) { throw 'Empty key. Nothing was changed.' }
    $credential = [pscredential]::new('unused', $secret)
    # Pass JSON on stdin, never in the command line or shell history.
    @{ 'Gemini:ApiKey' = $credential.GetNetworkCredential().Password } |
        ConvertTo-Json -Compress | dotnet user-secrets set --project $project | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'dotnet user-secrets set failed.' }
    Write-Output 'Backend user secret saved. Restart the Development API to use it.'
} finally {
    $secret.Dispose()
    Remove-Variable credential,secret -ErrorAction SilentlyContinue
}
