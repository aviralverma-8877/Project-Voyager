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
The script signs android/build/Voyager.apk with the local Android debug key.
Install it on the phone, pair Voyager_XXXX in Bluetooth settings, tap Connect,
grant Nearby devices access if prompted and select the paired node.

## Use two or more phones

Install version 1.4 on each phone and update each Voyager to the matching
Bluetooth build. Keep the app open during transfers. Pair each phone with
its own board. All nodes must use matching radio settings.

- **Chats** lists General and joined groups with previews and unread counts.
  Tap a row to open the conversation. Back returns to the list. Long-press
  a group row to leave. Joined names persist. Drafts and the last 150 messages
  per conversation stay in memory during the session.
- **General** displays ungrouped messages and SOS alerts. Double checks mean
  a peer radio acknowledged the packet. They do not indicate a read receipt.
- **+** joins a case-sensitive group. Enter the same name on each phone
  using up to 16 letters, digits, underscores or hyphens. A single check
  means the local radio broadcast the message. Groups have no delivery ACK.
- Tap the **paperclip** in a conversation for files, photos, location and SOS.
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
  Files and recordings are public across groups and use the existing file
  transfer firmware. There is no live call or private audio channel.
- **Share location** requests a fresh fix and shows coordinates for confirmation.
  Enable precise location for offline GPS. The approximate alternative needs
  a network location provider. Tap received coordinates to open a map app.
  Map tiles may require connectivity or a previous download.
- **Broadcast SOS** sends a Voyager SOS to all groups after confirmation.
  It does not share location or contact emergency services.
- **Send file** accepts files up to 4 MiB. **Compress and send photo** makes
  a reduced JPEG copy before sending. Choose Send after reviewing the size.
  Nearby companion phones see an offer regardless of group. Use one receiver
  per transfer. Have only the intended phone respond, since an early decline
  can cancel the offer. Accept only files you expect.
- Progress shows bytes per second and estimated time remaining. Use
  **Cancel transfer** to stop. After interruption, reoffer the identical
  file and accept it again. The receiver resumes from its cached partial
  copy if Android has retained it. Keep files small because LoRa is slow.
- The receiving phone checks SHA-256 before saving. Android 10+ saves to
  Downloads. Android 8 and 9 prompt for a destination. A verification receipt
  confirms the bytes arrived. Check the receiver for final save status.

**Privacy:** The ESP32 SPP server automatically accepts pairing and has no
application access control. LoRa traffic is plaintext. Group names filter
the app display only. Nearby radios can read files, coordinates and messages.
Sender identities are unverified. Use in a trusted setting.

## Verify

Run the transport tests from the repository root with a JDK on PATH.

```powershell
javac -d android/build/test android/src/Transfer.java android/test/TransferTest.java android/src/ChatBook.java android/test/ChatBookTest.java
java -ea -cp android/build/test org.voyager.radio.ChatBookTest
java -ea -cp android/build/test org.voyager.radio.TransferTest
```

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
receiver. D carries up to 144 binary bytes encoded as URL-safe Base64.
F confirms verification and X cancels. The sender retries up to six times.
