# Voyager Bluetooth companion

Use an original ESP32 with Bluetooth Classic and 4 MB flash. Choose the v1 or v2
pin map for your hardware. These dedicated builds run chat, file transfer, OLED and buttons.
They skip Wi-Fi, web configuration, OTA, sensors and serial transfers. Existing
Wi-Fi targets remain available.

## Install

Back up settings before switching layouts. The full images replace the partition
table, NVS (including pairing information), firmware and LittleFS. Flash the
matching merged Voyager-v1.bin or Voyager-v2.bin at offset 0x0 over USB.
The supplied filesystem uses 510 MHz. Check your radio and permitted band
before transmitting. To change frequency or other radio parameters, edit
data/config/lora_config.json before building LittleFS. Match both nodes.

To build and install from source with PlatformIO, substitute v2 if needed.
The two upload commands write the program and filesystem separately.

```powershell
pio run -e esp_lora_v1_bt
pio run -e esp_lora_v1_bt -t buildfs
pio run -e esp_lora_v1_bt -t upload
pio run -e esp_lora_v1_bt -t uploadfs
```

Build the Android 8+ app with JDK 17, Android SDK Platform 35 and Build
Tools 35.0.0. Set JAVA_HOME and ANDROID_HOME. From `android/`, run
`./gradlew assembleDebug` (Windows uses `gradlew.bat`). The APK is
`build/outputs/apk/debug/Voyager-debug.apk`. The Windows helper
`android/build.ps1` also copies it to `android/build/Voyager.apk`.
Gradle downloads AndroidX and ZXing on the first build. QR scanning stays offline.

Updates require the original signing key. To keep a differently signed install,
build with `./gradlew -PsideBySide assembleDebug`. Install the resulting
**Voyager Auto Test** APK alongside Voyager. It has separate preferences and
private keys. Disconnect the original app before connecting the test app.

Install it on the phone, pair Voyager_XXXX in Bluetooth settings, tap Connect,
grant Nearby devices access if prompted and select the paired node.

## Android Auto

Voyager 1.11 includes a projected messaging experience for Android Auto hosts
supporting Car App API 7 or newer. The phone owns the radio connection.
No ESP32 changes are required.

1. While parked, connect the phone app to the Bluetooth firmware. Open any
   chat, tap the paperclip and select **Enable Android Auto**. Allow microphone
   and notification access. All chats including private messages can now
   appear in notifications and be read aloud. This continues even if you
   unplug the car until you disable it in the same menu or disconnect the radio.
2. Open Voyager on the car display. Select a recent conversation or incoming
   notification and use Android Auto's reply control to dictate text. Speech
   recognition depends on the host. Private text is limited to 63 UTF-8 bytes.
3. For a new conversation, choose **New message or voice note**, select
   a destination and confirm a quick text. To send audio, select **Record
   voice note**, speak for up to 10 seconds, then **Stop** and **Send** or
   **Discard**. The receiving phone must accept the offer. A radio ACK for
   text or an offer for a file does not confirm the recipient read or heard it.
4. General audio is public to all nearby radios. Private chats use encrypted
   transfers. Named public groups support text only because public audio
   packets cannot target a group. Closing the phone activity ends the link.

