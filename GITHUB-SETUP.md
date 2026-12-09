# Harmon 0.15.10 — GitHub release setup

## One-time setup

This ZIP contains source, not a compiled APK. No live repository, release, or signing key is bundled. You must own the repository and signing key. The original GPLv3 license and attribution are retained. Publish corresponding source with each binary release (the workflow tags the matching source). Use an independent public repository, not an upstream fork association.

### Option A — GitHub CLI (computer or phone terminal with git, gh and JDK)

1. Extract the ZIP, open the extracted `Harmon-0.15.10` folder in the terminal. Install Git and GitHub CLI (`gh`) and a JDK if needed. Configure git name/email if your terminal has not been used for commits.
2. `gh auth login` (authorize in your browser; never paste access tokens into chat).
3. Run `bash tools/create-repo.sh Harmon`. It initializes a **new** public repository on your own account and pushes the project, including hidden `.github/workflows` files. It refuses to overwrite an existing repository. The CLI must be able to authenticate and GitHub must permit pushing workflow files. If your account already has a Harmon repo, choose a unique name or manually push the contents to that repo.
4. Run `bash tools/configure-signing.sh YOUR_GITHUB_USERNAME/Harmon`. This creates a permanent PKCS12 signing key outside the repository (or reuses a supplied existing Harmon key whose alias is `harmon` and whose key/store passwords match). It uploads four encrypted Actions secrets. Keep a private offline backup of the key AND password. Never upload either as a repo file. On Windows, the existing `tools/make-release-key.ps1` also creates a key; reuse the original if you already distributed signed Harmon APKs.

### Option B — browser and existing signing key

1. Create a new public repository at https://github.com/new (e.g. `Harmon`). Do not initialize it with an extra README or license if pushing with Git. Push **all extracted files**, including the hidden `.github` directory, with Git or a desktop client. A ZIP file uploaded by itself does not activate GitHub Actions.
2. Repository > Settings > Secrets and variables > Actions > New repository secret. Configure:

| Secret | Value |
|---|---|
| `HARMON_KEYSTORE_BASE64` | Base64 contents of the permanent `.jks`/PKCS12 file, one line |
| `HARMON_KEYSTORE_PASSWORD` | Store password |
| `HARMON_KEY_ALIAS` | Key alias (`harmon` for the supplied scripts) |
| `HARMON_KEY_PASSWORD` | Private-key password (same as store for PKCS12) |

Do not expose them in issues, logs, screenshots or public files. GitHub's secret size limit applies. The workflow intentionally refuses publishing with missing signing credentials. Restrict write access to the repository; protect your main branch and workflow from untrusted contributors.

## First release

Open Actions > **Publish signed Harmon update** > Run workflow on the default branch. It reads the source version (0.15.13, versionCode 33), requests JDK 21 and SDK platform 37, executes Android unit tests and builds the signed web release. It checks the resulting package ID, version, min SDK and signing certificate, writes `android.json` with the APK SHA-256, uploads a draft, then publishes it as the latest release. SDK 37 and the project's original dependencies must be available; if unavailable, the build fails and nothing is published. Android compilation and live GitHub publishing were not verified in the preparation environment.

In Releases, download `Harmon-0.15.10.apk`, not the automatic source ZIP. GitHub Releases uses an ordinary latest release (even though the app is marked beta in its metadata), since `/releases/latest/download/android.json` must resolve. The repository name and owner are automatically embedded when the workflow builds, so do not manually edit a server address. Keep the repository public for anonymous update access. Do not rename/delete it after distribution without planning a migration.

If a previous install was signed with a different (e.g. temporary debug) key, Android refuses the in-place update. Use the original signing key if available; otherwise back up user data first and reinstall the signed release. Uninstalling normally deletes local app data. The new release retains the app ID `com.gaganatha.harmon`.

## Future releases

1. Update source and increment `versionCode` and `versionName` in `app/build.gradle.kts` (e.g. 34 and 0.15.14).
2. Add the matching version and notes at the top of `app/src/main/assets/changelog.json`. Commit and push the changes to the default branch.
3. Run the same workflow. It refuses duplicate releases, lower/equal version codes and changed signing certificates. If a failed attempt leaves a draft, inspect it and remove the draft manually before retrying; do not delete an already distributed release/tag or reuse its version.
4. The app checks for updates when opened and about every five minutes while active, and schedules a background check approximately every 15 minutes (Android can defer it). Settings > Updates offers manual checking and an automatic update switch. If auto is enabled, updates download on unmetered networks and attempt installation while not playing. Android may still ask the user to authorize unknown-app installations or confirm the update; if necessary the app offers a notification and an update action. A normal app cannot guarantee silent installs or exact background timing. The app does not upload music or playlists to GitHub.

## Local verification

`python3 tools/test_release_feed.py` tests feed generation and publication guards with a dummy file. `kotlinc app/src/main/java/com/nimaa/hidara/data/update/HarmonUpdatePolicy.kt tools/UpdatePolicyCheck.kt -include-runtime -d /tmp/harmon-policy.jar && java -jar /tmp/harmon-policy.jar` tests routing. Neither test builds or validates a real APK. Android builds: `bash gradlew :app:testWebDebugUnitTest :app:assembleWebDebug`. Debug builds do not self-update. To create a production build locally, configure your signing key in `keystore.properties` (ignored by git) and run `bash gradlew -PharmonUpdateRepo=OWNER/REPO -PharmonPublish=true :app:assembleWebRelease`.
