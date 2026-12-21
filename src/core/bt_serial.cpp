// Bluetooth Serial support implementation (owner: system-core-engineer).
// Conditionally compiled: only includes BluetoothSerial when VOYAGER_BT_ENABLED is defined.
// Without BT, this module still provides config persistence but the serial abstraction
// always routes to USB Serial.
#include "bt_serial.h"
#include "support_method.h"
#include <ArduinoJson.h>

#ifdef VOYAGER_BT_ENABLED
#include <BluetoothSerial.h>
#include <core/tasks.h>
// BluetoothSerial instance. Only initialized if bt_enabled is true at boot.
static BluetoothSerial SerialBT;
static bool bt_initialized = false;
#endif

// Global serial mode flag (Contract 6: volatile for cross-task visibility).
volatile BridgeSerialMode active_serial_mode = BRIDGE_SERIAL_USB;

static const char* BT_CONFIG_PATH = "/config/bt_config.json";

String get_default_bt_name()
{
    String mac = WiFi.macAddress();
    // Extract last 4 hex chars (MAC format: "AA:BB:CC:DD:EE:FF")
    if (mac.length() >= 5) {
        String suffix = mac.substring(mac.length() - 5);
        suffix.replace(":", "");
        suffix.toUpperCase();
        return "Voyager_" + suffix;
    }
    return "Voyager_ESP32";
}

BtConfig get_bt_config()
{
    BtConfig cfg;
    cfg.bt_name = get_default_bt_name();
    cfg.bt_enabled = false;

    String content;
    if (!read_file(BT_CONFIG_PATH, content))
        return cfg;

    JsonDocument doc;
    if (deserializeJson(doc, content))
        return cfg;

    if (doc["bt_name"].is<const char*>()) {
        String name = doc["bt_name"].as<const char*>();
        if (name.length() > 0 && name.length() <= 32)
            cfg.bt_name = name;
    }
    if (doc["bt_enabled"].is<bool>())
        cfg.bt_enabled = doc["bt_enabled"].as<bool>();

    return cfg;
}

bool save_bt_config(const BtConfig& cfg)
{
    JsonDocument doc;
    doc["bt_name"] = cfg.bt_name;
    doc["bt_enabled"] = cfg.bt_enabled;
    String content;
    serializeJson(doc, content);
    return write_file_atomic(BT_CONFIG_PATH, content);
}

void init_bt_serial()
{
#ifdef VOYAGER_BT_ENABLED
    BtConfig cfg = get_bt_config();
    serial_print("BT config: name=" + cfg.bt_name + " enabled=" + String(cfg.bt_enabled ? "true" : "false"));
    // BT is NOT auto-started at boot to save RAM. Use start_bt_serial() on demand.
    serial_print("Bluetooth available but not started (use enable_bt command)");
#else
    serial_print("Bluetooth support not compiled (VOYAGER_BT_ENABLED not defined)");
#endif
}

bool start_bt_serial()
{
#ifdef VOYAGER_BT_ENABLED
    if (bt_initialized) {
        serial_print("BluetoothSerial already running");
        return true;
    }

    BtConfig cfg = get_bt_config();
    serial_print("Starting BluetoothSerial: " + cfg.bt_name);

    SerialBT.enableSSP();
    if (SerialBT.begin(cfg.bt_name)) {
        bt_initialized = true;
        // Save enabled state so get_bt_config reports correct status
        cfg.bt_enabled = true;
#ifndef VOYAGER_COMPANION
        save_bt_config(cfg);
#endif
        serial_print("BluetoothSerial started successfully");
        return true;
    } else {
        serial_print("ERROR: BluetoothSerial.begin() failed");
        return false;
    }
#else
    serial_print("ERROR: Bluetooth not compiled (VOYAGER_BT_ENABLED not defined)");
    return false;
#endif
}

bool stop_bt_serial()
{
#ifdef VOYAGER_BT_ENABLED
    if (!bt_initialized) {
        serial_print("BluetoothSerial not running");
        return false;
    }

    SerialBT.end();
    bt_initialized = false;

    BtConfig cfg = get_bt_config();
    cfg.bt_enabled = false;
    save_bt_config(cfg);

    serial_print("BluetoothSerial stopped");
    return true;
#else
    return false;
#endif
}

bool bt_is_running()
{
#ifdef VOYAGER_BT_ENABLED
    return bt_initialized;
#else
    return false;
#endif
}

bool bt_is_connected()
{
#ifdef VOYAGER_BT_ENABLED
    if (!bt_initialized)
        return false;
    return SerialBT.connected();
#else
    return false;
#endif
}

bool bt_is_available()
{
#ifdef VOYAGER_BT_ENABLED
    return true;   // BT support compiled in
#else
    return false;  // BT support not compiled
#endif
}

// Stream abstraction: route to USB Serial or BluetoothSerial based on active mode.
// When VOYAGER_BT_ENABLED is not defined, always uses USB Serial.

