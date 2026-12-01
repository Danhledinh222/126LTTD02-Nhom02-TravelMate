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

Pause import jobs for rollout. Apply the latest EF migrations, including `ProtectAdminManagedPlaces`, then deploy the updated API to all admin writers before resuming imports with the new script. Older API versions do not mark content edits, and older importers neither honor that mark nor refuse pruning.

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

Use `-ConnectionString` to target a different database, or `-CatalogPath` to select a different validated JSON file.

#### What happens to existing places?

| Place in SQL | Result on import |
|---|---|
| ID absent from the file | Left alone. Never deleted or hidden. |
| Inserted by this importer, not content-edited by an admin | Updated only when file content differs. Visibility is always preserved. |
| Created or content-edited through the admin API | Skipped, even if the file contains its exact ID. Neither content nor version changes. |
| Already present when `ProtectAdminManagedPlaces` was applied, or inserted directly into SQL with defaults | Protected by default, including old catalog imports. Their prior ownership cannot be established automatically. |

`IsAdminManaged` is a content-write guard, **not** proof of origin. The importer inserts new rows with the flag off. Admin creation and content edits set it on; changing only visibility does not transfer content ownership. For direct SQL maintenance, set the flag on in the same transaction as any content override. Do not bulk clear it based on IDs, prefixes, or current file membership.

**Remove `-PruneMissing` from deployment jobs.** The legacy switch now fails before connecting, including with `-DryRun`. To retire a place, review that individual row and explicitly hide it through the admin interface.

#### Importer Guarantees

- **Pre-flight validation:** Runs `validate-catalog.ps1` before opening a database transaction.
- **Single-transaction atomicity:** Ownership checks, inserts, and eligible updates run inside one `SqlTransaction`; any error rolls back the batch. The ownership decision is made under an update lock so a concurrent admin edit cannot be silently overwritten.
- **Idempotency:** The importer compares eligible file content, including exact binary comparison for Vietnamese accent/case differences. Only changed rows are updated and get a new version. Results report `Inserted`, `Updated`, `Unchanged`, and `SkippedAdminManaged` for the input rows; the legacy `Pruned` counter is always zero.
- **Search normalization parity:** Computes `NormalizedName`, `NormalizedRegionName`, and `NormalizedDescription` using the exact `FormD` diacritic-stripping and Vietnamese `Đ`/`đ` -> `d` mapping as `PlaceSearchText.Normalize` in `backend/src/TravelMate.Api/Entities/Place.cs`.
- **Dynamic schema inspection:** Reads `INFORMATION_SCHEMA.COLUMNS` and `sys.columns` to adapt to nullable/defaulted/computed columns and fail fast if an unmapped `NOT NULL` column without a default exists.

### 4. Disposable LocalDB Smoke Test

Runs EF Core migrations on a populated test table, dry-run rollback, idempotent re-import, file-managed drift repair, prune refusal, schema and rollback checks, and live public/admin API requests. It verifies that both dry-run and committed imports preserve admin-created and admin-edited content on exact ID collisions. The temporary LocalDB instance and API process do not use `TravelMateDb`, `(localdb)\MSSQLLocalDB`, or port `5118`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-places-catalog.ps1
```

## Source & Verification Limitations

- **Unverified venue-specific imagery (`null` image fields):** 7 places (`bun_cha_dac_kim`, `pho_gia_truyen_bat_dan`, `cho_dem`, `my_khanh`, `cho_dem_ninh_kieu`, `banh_xeo_7_toi`, `nem_nuong_thanh_van`) intentionally set all 4 image fields to `null` because no venue-specific Wikimedia Commons file with verifiable attribution and an allowed open license was available (generic dish or city photos were avoided).
- **Coordinate precision across sources:** Landmark records from Wikipedia/Wikivoyage use their cited point coordinates, while OpenStreetMap `way` areas (`non_nuoc`, `con_son`, `my_khanh`, `banh_xeo_7_toi`) use a representative coordinate within the mapped feature.
- **Provenance snapshot:** All `sourceUrl`, coordinate, and Wikimedia Commons attribution/license fields were verified on `2026-11-29`. Upstream OSM elements or Commons file metadata may change over time.
