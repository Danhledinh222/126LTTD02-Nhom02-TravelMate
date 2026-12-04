#requires -Version 5.1
# Keep this script ASCII for Windows PowerShell 5.1; the JSON fixtures are UTF-8.
function Read-SampleReviews([string]$CatalogDir) {
    Set-StrictMode -Version Latest
    $ErrorActionPreference = 'Stop'
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $jsonOptions = @{}
    if ((Get-Command ConvertFrom-Json).Parameters.ContainsKey('DateKind')) { $jsonOptions.DateKind = 'String' }
    $fixture = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Join-Path $CatalogDir 'sample-reviews.json'), $utf8)) @jsonOptions
    $catalog = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Join-Path $CatalogDir 'places.json'), $utf8)) @jsonOptions
    Assert-SampleReviewDataset $fixture $catalog
    [pscustomobject]@{ Fixture = $fixture; Catalog = $catalog; ReviewCount = 157 }
}

function Assert-SampleReviewDataset($Fixture, $Catalog) {
    Set-StrictMode -Version Latest
    $ErrorActionPreference = 'Stop'
    # Reject any unapproved fields rather than silently ignoring substituted roles or moderation data.
    function Assert-Fields($Row, [string[]]$Names) {
        $actual = @($Row.PSObject.Properties.Name)
        if ($Row -isnot [pscustomobject] -or $actual.Count -ne $Names.Count) { throw 'Unexpected sample review fields.' }
        foreach ($field in $actual) { if ($field -cnotin $Names) { throw "Unapproved sample field '$field'." } }
    }
    Assert-Fields $Fixture @('schemaVersion', 'authors', 'places')
    if (($Fixture.schemaVersion -isnot [int] -and $Fixture.schemaVersion -isnot [long]) -or
        $Fixture.schemaVersion -ne 1 -or $Fixture.authors -isnot [array] -or $Fixture.authors.Count -ne 12 -or
        $Fixture.places -isnot [array] -or $Fixture.places.Count -ne 68 -or
        $Catalog.schemaVersion -cne 1 -or $Catalog.places -isnot [array] -or $Catalog.places.Count -ne 68) {
        throw 'Invalid v1 sample review or canonical place dataset.'
    }

    $regions = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    foreach ($place in $Catalog.places) {
        if ($place.id -isnot [string] -or $place.id.Length -gt 120 -or $place.id -cnotmatch '\A[a-z0-9]+(?:_[a-z0-9]+)*\z' -or
            $place.regionId -isnot [string] -or $place.regionId.Length -gt 100 -or
            $place.regionId -cnotmatch '\A[a-z0-9]+(?:_[a-z0-9]+)*\z' -or $regions.ContainsKey($place.id)) {
            throw 'Invalid or duplicate canonical venue ID or region.'
        }
        $regions.Add($place.id, $place.regionId)
    }

    $label = ' (minh h' + [char]0x1ECD + 'a)'
    $authors = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $lines = [Collections.Generic.List[string]]::new()
    $lines.Add('v1')
    foreach ($author in $Fixture.authors) {
        Assert-Fields $author @('uid', 'email', 'name')
        if ($author.uid -isnot [string] -or $author.uid.Length -gt 128 -or
            $author.uid -cnotmatch '\Atm-demo-review-(?<slug>[a-z]+(?:-[a-z]+)*)\z') {
            throw 'Invalid synthetic sample author UID.'
        }
        if ($author.email -isnot [string] -or $author.email -cne ($Matches.slug + '@reviews.travelmate.invalid') -or
            !$authors.Add($author.uid) -or $author.name -isnot [string] -or $author.name.Length -le $label.Length -or
            $author.name.Length -gt 150 -or $author.name.Trim() -cne $author.name -or $author.name -match '[@\p{C}]' -or
            !$author.name.EndsWith($label, [StringComparison]::Ordinal)) {
            throw 'Invalid, unmarked or duplicate synthetic sample author.'
        }
        $lines.Add((@($author.uid, $author.email, $author.name) -join "`t"))
    }

    $placeIds = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $usedAuthors = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $texts = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($group in $Fixture.places) {
        Assert-Fields $group @('placeId', 'regionId', 'reviews')
        if ($group.placeId -isnot [string] -or !$regions.ContainsKey($group.placeId) -or !$placeIds.Add($group.placeId) -or
            $group.regionId -isnot [string] -or ![string]::Equals($group.regionId, $regions[$group.placeId], [StringComparison]::Ordinal) -or
            $group.reviews -isnot [array] -or $group.reviews.Count -lt 2) {
            throw 'Unknown, misplaced or duplicate sample venue, or fewer than two reviews.'
        }
        $lines.Add((@($group.placeId, $group.regionId) -join "`t"))
        $owners = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        $ratings = [Collections.Generic.HashSet[int]]::new()
        foreach ($row in $group.reviews) {
            Assert-Fields $row @('authorUid', 'stars', 'text', 'date')
            if ($row.authorUid -isnot [string] -or !$authors.Contains($row.authorUid) -or !$owners.Add($row.authorUid) -or
                ($row.stars -isnot [int] -and $row.stars -isnot [long]) -or $row.stars -lt 1 -or $row.stars -gt 5 -or
                $row.text -isnot [string] -or [string]::IsNullOrWhiteSpace($row.text) -or $row.text.Trim() -cne $row.text -or
                $row.text.Length -gt 2000 -or $row.text -match '[\p{C}@]' -or $row.date -isnot [string]) {
                throw "Invalid review or duplicate author for '$($group.placeId)'."
            }
            if (!$texts.Add([regex]::Replace($row.text.Normalize(), '\s+', ' '))) {
                throw "Repeated review text for '$($group.placeId)'."
            }
            $date = [DateTime]::ParseExact($row.date, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
            if ($date -gt [DateTime]::UtcNow.Date) { throw "Future review date for '$($group.placeId)'." }
            $null = $ratings.Add($row.stars)
            $null = $usedAuthors.Add($row.authorUid)
            $lines.Add((@($row.authorUid, $row.stars.ToString([Globalization.CultureInfo]::InvariantCulture), $row.date, $row.text) -join "`t"))
        }
        if ($ratings.Count -lt 2) { throw "Expected varied ratings for '$($group.placeId)'." }
    }
    if (!$placeIds.SetEquals($regions.Keys) -or !$usedAuthors.SetEquals($authors) -or $texts.Count -ne 157) {
        throw 'Expected the full v1 sample review coverage: 68 canonical venues, 12 authors and 157 reviews.'
    }

    # Pin the approved IDs, exact names/emails and review set, not JSON whitespace or checkout line endings.
    # Changing the approved data needs review; do not change this pin to make an alternate fixture pass.
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try { $hash = [BitConverter]::ToString($sha256.ComputeHash([Text.Encoding]::UTF8.GetBytes(($lines -join "`n")))).Replace('-', '') }
    finally { $sha256.Dispose() }
    if ($hash -cne '28C1448C9CC9FCEC6876C7DA26F762334825D901F2B650A4A4C987C4357572BB') {
        throw 'The sample review dataset differs from the approved v1 fixture.'
    }
}
