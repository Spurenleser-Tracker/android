# Build and configuration

## Toolchain

| Dependency | Version in this checkout |
| --- | --- |
| JDK | 17 |
| Android compile/target SDK | 35 |
| Minimum Android API | 26 |
| Android build-tools | 35.0.0 |
| Android Gradle Plugin | 8.9.2 |
| Gradle wrapper | 8.11.1 |

Set `JAVA_HOME` to a JDK 17 installation. Set `ANDROID_HOME` to the SDK root or
create `local.properties` with an absolute `sdk.dir`. Accept the SDK licenses
through Android Studio or `sdkmanager --licenses`.

```sh
./gradlew assembleDebug
adb devices
adb -s YOUR_DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

Use the same signing key when upgrading an existing installation. A different
key cannot replace it in place. Uninstalling removes app data and can lose the
saved BLE keys. Spurenleser uses the application ID `pl.pasha.spurenleser`.
Android gives it separate storage from earlier application IDs. Sign in again
and re-enter any local BLE keys you need.

The source of the version code and name is [app/build.gradle](../app/build.gradle).
Store publication needs a release signing configuration and the manual release
checks in [testing](testing.md). Debug APKs are not store releases.

## Download a CI build

Open a successful **Android** run in GitHub Actions and use the download link
in its summary. The ZIP contains
`spurenleser-android-<version>-debug-<commit>.apk` and its `.apk.sha256` file.
GitHub retains it for 30 days. After extracting it, verify both files with
`sha256sum -c *.apk.sha256` and pass the APK path to `adb install -r`.

GitHub-hosted runners generate a debug signing key for each build. Another CI
build or a local build can have a different signature, which prevents an
in-place update. See the app data caveat above before uninstalling.

CI builds use OpenStreetMap. Google Maps needs a local build with a key
restricted to its signing certificate.

## Backend address

The bundled address is `https://tracker.pmat.pp.ua`. The first setup screen and
application settings let the user choose another server. The URL must use HTTPS,
contain no embedded credentials, query or fragment, and fit in 127 ASCII
characters. Redirects are not followed by the API client.

The app and tracker have separate addresses. Onboarding copies the app address
to the tracker. Changing the app address later does not update an existing
tracker; use its connectivity settings. Sessions and onboarding drafts are
scoped to the chosen server.

## Map providers

OpenStreetMap is the default and needs no API key. Leaflet JavaScript, CSS and
license files are bundled in the APK. Visible map tiles require internet. There
is no bulk download or offline-region feature.

For Google Maps, create a private file outside the checkout at
`~/.config/spurenleser/secrets/android.properties`:

```properties
GOOGLE_MAPS_API_KEY=your-restricted-android-maps-key
```

Use `SPURENLESER_ANDROID_SECRETS_FILE` for a different file path. The environment
variable `GOOGLE_MAPS_API_KEY` overrides the file value. Do not put keys in
`local.properties` or commit them. Restrict access to the private file and its
directory.

Enable Maps SDK for Android in your Google Cloud project and restrict the key
to that API, package `pl.pasha.spurenleser`, and the signing certificate's SHA-1.
Find the certificate with:

```sh
./gradlew signingReport
```

Google Maps requires Google Play services and the provider's project/billing
configuration. A release certificate needs its own restriction. Without a
configured key, the app explains the requirement and keeps OpenStreetMap.
See [Google's setup guide](https://developers.google.com/maps/documentation/android-sdk/get-api-key).

## Google sign-in

Google sign-in is independent of the Maps key. Configure an Android OAuth client
for `pl.pasha.spurenleser` and its signing certificate, and a Web OAuth client
for the backend. The app obtains the Web client ID and a nonce from the backend's
Google challenge endpoint. No OAuth client secret belongs in the APK.

A device or emulator needs Google Play services and an account for the system
account chooser. Configure the backend as described in its
[documentation](https://github.com/matviienkop/spurenleser-backend#readme).
Email/password sign-in does not require Google Play services.

## Build outputs and private files

Keep SDK paths, Maps configuration, signing keys, account tokens, screenshots
with personal data and build output out of Git. The repository excludes these
artifacts. Check staged changes before publishing; `.gitignore` does not remove
files that have already been committed.
