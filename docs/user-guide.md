# User guide

The interface supports English, Russian, Ukrainian and German. Choose Language on the
sign-in screen, or App settings → Language after signing in. System default
follows the phone language, with English as the fallback. Android 13 and later
also expose these choices in the system app-language settings. The choice is
saved across launches. Device commands, received SMS and user-defined tracker
names are shown unchanged.

This guide uses English descriptions and includes Russian labels where useful.

## Account and app settings

Select the intended HTTPS server, then sign in with email/password or Google.
Registration creates an account before signing in. The profile menu supports
password changes and logout. Expired or revoked sessions require another login.

Open the hamburger menu and choose `Настройки приложения` for the map provider,
app server, fingerprint lock and map information. These settings belong to the
phone. Tracker connectivity settings belong to the selected board.

`Вход по отпечатку` is off by default. Enabling or disabling it requires system
authentication. Enabling also requires enrolled biometrics. After the app goes
into the background, reopening requires a fingerprint, another supported
biometric or the phone's screen-lock credential. This does not extend an expired
server session. See [security](security.md) for its scope.

## Map, history and devices

Map shows the latest coordinate reported by the selected tracker. The compact
top-left panel contains the app menu, tracker selector, power/charge, known
movement mode and time since last contact. Tap the tracker name to expand its
actions below the panel. Battery fill shows the reported level. A red outline indicates low charge.
A plug replaces the battery on external power. A question mark means no
charge reading is available.

The dashboard refreshes every 30 seconds while visible. This refresh reads the
backend; it does not request a new fix every 30 seconds. The coordinate age and
telemetry receipt age describe different events. Neither proves continuous
connectivity. On this board, USB power can make battery charge unavailable.

History has Last 24 hours, Last 2 days, Last week, Today, Yesterday and custom
From/To date-time periods. Relative presets count back from the moment selected;
cancelling a custom period keeps the previously applied interval. Its point slider sits in the
top panel. Rotating the screen preserves the selected point and pauses playback. Ranges are limited to 31 days and results to 10,000 points; shorten the
range if the app reports truncation. Times are displayed for the phone's local
time zone. Gaps over 30 minutes break the route line. Lines do not follow roads
and do not reconstruct travel between missing fixes.

Devices shows compact cards with a name, coordinate age and charge. Tap a name
to open its map or use the overflow menu for actions. The add button opens the setup wizard. Portrait uses one card column, landscape two.

Tap a tracker marker to select it. Press Play to advance through recorded points
at a fixed pace. Dragging the slider pauses playback. A parking marker represents
one location. Tap P or open Stops and select a visit to jump to its end.
Older servers display individual stops.

## Places and sharing

Long press either map to start a place at those coordinates. In My places,
choose Add place or select an existing one to edit or delete it. Search by
address or look up the address of the supplied coordinates. Places are private
to the account.

Open Tracker access on an owned tracker to invite a viewer. The default
creates a link you can copy. Check the email box to have the server send it.
Tap a row to cancel the invitation or revoke access. To accept, sign in with
the invited email and paste the link in Accept invitation in the app menu.
Viewers can see the tracker's position and history. Only owners can access
commands, settings, diagnostics, SIM details and sharing.

## Add a tracker

Sign in and open Devices → Add. Choose Bluetooth or SMS for a Spurenleser
board. For a third-party tracker, choose its exact model.

### SMS setup

Enter the tracker SIM number in international format. For a fresh Spurenleser
board, select first setup and enter the sending phone number and a new 6–8 digit
PIN. For a configured board, use the existing owner phone. For an external
tracker, enter its IMEI or request it by SMS. Confirm the IMEI before linking
it to your account. Leave APN blank to keep the current setting.

Review each command and the destination before tapping Send SMS. Carrier rates
apply. If needed, choose the sending SIM first. Android may request phone
access for the SIM list. With SMS permissions, the app waits up to three
minutes for a matching reply from the tracker number. Review the reply and
tap Next. You can also use the system SMS composer and enter the reply by hand.
The wizard does not scan your inbox. SMS history may contain passwords or PINs.

Reopen setup to resume an encrypted draft within 24 hours of its last save.
Check the returned server settings. When available, Restore previous server
prepares a message for the original destination. APN changes are separate.
Spurenleser uses GET CLAIM to obtain the linking code after cloud registration.
Check the timestamp of the latest GPS report once the device has a fix.

