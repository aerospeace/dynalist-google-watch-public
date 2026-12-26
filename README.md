# Dynalist Google Watch

Wear OS app and Android companion for browsing your Dynalist Inbox and adding nested items using watch voice/keyboard input.

## Features

- Lightweight virtualized list with touch and hardware crown scrolling.
- Tap an item to browse its children; use the back arrow or system Back to go up.
- Two-line previews with Dynalist heading sizes and colors. Long-press to read the full text or explicitly confirm deletion of an item and its children.
- Floating **+** adds an item under the current node using Wear remote input.
- Disk/memory cache appears before a network refresh. Refresh keeps the list visible and retains its position.
- Refresh button and persistent error messages, including first-run token setup instructions.
- Cached data remains browsable offline; add/delete requires network confirmation. Repeated save requests are prevented while a save is pending.
- Foreground cache refresh after five minutes; network/battery-constrained background refresh approximately every 15 minutes, subject to Wear OS scheduling.
- Phone-based Authelia OAuth login with authorization code, PKCE, protected-resource discovery,
  refresh tokens, and phone-to-watch access-token sync through the Wear Data Layer.

## Build and install from source

### Requirements

- JDK 17
- Android SDK Platform 35
- Android SDK Build Tools
- Android Studio or the checked-in Gradle wrapper
- An Android phone running API 26 or later
- A paired Wear OS watch or emulator running API 30 or later

Clone the project and open it in Android Studio, or use the Gradle wrapper from a terminal. Set
`sdk.dir` in the untracked `local.properties` file, for example:

```properties
sdk.dir=/path/to/Android/sdk
```

You can alternatively set `ANDROID_HOME` or `ANDROID_SDK_ROOT`.

### Debug build

On macOS/Linux:

```bash
./gradlew :app:assembleDebug :wear:assembleDebug
./gradlew :app:testDebugUnitTest :wear:testDebugUnitTest
./gradlew :app:lintDebug :wear:lintDebug
```

On Windows:

```powershell
.\gradlew.bat :app:assembleDebug :wear:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :wear:testDebugUnitTest
.\gradlew.bat :app:lintDebug :wear:lintDebug
```

The debug APKs are:

- `app/build/outputs/apk/debug/app-debug.apk`
- `wear/build/outputs/apk/debug/wear-debug.apk`

Install the phone APK on the phone and the watch APK on a paired watch:

```bash
adb -s <phone-serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <watch-serial> install -r wear/build/outputs/apk/debug/wear-debug.apk
```

Use `adb devices` to find the phone and watch serial numbers.

### Release build

Both modules support R8 and resource shrinking in release builds. To build unsigned release APKs:

```bash
./gradlew :app:assembleRelease :wear:assembleRelease
```

The output APKs are under `app/build/outputs/apk/release/` and
`wear/build/outputs/apk/release/`.

For distribution or updates, configure the same Android signing identity for both modules using
the Gradle environment variables below, then build the release variants again:

```bash
export ANDROID_SIGNING_STORE_FILE=/absolute/path/to/your-keystore.jks
export ANDROID_SIGNING_PASSWORD='keystore-and-key-password'
export ANDROID_SIGNING_KEY_ALIAS='your-key-alias'
./gradlew :app:assembleRelease :wear:assembleRelease
```

Do not commit the keystore or signing passwords. Keep the signing identity and backups safe: losing
it prevents future APK updates from being recognized as updates to the existing installation.

## Continuous integration and releases

[Android CI and release](.github/workflows/android.yml) runs unit tests, Android lint, and debug
builds for both apps on every branch push and pull request. Test and lint reports are attached to
the workflow run, including when a check fails. The workflow can also be run manually; manual runs
only perform checks. Wear instrumentation tests still require a connected device or emulator and
are not run by this workflow.

When a version tag such as `v2.1.0` is pushed and those checks succeed, the workflow builds non-debuggable release APKs,
verifies their package, version, device target and matching signatures, and creates a GitHub Release
for that tag with these assets:

- `dynalist-phone.apk`
- `dynalist-wear.apk`

Both use version code `100000 + GITHUB_RUN_NUMBER` and the tag's version name.
Before enabling releases, verify that this version code exceeds every previously distributed or
installed version code. If not, increase the fixed offset in the workflow before the first release
and never decrease it. A rerun has the same version code; start a new workflow run for an update.
The workflow assumes `main` is the release branch and refuses to publish a tag that is not on
`main`. Only the publish job can write repository contents. The workflow keeps only the latest APK
artifact, for 7 days; GitHub Releases are not affected.

### Configure release signing

