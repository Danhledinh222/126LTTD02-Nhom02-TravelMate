#requires -Version 5.1
# Extension to validate-catalog.ps1 AFTER the existing published Cloudinary URL checks.
# The immutable review artifact is a source allowlist, not evidence of human approval.
param([Parameter(Mandatory=$true)]$Place)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$dir = Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog\venue-photo-repairs'
$contributor = [string]::Equals($Place.id, 'banh_xeo_7_toi', [StringComparison]::Ordinal)
if ($contributor) {
    $plan = Join-Path $dir 'contributor-manifest.dry-run.json'
    $pinned = '4e3058f6f1cd36b4f534e7b892956442d3ef258f28c5a9d2710fd6cc6d4c639d'
    $original = $Place.PSObject.Properties['imageOriginalUrl']
    if ($null -ne $Place.imageSourceUrl -or ($null -ne $original -and $null -ne $original.Value)) { return $false }
} elseif ($Place.id -ceq 'cho_dem') {
    $plan = Join-Path $dir 'son-tra-manifest.dry-run.json'
    $pinned = '47e600af531e9597c1aaa53ea8e3aa2444f98482e793d5a2acb93d16fbd6c3a9'
} else {
    if ($Place.id -cnotin @('bun_cha_dac_kim','pho_gia_truyen_bat_dan','nem_nuong_thanh_van')) { return $false }
    $plan = Join-Path $dir 'publish-manifest.dry-run.json'
    $pinned = '2627bd5c8a841cef1603f5e1abea0253ecaf75ea6f79cf10f9f5e69e660c4bf6'
}
$info = Get-Item -LiteralPath $plan
if (($info.Attributes -band [IO.FileAttributes]::ReparsePoint) -or $info.Length -gt 16384) { return $false }
$data = [IO.File]::ReadAllBytes($plan)
$h = [Security.Cryptography.SHA256]::Create()
try { $digest = [BitConverter]::ToString($h.ComputeHash($data)).Replace('-','').ToLowerInvariant() } finally { $h.Dispose() }
if ($digest -cne $pinned) { return $false }
$planData = ConvertFrom-Json ([Text.UTF8Encoding]::new($false,$true).GetString($data))
$row = @($planData.assets | Where-Object { [string]::Equals($_.id,$Place.id,[StringComparison]::Ordinal) })
if ($row.Count -ne 1) { return $false }
$a = $row[0]
if (-not $contributor -and (-not [string]::Equals($Place.imageOriginalUrl,$a.originalUrl,[StringComparison]::Ordinal) -or
    -not [string]::Equals($Place.imageSourceUrl,$a.sourceUrl,[StringComparison]::Ordinal))) { return $false }
return ([string]::Equals($Place.imageLicense,$a.license,[StringComparison]::Ordinal) -and
    [string]::Equals($Place.imageCredit,$a.credit,[StringComparison]::Ordinal) -and
    $Place.imageUrl -cmatch ('\Ahttps://res\.cloudinary\.com/kcjavcwx/image/upload/v[1-9][0-9]*/' + [regex]::Escape($a.publicId) + '\.jpg\z'))