Use the [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu)
for development. For [testing in a real vehicle](https://developer.android.com/training/cars/testing),
install from a trusted source such as Play Internal App Sharing. Sideloading
with unknown sources enabled does not unlock the templated car UI. Google
limits [templated messaging](https://developer.android.com/training/cars/communication/templated-messaging)
to internal and closed testing tracks. Build a test bundle with
`./gradlew bundleDebug` under `build/outputs/bundle/debug/`.

## Live location over LoRa

Use Voyager 1.11 on both phones. Connect each phone to its own Voyager
Bluetooth board and join the same chat. Use a paired private chat for two
cars. General and named public groups broadcast coordinates in plaintext
to every radio in range. Group names only filter what the app displays.
Each car controls its own sharing independently. Viewing does not transmit
a location. Only one outgoing share can run on a phone at a time.

### Select a GPS source

- **Device GPS** uses the ATK-NEO-6M on the ESP32-LORA-USB-C schematic.
  U25 pin 3 TX connects to U26 GPIO 16 RX2. U25 pin 2 RX connects to
  GPIO 17 TX2. The schematic matches the **esp_lora_v2_bt** pin map.
  The firmware reads checksummed NMEA RMC and GGA on UART2 at 9600 8N1.
  Override `VOYAGER_GPS_BAUD` if your module is configured differently.
  Allow time outdoors for a satellite fix. The firmware never starts
  broadcasting on its own. No phone location permission is needed.
- **Phone GPS** uses a fresh precise satellite fix from Android. Enable
  location and grant precise access. This source can use the existing
  Voyager Bluetooth attachment transport without a GPS firmware update.
  There is no automatic fallback between sources.

For a board already running the v2 Bluetooth partition layout, the app-only
image `Voyager-v2-GPS-app.bin` goes at **0x10000**. The equivalent source
command is `pio run -e esp_lora_v2_bt -t upload`. For a fresh v2 board or
a layout change, the merged `Voyager-v2-GPS-full.bin` goes at **0x0**.
The full image replaces pairing data, firmware and configuration, including
radio settings. Back up settings first. The included radio configuration
uses 510 MHz. Use matching settings on the two nodes.

### Share or view

On the phone, tap **paperclip → Live location → Share live**. Choose the
source and 15 minutes, one hour or eight hours. Check the audience and
confirm. The live banner opens a north-up view of the vehicles, distances,
coordinates and update ages. **Open map** passes a selected point to an
external maps app. The original **Share location** sends one fix.

For Android Auto, enable the companion on the phone while parked. Choose
**Enable + phone GPS** if you plan to use phone fixes from the car, or
**Enable** for the board receiver. No coordinates are sent at this step.
Open **Live location map**, select the chat, tap **Share** and choose
the source and duration (15 or 60 minutes). Confirm on the car screen.
With both cars sharing, the host map shows your car as the anchor and
numbered peer markers. Four-character labels identify temporary sessions,
not verified vehicle identities. Markers show last reported positions.
Map detail depends on the Android Auto host. LoRa transport and the phone's
relative view work without mobile data. The map uses Android Auto's
[POI template](https://developer.android.com/training/cars/apps/poi)
and requires host support and trusted installation.

Use **Stop sharing** on the map, phone or ongoing notification. A share
continues while locked and can consume extra battery. Radio disconnect,
leaving the chat, closing the phone activity or expiry ends sharing.
Disabling Voyager's Android Auto mode also stops car-initiated sharing.
Leaving the map or unplugging projection alone does not stop the timer.

The phone polls the board over local Bluetooth with `{"gps":true}` every
five seconds during device sharing. A valid reply contains signed `lat`
and `lon` in millionths of a degree. No fix returns `{"gps":false}`.
The app sends at most one periodic update every 20 seconds using an
unacknowledged `L:` attachment frame. Private rooms encrypt the update
and stop signal. Keep phone clocks synchronized. Receivers discard delayed
and out-of-order updates and expire missing peers after about 65 seconds
even if a stop frame is lost. No location history is written to chat.
Positions can lag or be lost. Use the view for coordination only.

### Two-car check

With both vehicles parked outdoors, select different GPS sources in a
private room. Confirm both positions, age and distance on each display.
Lock the phones for two minutes, then stop one share. Check that its marker
clears. Repeat with a radio disconnect and wait for expiry. Verify that a
third unpaired phone cannot display the private coordinates. Repeat with
location denied and the board antenna indoors to check the waiting state.

## Use two or more phones

Install version 1.11 on each phone and update each Voyager to the matching
Bluetooth build. Pair each phone with
its own board. All nodes must use matching radio settings.

- **Chats** lists General and joined groups with previews and unread counts.
  Tap a row to open the conversation. Back returns to the list. Long-press
  a group row to leave. Joined names persist. Drafts and the last 150 messages
  per conversation stay in memory during the session.
- **General** displays ungrouped messages and SOS alerts. Double checks mean
  a peer radio acknowledged the packet. They do not indicate a read receipt.
- **+ / Join group** joins a case-sensitive group. Enter the same name on each phone
  using up to 16 letters, digits, underscores or hyphens. A single check
  means the local radio broadcast the message. Groups have no delivery ACK.
- Tap the **paperclip** in General or an ordinary group for files, photos, location and SOS.
  The photo button opens the image picker directly. Files and SOS are public
  across groups, even when initiated in a named chat.
- **Voice notes** use the microphone button when the composer is empty.
  Allow microphone access, then record up to 30 seconds. Tap **Stop and review**
  to play, discard or offer the clip. Recording stops and unfinished audio is
  discarded when the app goes into the background. **Review last recording**
  in the paperclip menu lets you reoffer a clip until you discard it, start
  another recording or close the activity.
- **Send audio file** in the paperclip menu selects existing audio up to 4 MiB
  without requesting microphone access. Keep clips short. LoRa carries
  recorded files, so even a short clip can take minutes. Voice notes use
  mono AMR-NB at 8 kHz with a target bit rate of 5.15 kbps.
- **Receive audio** by accepting the file offer. After verification and saving,
  tap **Play audio** in General. Playback depends on the phone's codec support.
  Ordinary groups share files and recordings publicly. Private chats keep
  audio in the original conversation. Voice notes are recorded clips only.
- **Share location** requests a fresh fix and shows coordinates for confirmation.
  Enable precise location for offline GPS. The approximate alternative needs
  a network location provider. Tap received coordinates to open a map app.
  Map tiles may require connectivity or a previous download.
- **Broadcast SOS** sends a Voyager SOS to all groups after confirmation.
  It does not share location or contact emergency services.
- **Send file** accepts files up to 4 MiB. **Compress and send photo** makes
  a reduced JPEG copy before sending. Choose Send after reviewing the size.
  Nearby phones see public offers regardless of group. Use one receiver
  per transfer. Have only the intended phone respond, since an early decline
  can cancel the offer. Accept only files you expect.
- Progress shows bytes per second and estimated time remaining. Use
  **Cancel transfer** to stop. After interruption, reoffer the identical
  file and accept it again. The receiver resumes from its cached partial
  copy if Android has retained it. Keep files small because LoRa is slow.
- The receiving phone checks SHA-256 before saving. For public transfers, Android 10+ saves to
  Downloads. Android 8 and 9 prompt for a destination. A verification receipt
  confirms the bytes arrived. Check the receiver for final save status.

**Privacy:** The ESP32 SPP server automatically accepts pairing and has no
application access control. General and ordinary groups are public. Nearby
radios can read their messages, files and coordinates. Private chats encrypt text, files and audio.
Sender identities are unverified. Use in a trusted setting.

## Screen-off transfers

Install 1.9 on both phones. Start sending and accept the offer while the
phones are unlocked. Once accepted, either screen can turn off. Voyager
uses a connected-device foreground service and a partial CPU wake lock
for the active transfer. The notification contains no filename or chat
name. On Android 13 and later, notification access is optional.

Keep Bluetooth connected and leave Voyager in the task list. Closing
the app, force-stopping it or disconnecting a radio interrupts the
transfer. Reoffer the same file to resume. QR pairing and recording a
new voice note still require Voyager on screen.

## Private chats

1. Connect each phone to its own Voyager. Use matching radio settings.
   Use version 1.9 on both phones. Existing companion firmware works unchanged.
2. On one phone tap **+** and **Start private chat**. Show the QR code
   only to your intended partner. The screen expires after two minutes.
3. On the other phone tap **+** and **Scan private QR**. Allow camera
   access and center the entire code in the rear camera view.
4. Keep both apps open. The scanner sends a request over LoRa and retries
   every five seconds. Both phones confirm possession of the new chat key.
   Check that both screens open the same Private title before sending.
   If pairing times out after 45 seconds or either phone disconnects,
   start again with a fresh QR code. Leaving the app cancels setup.

Private texts allow up to 63 UTF-8 bytes with the default username.
A single check confirms local broadcast only. Longer radio usernames may
reduce the available space. Long-press a chat to leave and remove its key
from this phone. Existing chats from 1.5 remain available. Keys stay in
app-private preferences and messages stay in memory.

### Rename a private chat

Either participant can tap the chat title or long-press the chat in the
list and choose **Rename chat**. Enter up to 32 characters (96 UTF-8 bytes).
Save an empty name to restore the default. Both phones need version 1.8 or
later for shared names. The change keeps the same chat key and history.

The app saves the name locally and sends an encrypted update over LoRa.
The other phone acknowledges the change. If the name remains unconfirmed,
reopen the chat or reconnect the radio to retry. Simultaneous edits resolve
to the same name on both phones once the updates arrive.

### Private files and audio

Use Voyager 1.7 or later on both phones. In a private chat, tap the **paperclip**
and choose **Send file**, **Send audio file** or **Record voice note**.
The microphone also starts recording with an empty composer. Review the
clip before offering it. The receiver sees the chat title, filename and size
and can accept or decline. Only one transfer runs per phone. Files can be up to 4 MiB, but short clips and small files work best.
If interrupted, offer the same file again in the same chat to resume.

After verification the sender sees **Peer verified**. The receiver can
**Play audio** in the chat or use **Save a copy** to export an unencrypted
copy to a chosen destination. Received attachments are temporary and
stored decrypted in Voyager's app cache. Save important files before
closing the app. Private transfers never automatically save to Downloads.
Location and SOS controls remain in public chats only.

### Pairing and privacy

The QR contains a temporary setup secret. The first scanner to send a valid
request locks the attempt to its random challenge. The host replies with
the challenge and a new chat key encrypted under the setup secret. Both
confirmation packets use the new key. The host can answer repeated
confirmations for another minute if the last reply was lost. Someone who
copies the QR could impersonate the scanner or recover the chat key from
a recorded handshake. Start over if exposed.

Text uses AES-GCM with a fresh 12-byte nonce, a 16-byte tag and the opaque
group ID as authenticated data. Radio names, MACs, group IDs, timing and
packet lengths remain visible. Recent duplicate filtering is in memory only.

## Verify

Run `./gradlew hostTest lintDebug` in `android/` with JDK 17. The host
tests cover chat, pairing, transfer, voice destinations and PCM conversion.

For an Android Auto check, use two connected nodes and a parked test host.
Keep a draft open on the phone in a different room. Dictate a reply from
the car, verify the destination and draft, then check mark-as-read. Send
a General and a private voice note and verify playback at the peer. Test
discard, microphone denial, audio focus loss, radio disconnect during recording
and rejoining a room with a stale notification. Verify no unintended send.
Check that disabling car mode removes the link notification without cancelling
a transfer already accepted.

For a screen-off check, transfer a file that takes at least three minutes.
After accepting the offer, lock both phones. Verify the received bytes
and peer receipt after unlocking. Repeat with a private audio file.
Check that completing, cancelling and disconnecting clear the active
service and the Voyager:LoRaTransfer wake lock.

For a hardware check, exchange general chat in both directions, then check
matching and different groups. Confirm location sharing asks before sending
and SOS appears across groups. Decline one file, then accept another, drop
the Bluetooth connection midway, reconnect and reoffer it. Check the saved
file against the original. Repeat with a compressed photo. Record a short voice note, preview it,
offer it and check playback on the receiver. Verify that microphone denial
still allows sending an existing audio file. Test backgrounding during recording
and verify the microphone is released.

## Protocol

SPP carries newline-delimited UTF-8 JSON. The board limits each line to
480 bytes before LF and each encoded radio payload to 251 bytes. Chat uses
`{"id":42,"text":"Hello"}` with an optional group. SOS uses
`{"id":43,"sos":true}`. The firmware supplies the sender identity and
returns tx_started, tx_result and lora_rx events. The noack flag on
tx_result indicates local broadcast status.

File packets use `{"file":"..."}` over SPP and on air, without radio ACKs.
Transfer.java implements phone-to-phone acknowledgments. O offers a session,
size, SHA-256 and name. A requests the next byte offset and identifies the
receiver. D carries up to 144 binary bytes for public transfers and 84 for
private transfers. Private frames use P, the chat ID and a Base64URL AES-GCM
packet separated by colons. File frames use distinct authenticated data
from chat text. The offer, filename, bytes, acknowledgments and cancellation
are encrypted. The chat ID, packet count and timing remain observable.
Long private filenames are shortened to the last 54 sanitized characters.
F confirms verification and X cancels. The sender retries up to six times.