int active_serial_available()
{
#ifdef VOYAGER_BT_ENABLED
    if (active_serial_mode == BRIDGE_SERIAL_BT && bt_initialized)
        return SerialBT.available();
#endif
    return Serial.available();
}

int active_serial_read()
{
#ifdef VOYAGER_BT_ENABLED
    if (active_serial_mode == BRIDGE_SERIAL_BT && bt_initialized)
        return SerialBT.read();
#endif
    return Serial.read();
}

size_t active_serial_write(const uint8_t* buf, size_t len)
{
#ifdef VOYAGER_BT_ENABLED
    if (active_serial_mode == BRIDGE_SERIAL_BT && bt_initialized)
        return SerialBT.write(buf, len);
#endif
    return Serial.write(buf, len);
}

size_t active_serial_write(const char* str)
{
#ifdef VOYAGER_BT_ENABLED
    if (active_serial_mode == BRIDGE_SERIAL_BT && bt_initialized)
        return SerialBT.write((const uint8_t*)str, strlen(str));
#endif
    return Serial.write(str);
}

size_t active_serial_print(const String& str)
{
#ifdef VOYAGER_BT_ENABLED
    if (active_serial_mode == BRIDGE_SERIAL_BT && bt_initialized)
        return SerialBT.print(str);
#endif
    return Serial.print(str);
}

#ifdef VOYAGER_COMPANION
#include <web/web_server.h>
#include "gps_fix.h"
static GpsFix gps;
#ifndef VOYAGER_GPS_BAUD
#define VOYAGER_GPS_BAUD 9600
#endif

// Each write is one SPP queue item, even when RX and TX tasks report together.
void companion_send(String line)
{
    if (!SerialBT.hasClient()) return;
    line += '\n';
    SerialBT.write((const uint8_t*)line.c_str(), line.length());
}

static void accept_request(const char* line)
{
    JsonDocument request;
    if (deserializeJson(request, line)) {
        companion_send(R"({"error":"Invalid request"})");
        return;
    }
    // Local SPP query only. The phone controls consent, audience and expiry.
    if (request["gps"] == true) {
        JsonDocument response;
        response["gps"] = gps.fresh(millis());
        if (response["gps"].as<bool>()) {
            response["lat"] = gps.lat;
            response["lon"] = gps.lon;
        }
        String json;
        serializeJson(response,json);
        companion_send(json);
        return;
    }
    JsonDocument inner, envelope;
    String body;
    const bool file = request["file"].is<const char*>();
    const bool sos = request["sos"] | false;
    const char* group = request["group"] | "";
    if (file) {
        // File frames have end-to-end acknowledgments between phones.
        envelope["file"] = request["file"];
    } else {
        if (!request["id"].is<uint32_t>() || !request["id"].as<uint32_t>() ||
            (!sos && (!request["text"].is<const char*>() || !request["text"].as<const char*>()[0])) ||
            strlen(group) > 16) {
            companion_send(R"({"error":"Invalid chat request"})");
            return;
        }
        inner["pack_type"] = sos ? "action" : "msg";
        inner["data"] = sos ? "sos" : request["text"].as<const char*>();
        if (*group && !sos) inner["group"] = group;
        serializeJson(inner, body);
        envelope["data"] = body;
        envelope["mac"] = WiFi.macAddress();
        envelope["name"] = get_username();
    }
    if (measureJson(envelope) > LORA_MAX_PAYLOAD) {
        companion_send(R"({"error":"Message too long for LoRa. Shorten it and retry."})");
        return;
    }
    QueueParam* packet = new (std::nothrow) QueueParam();
    if (packet) {
        packet->id = file ? 0 : request["id"].as<uint32_t>();
        packet->no_ack = file || (*group && !sos);
        packet->type = LORA_MSG;
        serializeJson(envelope, packet->message);
        if (!inner.overflowed() && !envelope.overflowed() &&
            (file || body.length() == measureJson(inner)) && packet->message.length() == measureJson(envelope) &&
            xQueueSend(send_packets, &packet, 0) == pdTRUE) return;
        delete packet;
    }
    companion_send(R"({"error":"Radio queue busy. Retry later."})");
}

void companion_task(void*)
{
    Serial2.begin(VOYAGER_GPS_BAUD, SERIAL_8N1, 16, 17);
    char line[481];
    size_t used = 0;
    for (;;) {
        uint32_t now = millis();
        gps.fresh(now);
        for (int n=0; n<128 && Serial2.available(); ++n) gps.feed(Serial2.read(),now);
        if (!SerialBT.hasClient()) {
            used = 0;
            while (SerialBT.available()) SerialBT.read();
        }
        while (SerialBT.hasClient() && SerialBT.available()) {
            int c = SerialBT.read();
            if (c < 0) break;
            if (c == '\n') {
                if (used < sizeof(line)) {
                    line[used] = 0;
                    accept_request(line);
                } else {
                    companion_send(R"({"error":"Request too long"})");
                }
                used = 0;
            } else if (used < sizeof(line)) {
                line[used++] = (char)c;
            }
        }
        vTaskDelay(pdMS_TO_TICKS(10));
    }
}
#endif
