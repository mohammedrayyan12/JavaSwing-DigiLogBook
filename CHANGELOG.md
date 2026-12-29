# Changelog

All notable changes to **DigiLogBook** are documented in this file.

## [2.2.0] - Self-Updating App, Natural Sorting & UI Polish

### Added
- Version indicator in the home screen footer alongside **Check for updates ?** and **CHANGELOG**.
- Cached GitHub release update checks (1-hour TTL) to reduce API rate-limit usage.
- OS-aware update asset checks (Windows `.exe` with `.jar` fallback prompt; Linux `.jar`) and file-not-found error handling.
- Platform-specific exit, replace, and relaunch scripts for Windows and Linux.
- Action listeners on input fields for better form responsiveness.

### Fixed
- Natural/numeric sorting for mixed or numeric values (such as semesters so 2 sorts before 11 instead of lexicographical 11 before 2).
- Exception handling during failed cloud sync operations.


### Changed
- Restyled the home screen with a slate-navy/paper palette and faint ruled notebook background.
- Extracted the settings button `ActionListener` into a dedicated class.

---

## [2.1.0] - Inline Option Editing, Subject-Department Tags & Cloud Sync Improvements

### Added
- **Inline Option Editing:** Added an Edit button inside category dialogs in Settings so existing option values can be updated in place.
- **Subject-Department Mapping (`{ }`):** Support tagging subjects with department codes (e.g., `Subject Name {CS, AI}`) for client-side filtering.
- **Cloud-to-App Config Refresh:** Added a Refresh button in Settings to pull `configuration_options` changes from the cloud into the local app, plus automatic config sync during database validation when entries already exist.
- **Repository Docs:** Added `CONTRIBUTING.md`, pull request template, and updated issue templates.

### Fixed
- **Auto-Delete Thread Safety:** Moved scheduled auto-delete tasks off the Swing Event Dispatch Thread (EDT) with guarded date checks and `AtomicBoolean` execution tracking to prevent UI freezes and duplicate runs.
- **Settings Persistence:** Ensured pending additions and deletions (`itemsToAdd` / `itemsToDelete`) are always synced on Save and Close, even if an item's previous value was already queued.

### Changed
- **Modular Codebase:** Extracted `Cloud.java`, `OptionsManager.java`, `ConfigLoader.java`, and export utilities out of `Utils.java` into dedicated files.
- **Edge Function & DB Setup:** Added `fetch-all-config` to `server-api`, updated `setup-db` to return row counts for `configuration_options`, and centralized table name constants.
- **Documentation:** Updated `README.md` with v2.1 feature details, project structure, and fixed broken links.

---

## [2.0.0] - Official Production Release (Architectural Migration & Cloud Integration)

### Added
- **Supabase Edge Functions (Deno) API:** Replaced direct JDBC database connections with a lightweight HTTPS `CloudAPI`.
- **Atomic Sync Engine:** Local-is-truth SQLite synchronization with a delimiter-based pending sync queue in `config.properties`.
- **Startup Config Mirroring:** Mirrors cloud configurations to local SQLite so dropdowns and filters stay current.
- **Transaction Safety:** PostgreSQL RPC functions for atomic updates.

### Changed
- **Data Management Evolution:** Moved from v1.x CSV/flat-file storage (`optionsData.csv`) and local-first SQLite to a unified relational/JSON schema (`sessions` + `configuration_options`).
- **Security & Footprint:** Removed hardcoded DB credentials in favor of API key authentication and trimmed `build.gradle` dependencies.

### Dependencies
- **Added:** `com.google.code.gson` (JSON serialization).
- **Kept:** `org.xerial:sqlite-jdbc` (local DB), `org.apache.pdfbox` (PDF export).
- **Removed:** `mysql-connector-j`, `org.postgresql:postgresql`.

---

## [1.0.0] - Initial Release

### Added
- Java Swing desktop UI with Nimbus Look & Feel, custom calendar picker, and expandable session groups.
- Bulk CSV import with validation and preview before database commit.
- Selective CSV and PDF export (two-tier headers and bordered tables).
- Local configuration via `~/.DigiLogBook/config.properties` and flat-file/CSV-based options (`optionsData.csv`).
- Scheduled auto-save and auto-delete background tasks (with `testing.skip.delete` flag).