#requires -Version 5.1
<# One paid planner request to the running local backend. No key is read or printed by this script. #>
[CmdletBinding()]
param([string]$RegionId = 'ha_noi')
$ErrorActionPreference = 'Stop'
$base = 'http://127.0.0.1:5118/api'
$payload = @{ regionId = $RegionId; days = 2; people = 2; budget = 2500000; pace = 'balanced'; interests = @() }
$plan = Invoke-RestMethod -Method Post -Uri "$base/planner/generate" -Body ($payload | ConvertTo-Json -Compress) -ContentType 'application/json' -TimeoutSec 40
$stops = @($plan.stops)
if ($stops.Count -lt 1 -or $stops.Count -gt 8) { throw 'Unexpected stop count.' }
$seen = @{}
$lastSlot = -1
foreach ($stop in $stops) {
    if ($stop.day -notin @(0, 1) -or $stop.time -cnotmatch '^(?:[01][0-9]|2[0-3]):[0-5][0-9]$') { throw 'Invalid stop day/time.' }
    $slot = ([int]$stop.day * 1440) + ([int]$stop.time.Substring(0,2) * 60) + [int]$stop.time.Substring(3,2)
    if ($slot -le $lastSlot) { throw 'Invalid stop order.' }
    $lastSlot = $slot
    $place = $stop.place
    if (!$place.id -or $seen.ContainsKey($place.id)) { throw 'Missing or duplicate place ID.' }
    $seen[$place.id] = $true
    $canonical = Invoke-RestMethod -Uri "$base/places/$([Uri]::EscapeDataString($place.id))" -TimeoutSec 10
    if ($canonical.regionId -cne $RegionId) { throw 'Stop outside selected region.' }
    foreach ($field in @('id','name','description','category','regionId','sourceUrl','verifiedOn','latitude','longitude')) {
        if ($place.$field -cne $canonical.$field) { throw "Non-canonical $field." }
    }
}
Write-Output "Live planner smoke passed: $($stops.Count) catalog stops. No trip saved."
