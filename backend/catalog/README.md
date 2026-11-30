# TravelMate Places Catalog (Wave 1) & Import Tooling

Curated, verified travel catalog dataset and idempotent SQL Server import tooling for `dbo.Places`.

## Files

- `backend/catalog/places.json` — Wave 1 verified place dataset (`schemaVersion: 1`, 32 places across 3 Vietnamese cities).
- `backend/scripts/validate-catalog.ps1` — Offline validator for schema shape, column length bounds, region bounding boxes, HTTPS source URLs, and Wikimedia Commons attribution/license rules.
- `backend/scripts/import-places.ps1` — Parameterized, idempotent, single-transaction SQL Server importer (`dbo.Places`).
- `backend/scripts/smoke-places-catalog.ps1` — End-to-end smoke check using a disposable SQL Server LocalDB instance and an isolated temporary `TravelMate.Api` process.

## Wave 1 Dataset Coverage

`backend/catalog/places.json` currently includes **32 verified places** across 3 cities (`countryCode: "VN"`):

| Region ID (`regionId`) | Display Name (`regionName`) | Count | Categories Covered |
|---|---|---:|---|
| `ha_noi` | Hà Nội | 10 | `nature` (3), `culture` (5), `food` (2) |
| `da_nang` | Đà Nẵng | 11 | `beach` (2), `nature` (3), `culture` (3), `food` (3) |
| `can_tho` | Cần Thơ | 11 | `nature` (3), `culture` (5), `food` (3) |

Allowed `category` values align with the API and Android client: `beach`, `nature`, `food`, `culture`.

## Schema & Sourcing Rules

Each entry in `places[]` matches `TravelMate.Api.Entities.Place` and `TravelMateDbContext`:

- **Required text & bounds:**
  - `id` (`nvarchar(120)`, PK): lowercase `snake_case` (`^[a-z0-9]+(?:_[a-z0-9]+)*$`).
  - `name` (`nvarchar(200)`), `description` (`nvarchar(4000)`).
  - `category` (`nvarchar(64)`): one of `beach`, `nature`, `food`, `culture`.
  - `regionId` (`nvarchar(100)`), `regionName` (`nvarchar(200)`), `countryCode` (`nvarchar(8)`, `"VN"`).
- **Verified coordinates & provenance:**
  - `latitude`, `longitude` (`float`): real coordinates sourced from Wikipedia (`oldid` revisions), Wikivoyage (`oldid` revisions), or OpenStreetMap (`node`/`way` URLs), checked against Wave 1 city bounding boxes.
  - `sourceUrl` (`nvarchar(500)`): canonical HTTPS provenance URL.
  - `verifiedOn` (`date`): ISO `yyyy-MM-dd` verification date (not in the future).
- **Verified open-licensed images or `null`:**
  - Either all 4 image fields (`imageUrl`, `imageSourceUrl`, `imageCredit`, `imageLicense`) are populated, or all 4 are `null`.
  - Non-null `imageUrl` must be an HTTPS `upload.wikimedia.org/wikipedia/commons/...` image <= 10 MB (matching Android `TripImages.MAX_UPLOAD_BYTES`) paired with its matching `https://commons.wikimedia.org/wiki/File:...` page in `imageSourceUrl`.
  - Allowed `imageLicense` values: `CC BY <ver>`, `CC BY-SA <ver>`, `CC0`, or `Public domain`.

## Usage Workflow

Run all commands from the repository root (`powershell` 5.1+ or `pwsh`).

### 1. Ensure database schema is migrated

```powershell
cd backend
dotnet tool restore
dotnet tool run dotnet-ef database update --project src/TravelMate.Api
cd ..
```

### 2. Validate the catalog offline

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/validate-catalog.ps1
```

Optional `-PassThru` returns the parsed place objects after validation.

### 3. Import into SQL Server (idempotent & transactional)

Preview planned inserts/updates without committing (`-DryRun` rolls back the transaction):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/import-places.ps1 -DryRun
```

Apply changes to the default LocalDB target (`$env:ConnectionStrings__TravelMate` if set, otherwise `Server=(localdb)\MSSQLLocalDB;Database=TravelMateDb;Integrated Security=True;TrustServerCertificate=True`):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/import-places.ps1
```

Target a custom connection string or prune rows not present in `places.json` (`-PruneMissing`):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/import-places.ps1 `
  -ConnectionString "Server=(localdb)\MSSQLLocalDB;Database=TravelMateDb;Integrated Security=True;TrustServerCertificate=True" `
  -PruneMissing
```

#### Importer Guarantees

- **Pre-flight validation:** Runs `validate-catalog.ps1` before opening a database transaction.
- **Single-transaction atomicity:** All `SELECT`, `INSERT`, `UPDATE`, and optional `DELETE` (`-PruneMissing`) statements execute inside one `SqlTransaction`; any schema/constraint/parameter error rolls back the entire batch.
- **Idempotency:** Compares incoming rows against existing `dbo.Places` values (including exact binary comparison on `nvarchar` columns so Vietnamese accent/case drift is detected regardless of SQL collation) so repeated runs report `0 inserted, 0 updated, <N> unchanged, 0 pruned` when no data changed.
- **Search normalization parity:** Computes `NormalizedName`, `NormalizedRegionName`, and `NormalizedDescription` using the exact `FormD` diacritic-stripping and Vietnamese `Đ`/`đ` -> `d` mapping as `PlaceSearchText.Normalize` in `backend/src/TravelMate.Api/Entities/Place.cs`.
- **Dynamic schema inspection:** Reads `INFORMATION_SCHEMA.COLUMNS` and `sys.columns` to adapt to nullable/defaulted/computed columns and fail fast if an unmapped `NOT NULL` column without a default exists.

### 4. Disposable LocalDB Smoke Test

Runs validation, EF Core migrations, dry-run rollback, initial import, idempotent re-import, drift repair, `-PruneMissing`, dynamic schema adaptation probes, mid-batch transaction rollback, and live `/api/places` endpoint assertions against an isolated temporary LocalDB instance and API process (without touching `TravelMateDb`, `(localdb)\MSSQLLocalDB`, or port `5118`):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-places-catalog.ps1
```

## Source & Verification Limitations

- **Unverified venue-specific imagery (`null` image fields):** 7 places (`bun_cha_dac_kim`, `pho_gia_truyen_bat_dan`, `cho_dem`, `my_khanh`, `cho_dem_ninh_kieu`, `banh_xeo_7_toi`, `nem_nuong_thanh_van`) intentionally set all 4 image fields to `null` because no venue-specific Wikimedia Commons file with verifiable attribution and an allowed open license was available (generic dish or city photos were avoided).
- **Coordinate precision across sources:** Landmark records from Wikipedia/Wikivoyage use their cited point coordinates, while OpenStreetMap `way` areas (`non_nuoc`, `con_son`, `my_khanh`, `banh_xeo_7_toi`) use a representative coordinate within the mapped feature.
- **Provenance snapshot:** All `sourceUrl`, coordinate, and Wikimedia Commons attribution/license fields were verified on `2026-11-29`. Upstream OSM elements or Commons file metadata may change over time.
