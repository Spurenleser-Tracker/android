# Spurenleser Android

Spurenleser Android displays GPS trackers, recorded routes and device diagnostics. It
also sets up Spurenleser trackers via Bluetooth or SMS and guides third-party
tracker setup by model. It manages settings through Bluetooth,
the backend command queue or a user-confirmed SMS draft.

The app uses Java Views and Material 3. It runs on Android 8.0 and newer, API 26+.
The current version is 0.19.0. Its application ID is `pl.pasha.spurenleser`.

## What the app does

- Signs in with email/password or Google and manages the service session.
- Shows Map, History and Devices with compact controls, light/dark themes and
  layouts for portrait and landscape.
- Displays tracker coordinates, their age, power source, approximate battery
  charge and the reported movement mode. Missing measurements stay unknown.
- Plays route history with a point slider, date filters and visible gaps.
- Opens each visit from the server-provided parking markers.
- Saves personal places by address, coordinates or a long press on the map.
- Shares read-only tracker access by link or email and accepts invitations.
- Offers OpenStreetMap without a key and Google Maps with a configured key.
- Discovers and commissions nearby trackers, proves possession to the backend,
  and keeps BLE keys in Android Keystore-protected storage.
- Renames trackers on the server without changing their IDs or history.
- Reads confirmed settings, queues supported changes, and displays command
  results, received SMS and device diagnostics.
- Optionally locks access with system biometrics or the phone's screen-lock code.

Recording and upload intervals belong to the firmware's power policy. The app
has no manual interval controls. Map refreshes do not change tracker sampling.

## Screenshots

These are emulator captures of the app with illustrative tracker data. The route
is a synthetic example around Łazienki Park in Warsaw, not a user's location
history. Map attribution remains visible.

| Map | History | Devices |
| --- | --- | --- |
| <img src="docs/images/map-portrait.png" width="240" alt="Map with compact tracker panel"> | <img src="docs/images/history-portrait.png" width="240" alt="Recorded route and point slider"> | <img src="docs/images/devices-portrait.png" width="240" alt="Device list with battery and coordinate age"> |

<img src="docs/images/history-landscape.png" width="760" alt="History in landscape with navigation rail">

See the [screenshot gallery](docs/screenshots.md) for tracker actions, renaming
and capture details.

## Build and install

Install JDK 17, Android SDK platform 35 and build-tools 35.0.0. Set `ANDROID_HOME`
or put `sdk.dir=/absolute/path/to/android-sdk` in an untracked `local.properties`.
Use the included Gradle wrapper; there is no need to install Gradle separately.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. A debug build can use
OpenStreetMap without private configuration. Google Maps and Google sign-in have
separate setup requirements. See [build and configuration](docs/building.md).

You can also [download a debug APK from GitHub Actions](docs/building.md#download-a-ci-build).

## Documentation

| Guide | Contents |
| --- | --- |
| [Screenshot gallery](docs/screenshots.md) | Map, history, device list, actions and renaming |
| [Build and configuration](docs/building.md) | Toolchain, APK installation, server URL, Maps key and Google sign-in |
| [User guide](docs/user-guide.md) | Account access, map/history, onboarding, settings, commands and recovery |
| [Architecture](docs/architecture.md) | Activities, clients, state, storage and component boundaries |
| [Security and privacy](docs/security.md) | Credentials, biometric lock, BLE trust, permissions and map providers |
| [Testing and troubleshooting](docs/testing.md) | Local checks, emulator/device checklist and common failures |
| [Design system](docs/design-system.md) | Material theme, colors, layout, icons and accessibility |
| [UX flows](docs/ux-flows.md) | Screen behavior, state labels and pending-versus-confirmed settings |
| [BLE protocol](docs/ble-protocol.md) | Framing, authentication, onboarding proof and firmware compatibility |

## Related projects

- [Spurenleser system documentation](https://github.com/Spurenleser-Tracker/spurenleser)
- [Backend](https://github.com/Spurenleser-Tracker/backend)
- [Tracker firmware](https://github.com/Spurenleser-Tracker/firmware)
- [Issues](https://github.com/Spurenleser-Tracker/android/issues)

## Development checks

```sh
./gradlew checkstyleSource
./gradlew pmdSource
./gradlew assembleDebug testDebugUnitTest lintDebug
```

CI runs these checks. Unit tests and an emulator do not replace physical BLE,
SMS and biometric testing. The [testing guide](docs/testing.md) lists the manual
checks and remaining limitations.

## Limits

The app does not collect the phone's location, record routes in the background,
download offline map regions, send SMS silently or wake a sleeping tracker.
Commands wait for the next tracker exchange. A route connects recorded GPS
samples; it is not road navigation. No release signing key is included.

No project-wide open-source license has been selected. Bundled Leaflet assets
retain their upstream license notices.
