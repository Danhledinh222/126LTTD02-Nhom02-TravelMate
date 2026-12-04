# Shared, offline validation for importer, smoke and fixture tests. Keep ASCII for Windows PowerShell 5.1.
function Read-DemoReviewFixture([string]$CatalogDir) {
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $jsonOptions = @{}
    if ((Get-Command ConvertFrom-Json).Parameters.ContainsKey('DateKind')) { $jsonOptions.DateKind = 'String' }
    $fixture = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Join-Path $CatalogDir 'demo\reviews.json'), $utf8)) @jsonOptions
    $catalog = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Join-Path $CatalogDir 'places.json'), $utf8)) @jsonOptions
    $regions = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    foreach ($place in $catalog.places) { $regions.Add($place.id, $place.regionId) }

    if ($fixture.schemaVersion -ne 1 -or $fixture.authors -isnot [array] -or !$fixture.authors.Count -or
        $fixture.places -isnot [array] -or !$fixture.places.Count) { throw 'Invalid demo review dataset.' }
    $authors = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($author in $fixture.authors) {
        if ($author.uid -cnotmatch '\Atm-demo-review-(?<slug>[a-z]+(?:-[a-z]+)*)\z' -or $author.uid.Length -gt 128 -or
            $author.email -cne ($Matches.slug + '@reviews.travelmate.invalid') -or !$authors.Add($author.uid) -or
            [string]::IsNullOrWhiteSpace($author.name) -or $author.name.Trim() -cne $author.name -or
            $author.name.Length -gt 150 -or $author.name -match '[@\p{C}]' -or $author.name -ceq $author.uid) {
            throw 'Invalid or duplicate synthetic author in demo review dataset.'
        }
    }
    $placeIds = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $texts = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($group in $fixture.places) {
        if (!$regions.ContainsKey($group.placeId) -or !$placeIds.Add($group.placeId) -or
            $group.reviews -isnot [array] -or $group.reviews.Count -lt 2) {
            throw "Unknown or duplicate demo venue, or fewer than two reviews: '$($group.placeId)'."
        }
        $owners = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        $ratings = [Collections.Generic.HashSet[int]]::new()
        foreach ($row in $group.reviews) {
            if (!$authors.Contains($row.authorUid) -or !$owners.Add($row.authorUid) -or
                ($row.stars -isnot [int] -and $row.stars -isnot [long]) -or $row.stars -lt 1 -or $row.stars -gt 5 -or
                [string]::IsNullOrWhiteSpace($row.text) -or $row.text.Trim() -cne $row.text -or
                $row.text.Length -gt 2000 -or $row.text -match '[\p{C}@]' -or $row.date -isnot [string]) {
                throw "Invalid review or duplicate author for '$($group.placeId)'."
            }
            $normalized = [regex]::Replace($row.text.Normalize(), '\s+', ' ')
            if (!$texts.Add($normalized)) { throw "Repeated review text for '$($group.placeId)'." }
            $null = $ratings.Add($row.stars)
            $date = [DateTime]::ParseExact($row.date, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
            if ($date -gt [DateTime]::UtcNow.Date) { throw "Future review date for '$($group.placeId)'." }
        }
        if ($ratings.Count -lt 2) { throw "Expected varied ratings for '$($group.placeId)'." }
    }
    if (!$placeIds.SetEquals($regions.Keys)) {
        $missing = ($regions.Keys | Where-Object { !$placeIds.Contains($_) } | Sort-Object) -join ', '
        throw "Every published venue needs demo reviews; missing: $missing."
    }
    [pscustomobject]@{ Fixture = $fixture; Catalog = $catalog; Regions = $regions; ReviewCount = $texts.Count }
}
