---
name: voyager-build
description: How to build, size-check and package Project Voyager firmware and filesystem with PlatformIO. Use before claiming any firmware or web UI change compiles or is ready.
---

# Building Project Voyager

PlatformIO is not on PATH on this machine. Use the full path:

```bash
PIO=~/.platformio/penv/bin/pio
```

## Compile gate (required for every firmware change)

```bash
$PIO run -e esp_lora_v1
$PIO run -e esp_lora_v2
```
When several agents build at the same time, give each one its own build directory:
`PLATFORMIO_BUILD_DIR=.pio/build-<your-agent-name> $PIO run -e esp_lora_v1`.
Don't change `lib_deps` (that belongs to build-release-engineer) and don't delete `.pio/libdeps`.
Both must pass. If you change `platformio.ini` build flags or pins, both boards matter
because the pin maps differ.

Report the RAM/Flash usage lines that both builds print. Compare them with the numbers
from before your change. More than about 2% growth in RAM is worth calling out.

## Filesystem image

```bash
$PIO run -e esp_lora_v1 -t buildfs     # packs data/ into littlefs.bin
```
Edit web assets and configuration directly in `data/`. PlatformIO packs this directory into LittleFS.

JavaScript syntax check and test runner: use the JavaScriptCore shell that ships with macOS.
```bash
JSC=/System/Library/Frameworks/JavaScriptCore.framework/Versions/A/Helpers/jsc
node --check data/script.js && node --check data/lib.js
# web unit tests (JavaScriptCore harness):
bash test/web/run.sh
```

## Web flasher packaging

`python3 scripts/build_webflash.py` builds both boards and the filesystem, then copies
the binaries into `webflash/`. Run it only when you're preparing a release. The
binaries it creates are committed.

## Don't

- Don't run `upload`, `uploadfs` or `erase`. There may not be a board attached, and
  flashing is the user's decision.
- Don't commit `.pio/`.