### Spurenleser via Bluetooth

Install Spurenleser firmware 0.12.0 or later on a new supported board. It
generates and saves its own cloud credentials. Insert a SIM with PIN disabled,
SMS balance and mobile data, attach the antennas and keep the board powered.
Previously prepared boards remain supported without changing their keys.

1. Choose Find via Bluetooth.
2. Grant Nearby Devices access. Android 8–11 also needs location permission for
   BLE discovery and may require the system Location switch.
3. Find the tracker, connect and accept system Bluetooth pairing.
4. For a fresh tracker, enter the owner's phone and a 6–8 digit SMS PIN. The app
   creates a separate random BLE key. Existing trackers retain their owner/PIN.
5. Confirm the SIM number if available, choose or edit the APN and roaming
   setting, then save. A SIM may not report its phone number.
6. Wait for settings readback. For a new board, the app requests a mobile
   connection and waits up to five minutes for registration, then completes
   the server's possession-proof check. On timeout, check the SIM/APN and retry;
   saved settings and the setup draft remain available.

Successful setup means settings were saved and the account attachment completed.
The tracker still needs a mobile data connection and GNSS fix to upload a point.
Automatic timing belongs to the firmware; onboarding has no interval controls.

Operator presets are editable starting values. They do not prove LTE-M/NB-IoT
coverage or a SIM tariff's support. The source URLs and verification date live
in [ProviderCatalog.java](../app/src/main/java/pl/pasha/spurenleser/ProviderCatalog.java).

## Rename a tracker

Open the tracker dropdown on Map or History, or the overflow menu in Devices,
and choose `Переименовать`. Edit the existing name and save. Names must contain
text and fit within 100 UTF-8 bytes. The server stores the name for the owning
account; the app updates the map, history and device card after confirmation.
The tracker ID, recorded route and hardware settings do not change. If saving
fails, the dialog keeps the draft so it can be corrected or retried.

This action needs an internet connection to a backend with the
`POST /v1/devices/{device}/name` endpoint. It does not wait for the physical
tracker to wake or contact the server.

## Settings and commands

Open a tracker's actions and choose settings. Authenticated Bluetooth is used
when connected to the selected board. Remote reads and writes use the backend
queue when Bluetooth is unavailable. The UI distinguishes cached values, unsaved
edits, a queued write and confirmed readback. A timeout does not prove a command
was rejected. Read back before repeating a sensitive change.

PIN and APN password fields are write-only. A blank new-secret field retains the
existing value. BLE-key rotation is local and revokes other phones sharing that
key. Changing APN, roaming, server or Bluetooth can interrupt the connection.
Keep a working SMS recovery path before disabling Bluetooth.

The offline BLE settings flow can open an SMS draft containing changed settings.
The system SMS app requires the user to send it. Creating a draft does not mark
settings confirmed. Commands must fit the firmware's single-message input limit;
the app does not split an atomic batch across SMS messages.

Backend commands run when the tracker next connects. The actions menu also
shows received SMS and diagnostics. Outgoing SMS and mobile data can incur
carrier charges. Received multipart SMS is shown as numbered parts.

## Recovery and removal

If a phone has no saved BLE key, the owner can send `GET BLEKEY` by SMS from the
owner's number and enter the returned 64-character key. A temporary SMS guest
cannot retrieve it. If Bluetooth is disabled, the owner can send `BT ON`.
A lost Android bond may need to be removed and paired again; the application BLE
key is still required.

Removing a tracker from the backend deletes its server data and revokes its
cloud credential. This is not a reversible hide action. The app asks for
confirmation. Fresh factory provisioning is required to add the device again.


## Shared operator settings and offline state

The operator selector downloads `/v1/operators` from the configured backend.
The last valid catalog is cached separately for each server and remains available
without internet. A failed refresh is labelled; with no cache, manual entry is
still available. Selecting an operator fills APN and credentials, including
clearing an old password when the new profile has none. It does not change the
roaming switch. New-device setup defaults roaming to enabled; configured devices
retain their reported setting, and saved onboarding drafts retain user choices.

The map and device list display the server's connection state. Offline means no
contact for three reported upload intervals, or one hour when the interval is
unknown. Last contact is separate from the last GPS fix. An offline tracker's old
movement state is not presented as current movement.
