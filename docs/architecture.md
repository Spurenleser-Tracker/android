# Android architecture

The app is a native Java application with Material components. There is no web
frontend embedded around the account or settings screens. Leaflet is used only
for the OpenStreetMap renderer.

## Main components

| Component | Responsibility |
| --- | --- |
| `SpurenleserApplication` | Restores the app server and registers the app-lock lifecycle |
| `DashboardActivity` | Account gate, Map/History/Devices, remote data and device actions |
| `AccountPanel` | Login, registration, Google chooser, password changes and logout |
| `AddDeviceActivity` | BLE discovery, commissioning, readback and account attachment |
| `MainActivity` | Advanced tracker settings, BLE connection and remote settings |
| `BackendClient` | HTTPS JSON calls, bearer token, bounded responses and error mapping |
| `BleClient`, `Protocol` | GATT transport, framing, command serialization and HMAC envelopes |
| `GoogleTrackerMap`, bundled map assets | Google Maps and Leaflet rendering |
| `KeyStore` | Android Keystore-backed AES-GCM storage for local secrets |
| `AppLock`, `AppLockState`, `SecureActivity`, `UnlockActivity` | Optional local unlock and protected activity lifecycle |

Sources live under [app/src/main/java/pl/pasha/spurenleser](../app/src/main/java/pl/pasha/spurenleser).

## Server and device identity

The app captures the chosen server in its API clients. Server changes recreate
the account flow. Sessions use the backend origin as their storage key. Tracker
identity comes from authenticated `IDENTIFY`, not the Bluetooth address. The BLE
address still scopes the saved local radio-access key.

Onboarding gets a server challenge, asks the board for a `CLAIM` proof, and sends
the proof to the backend. The user's bearer token is never copied to the board.
The board retains its own credential. Firmware 0.12.0+ generates it at first boot and registers over mobile data before the app requests a claim challenge. See [BLE protocol](ble-protocol.md).

## Asynchronous state

Network work runs outside the UI thread. Dashboard generations discard responses
from an obsolete account, selection or request state. The visible dashboard
refreshes every 30 seconds. Remote settings polls run while the settings screen
is resumed. Device command delivery remains controlled by firmware exchanges.

History is paginated and capped at 10,000 points. The phone renders the recorded
coordinates and timestamps, including gaps; it does not map-match them to roads.
Both map providers receive the selected device and route from the same dashboard.

## Persistence and secrets

Account sessions and BLE keys use separate Android Keystore aliases. Encrypted
onboarding drafts can contain unfinished credentials; ordinary settings caches
exclude PIN, BLE key and APN password. Remote settings caches distinguish server,
account and device. An applied device snapshot is separate from pending edits.

App preferences include the server URL, map provider and local biometric-lock
flag. Unlock state stays in process memory. No app data backup or automatic
migration from the former `pl.pasha.tracker` package is supported.

## UI contracts

The dashboard uses bottom navigation in portrait and a right navigation rail in
landscape. Map and History share a compact top-left panel and expandable actions.
Device cards use one or two columns. Advanced settings remain a separate activity.

See the [design system](design-system.md) for visual rules and [UX flows](ux-flows.md)
for current and planned behavior. UI polling must not imply a tracker is online
or that a queued command has taken effect.


## Live updates

`RealtimeClient` uses an authenticated WebSocket at `/v1/live` while the dashboard
is in the foreground. It refreshes device state after `ready` and `changed`,
reconnects with backoff, and closes on pause or logout. An update received while
a REST request is running waits until that request completes. The existing
30-second refresh also checks presence and provides a fallback.

`PositionTrail` retains the last movement for each tracker and rejects duplicate
or older fixes. Google Maps and the Leaflet WebView draw the same two-point line.
Each new movement replaces the line. Trails live in activity memory and do not
alter stored history. History view hides live trails.
