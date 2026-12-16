# Security and privacy

## Account sessions and local storage

The backend authenticates accounts. The app stores the session encrypted with
an Android Keystore AES-GCM key, separate from BLE keys. The session is scoped
to the server and its expiry is enforced. Logout removes local access first and
then asks the server to revoke that token. If revocation cannot be confirmed,
the app says so.

App backup is disabled. The data-extraction rules also exclude preferences,
files and databases from cloud backup and device transfer. There is no exported
secret-recovery screen. Retain the owner's SMS access before replacing a phone
or uninstalling the app.

## Optional fingerprint lock

The app setting protects local access after normal sign-in. It is off by default.
Android performs fingerprint or other supported biometric authentication, with
the system screen-lock credential as fallback. The app does not receive a
fingerprint image or template. Both turning the setting on and turning it off
require successful authentication.

Backgrounding or restarting locks the app. Internal activity transitions and
rotation retain an existing unlock. Cancelling leaves the protected content
locked; Back moves the locked task into the background. Server expiry and
revocation still require a fresh account login.

This is an app UI lock. The session encryption key is not bound to each biometric
operation, and the lock is not a defense against root access or a compromised
Android system. Debug builds allow local development access through `run-as`.
Screenshots are allowed in debug and release builds, including when app lock is
enabled. App lock still hides content and dialogs when the app leaves the foreground.
Do not store real credentials in QA captures.

## Bluetooth and SMS

System bonding encrypts BLE traffic. A separate random 256-bit key authenticates
commands and replies after commissioning. The SMS guest PIN is not this key.
Setup uses Just Works pairing and has no authenticated protection against an
active intermediary; commission in a trusted physical setting.

Do not replay a failed sensitive write blindly. A lost response can follow a
successful write. Read back first; for key rotation, owner SMS may be needed to
recover the active key. Full framing and proof details are in [BLE protocol](ble-protocol.md).

During setup, direct sending requests SEND_SMS and RECEIVE_SMS. Each outgoing
command needs user confirmation. Selecting a SIM may require READ_PHONE_STATE.
The receiver runs during a reply step for up to three minutes. It filters by
sender number and expected reply format. These checks cannot authenticate
the sender cryptographically. The app does not request READ_SMS. The system
composer and manual reply entry remain available without SMS permissions.

Setup drafts encrypted with Android Keystore can contain credentials and
commands. Drafts are scoped to the service and account. The wizard discards
expired drafts on reopening after 24 hours of inactivity. The system SMS app
and carrier can retain messages including PINs. Keep setup messages private.

## Permissions and external services

Bluetooth permissions support discovery and configuration. Location permission
on Android 8–11 is needed for BLE scanning; the app does not upload the phone's
location. Coordinates displayed by the app belong to the tracker.

Map display sends viewed geographic areas to the selected map provider. Google
Maps and Google sign-in use Google services; OpenStreetMap loads its public tiles.
Visible tile caching is supported, not bulk offline downloads. Respect the
[OSM tile policy](https://operations.osmfoundation.org/policies/tiles/).

Device telemetry, ownership and received SMS live on the selected backend.
Use an HTTPS endpoint you control or trust. Changing the app server does not
redirect an existing tracker automatically.
