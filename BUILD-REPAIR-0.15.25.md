# Harmon 0.15.25 — release configuration repair

- Preserves the original dependency versions, with AGP 9.1.1 instead of 9.1.0 (Gradle 9.3.1).
- Explicit compile SDK 37.0 and target SDK 36; installs the actual `platforms;android-37.0` package on the Ubuntu 24.04 runner.
- Fixes the Gradle `publishing` name collision and stale changelog, and updates the release metadata parser for the SDK DSL.
- Release feed tests and the existing signed WebRelease build, application ID and signing continuity checks remain enabled. No app Kotlin, UI or DSP code was changed.
- Validation: Python release tests, TOML/YAML/XML parsing and ZIP integrity. Android compilation was not run here: no installed Android SDK or network access for dependencies. Run GitHub Actions on the new commit; unknown compilation or runtime issues may remain.
