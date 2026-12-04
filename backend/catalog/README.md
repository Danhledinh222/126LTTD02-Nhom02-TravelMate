# TravelMate Places Catalog & Import Tooling

The canonical catalog has **68 places and 68 photos across eight regions**. Place data, visit guidance and reference budgets are loaded into SQL Server, not bundled in Android. A normal catalog sync does not seed community reviews or user accounts. Initial setup of the official local database (`import-places.ps1 -InitializeOfficial`) also imports the clearly labeled example reviews from `sample-reviews.json`.

## Source of truth

- `places.json`: place IDs, descriptions, regions, coordinates, verification sources, image URLs and attribution.
- `reference-budgets.json`: estimated ranges in whole VND per person, with a description of included costs. These are not official prices; a zero lower bound does not certify free admission.
- `visit-guidance.json`: suggested visit times and durations, not official opening hours.
- `venue-photo-repairs/`: pinned provenance manifests for specific images, loaded by `backend/scripts/Test-VenuePhotoProvenance.ps1`. Keep the three `*.dry-run.json` files and their `.gitattributes`; the validator checks the exact bytes.

`sourceUrl` and `verifiedOn` describe the place verification. `imageSourceUrl`, `imageCredit` and `imageLicense` describe the photo and its usage terms. CDN delivery URLs are stored in `imageUrl`; they are not licenses or original source links. The contributor-authorized photo for `banh_xeo_7_toi` has no public source URL and retains its specific credit and permission statement. Do not replace a missing or unavailable picture with a different venue's photo.

## Update the local catalog

Run from the repository root. Validate the files without connecting to SQL Server:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/validate-catalog.ps1 -RequireImportReady
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/validate-reference-budgets.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/validate-visit-guidance.ps1
```

Pause imports, confirm the target and back up existing data before applying EF migrations. Deploy the corresponding API to all admin writers before resuming imports. For the normal local profile, the default is `localhost` / `TravelMateDb` with Windows Authentication. The importer accepts only its explicitly guarded connection formats; do not point it at an arbitrary or remote database. Preview on the approved target with `-DryRun` (it connects and rolls back the import transaction), then import only after reviewing the result:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/import-places.ps1 -DryRun
powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/import-places.ps1
```

### Existing data

| Place in SQL | Result on import |
|---|---|
| Exact ID absent from the file | Left alone; never deleted or hidden. |
| Importer-managed and still eligible for seed updates | Changed catalog fields update only when content differs. Visibility is preserved. |
| Created or content-edited through the admin API | Skipped, even on an exact ID match. Existing content and version are preserved. |
| Existing rows with no proven importer ownership | Protected by default. Do not clear `IsAdminManaged` merely because an ID also exists in the file. |

The importer enforces these rules in one transaction, reports inserted, updated, unchanged and skipped records, and rejects `-PruneMissing`. Reference budgets withdrawn by an administrator are not recreated. A normal sync never touches reviews, moderation, accounts, trips, journals or drafts.

`-InitializeOfficial` is separate from ongoing catalog sync: it leaves existing catalog content intact except for one-time backfills of the newly added budget and guidance fields and the seven known legacy venues with entirely empty image fields. It inserts only missing, clearly labeled sample authors and reviews on first setup, and never updates a user or a review. The database records that the sample batch was applied, so rerunning setup does not bring back deleted reviews.
