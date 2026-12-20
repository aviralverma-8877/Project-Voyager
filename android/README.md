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

Build the Android 8+ app on Windows with JDK 17, Android SDK Platform 35
and Build Tools 35.0.0. Set JAVA_HOME and ANDROID_HOME, then run
`powershell -ExecutionPolicy Bypass -File android/build.ps1` from the repo root.
The first build downloads ZXing Core 3.5.3 from Maven Central and checks
its SHA-256 digest. The APK includes its Apache 2.0 license. Scanning runs
offline. The script signs android/build/Voyager.apk with the local Android
debug key.
Install it on the phone, pair Voyager_XXXX in Bluetooth settings, tap Connect,
grant Nearby devices access if prompted and select the paired node.

## Use two or more phones

Install version 1.9 on each phone and update each Voyager to the matching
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

Run the transport tests from the repository root with a JDK on PATH.

```powershell
$qr = "android/build/zxing-core-3.5.3.jar"
javac -cp $qr -d android/build/test android/src/Transfer.java android/src/PrivateChat.java android/src/ChatBook.java android/src/Pairing.java android/src/PairQr.java android/test/*.java
java -ea -cp "android/build/test;$qr" org.voyager.radio.PairingTest
java -ea -cp android/build/test org.voyager.radio.ChatBookTest
java -ea -cp android/build/test org.voyager.radio.TransferTest
```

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