The phone and watch **must use the same key** for Wear Data Layer communication. Reuse the key
that signed any existing installations; changing it requires backing up app data and uninstalling
both apps before installing the new builds. Keep the keystore and its password backed up separately
and securely. The GitHub secret is not a recoverable backup.

1. If no suitable key exists, create a password-protected PKCS12 keystore outside this checkout
   using `keytool -genkeypair` and keep its location private. Do not overwrite an existing key.
   The workflow expects the keystore and key to have the same password.
2. In the intended GitHub repository's Actions secrets, add `APK_KEYSTORE_BASE64` containing the
   base64-encoded keystore and `APK_STORE_PASSWORD` containing its password. Add the repository
   variable `ANDROID_SIGNING_KEY_ALIAS` with the alias of that same key.
3. Confirm the repository's Actions settings permit GitHub Actions to create releases. Push a
   version tag and verify the checks, release and both APKs before installing them.

For example, after explicitly selecting the trusted repository and setting `KEYSTORE` to its
keystore path, the GitHub CLI can upload the key without printing it:

```bash
gh secret list --repo OWNER/REPO
base64 < "$KEYSTORE" | tr -d '\n' | gh secret set APK_KEYSTORE_BASE64 --repo OWNER/REPO
gh secret set APK_STORE_PASSWORD --repo OWNER/REPO
gh variable set ANDROID_SIGNING_KEY_ALIAS --repo OWNER/REPO --body YOUR_KEY_ALIAS
```

Do not overwrite existing secrets without verifying they refer to the correct signing key. Enter
the password at the CLI prompt, not in the command line or source code.

### Install updates with Obtainium

In Obtainium on the phone, add the GitHub repository URL as the source and set the APK filename
filter to `dynalist-phone\.apk$`, so the watch asset is not selected. Install the phone APK and
allow update checks and installation permissions as needed. For a private repository, configure
authenticated access in Obtainium.

Download `dynalist-wear.apk` from the same release and install it on the watch using ADB or a
Wear-compatible installer. A phone-side Obtainium update does not automatically install the watch
APK. The first release is not available until the workflow has run successfully.

### First-run setup

1. Install the app built from this checkout on both intended devices.
2. Open the phone companion and enter the Dynalist Toolkit origin, for example
   `https://dynalist.example.com`. Do not append `/api`.
3. Tap **Sign in with Authelia**. The system browser opens Authelia for login, MFA, and consent.
   The app uses authorization code with PKCE and requests the exact `<origin>/api` resource.
4. Connect the paired devices. The phone queues the server URL, short-lived access token, and
   expiry for the watch. The watch loads Inbox through the Toolkit API when it receives them.

The two APKs share application ID `com.example.dynalistwatch.wear` because Wear Data Layer
communication requires matching application IDs and signatures. They have separate Kotlin
namespaces and must be installed on their respective devices.

**OAuth migration:** version 2 no longer accepts or sends a Dynalist developer token. Old token-only
preferences are removed when OAuth state is saved. Install version 2 on both devices, enter the
Toolkit URL on the phone, and authenticate again. The phone keeps the refresh token and refreshes
access in the background; only the Toolkit URL and a short-lived API access token are copied to the
watch. If the watch reports that access expired, connect the phone and tap **Refresh and sync
watch**. Disconnecting clears local phone state and queues session removal on the watch; it does not
revoke Authelia server-side consent.

The Authelia deployment must pre-register public client `dynalist-android-companion`, callback
`com.example.dynalistwatch.wear:/oauth2redirect`, PKCE S256, refresh-token grant, the exact API
audience, and `dynalist:api` scope. Traefik must allow that client ID in the API JWT policy.

### Instrumentation tests

Instrumentation tests require a connected Wear emulator or physical watch:

```bash
./gradlew :wear:connectedDebugAndroidTest
```

## API and authentication

The watch calls the configured Toolkit origin with `Authorization: Bearer <access-token>`:

- `GET /api/inbox` loads the configured inbox tree.
- `POST /api/inbox/items` adds at the inbox root.
- `POST /api/documents/<document-id>/edit` inserts nested items or deletes a subtree.

The phone discovers `/.well-known/oauth-protected-resource/api`, follows the advertised Authelia
issuer's OpenID configuration, and includes both the RFC 8707 `resource=<origin>/api` and Authelia
4.38-compatible `audience=<origin>/api` in authorization, token, and refresh requests. It accepts
HTTPS origins only. Neither app sends tokens in URLs or logs token
values. AppAuth maintains OAuth state and automatically refreshes near expiry; periodic WorkManager
jobs resync fresh access to the watch approximately every 15 minutes when Android scheduling and
connectivity allow.

## Licence

This project is licensed under the MIT License. See [LICENSE](LICENSE).
