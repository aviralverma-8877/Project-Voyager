# Voyager Bluetooth chat

Use an original ESP32 with Bluetooth Classic and 4 MB flash. Choose the v1 or v2
pin map for your hardware. These dedicated builds run chat, OLED and buttons.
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

## Check the link

Send a short message to a second Voyager on matching radio settings.
Confirm the second node displays the text, the phone reports a peer ACK,
and a reply appears on the phone. Switch off the peer and check the no-ACK
result after retries. Disconnect and reconnect the phone to check recovery.
The app keeps a temporary history while open. A peer ACK confirms radio
reception only. The ESP32 SPP server has no application access control and
automatically accepts pairing. Use in a trusted setting. LoRa chat is plaintext.

## Protocol

The phone opens the standard RFCOMM SPP UUID and sends one UTF-8 JSON line
at a time, for example `{"id":42,"text":"Hello"}`. Use a positive integer ID.
The board limits input to 480 bytes before LF and the encoded Voyager envelope
to 251 bytes. It generates the sender identity and accepts text only.
Replies use the existing tx_started, tx_result and lora_rx WebSocket event
formats, one JSON object per line. An error object contains an error string.
The app displays chat and incoming SOS messages.
