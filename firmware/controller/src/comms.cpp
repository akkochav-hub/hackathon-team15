#include "comms.h"
#include "config.h"
#include "haptics.h"
#include "safety.h"
#include <Arduino.h>
#include <ArduinoJson.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>

static BLEServer* server = nullptr;
static BLECharacteristic* txChar = nullptr;
static volatile bool connected = false;
static volatile bool justConnected = false;
static volatile uint16_t connId = 0;
static unsigned long lastPing = 0;

// הודעות נכנסות מגיעות ב־task של ה־BLE: מעבירים אותן ל־loop דרך תור.
static const int RX_MAX = 256;
struct RxMsg { char text[RX_MAX]; };
static QueueHandle_t rxQueue;
static String rxBuffer;   // חיבור חבילות לשורות שלמות (משמש רק ב־callback)

static void sendLine(const String& line) {
  if (!connected || !txChar) return;
  String s = line + "\n";
  uint16_t mtu = server->getPeerMTU(connId);
  size_t chunk = (mtu > 23) ? mtu - 3 : 20;
  for (size_t off = 0; off < s.length(); off += chunk) {
    String part = s.substring(off, off + chunk);
    txChar->setValue((uint8_t*)part.c_str(), part.length());
    txChar->notify();
    delay(2);
  }
}

class ServerCb : public BLEServerCallbacks {
  void onConnect(BLEServer*, esp_ble_gatts_cb_param_t* param) override {
    connId = param->connect.conn_id;
    connected = true;
    justConnected = true;
    lastPing = millis();
    Serial.println("[ble] phone connected");
  }
  void onDisconnect(BLEServer* s) override {
    connected = false;
    Serial.println("[ble] phone disconnected");
    s->getAdvertising()->start();
  }
};

class RxCb : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto v = c->getValue();   // std::string בגרסה 2 של הליבה, String בגרסה 3
    for (size_t i = 0; i < v.length(); i++) {
      char ch = v[i];
      if (ch == '\n') {
        RxMsg m;
        strncpy(m.text, rxBuffer.c_str(), RX_MAX - 1);
        m.text[RX_MAX - 1] = 0;
        xQueueSend(rxQueue, &m, 0);
        rxBuffer = "";
      } else if (rxBuffer.length() < RX_MAX - 1) {
        rxBuffer += ch;
      }
    }
  }
};

void commsBegin() {
  rxQueue = xQueueCreate(8, sizeof(RxMsg));
  BLEDevice::init(BLE_NAME);
  BLEDevice::setMTU(185);
  server = BLEDevice::createServer();
  server->setCallbacks(new ServerCb());
  BLEService* svc = server->createService(NUS_SERVICE);
  txChar = svc->createCharacteristic(NUS_TX, BLECharacteristic::PROPERTY_NOTIFY);
  txChar->addDescriptor(new BLE2902());
  BLECharacteristic* rx = svc->createCharacteristic(
      NUS_RX, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  rx->setCallbacks(new RxCb());
  svc->start();
  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(NUS_SERVICE);
  adv->start();
  Serial.println("[ble] advertising as " BLE_NAME);
}

static void handleMessage(const char* text) {
  JsonDocument doc;
  if (deserializeJson(doc, text)) {
    Serial.printf("[ble] bad json: %s\n", text);
    return;
  }
  const char* type = doc["type"] | "";
  if (!strcmp(type, "ping")) {
    lastPing = millis();
    JsonDocument r;
    r["type"] = "pong";
    r["t"] = millis();
    String s; serializeJson(r, s); sendLine(s);
  } else if (!strcmp(type, "vibrate")) {
    VibePattern p = hapticsPatternFromString(doc["pattern"] | "short");
    int intensity = doc["intensity"] | safetyIntensity();
    const char* motor = doc["motor"] | "all";
    Motor m;
    if (hapticsMotorFromString(motor, &m)) hapticsPlay(m, p, intensity);
    else hapticsPlayAll(p, intensity);
  } else if (!strcmp(type, "config")) {
    safetySetThresholds(doc["warn_cm"] | 0, doc["danger_cm"] | 0);
    if (!doc["vibration"].isNull()) safetySetIntensity(doc["vibration"].as<int>());
    Serial.println("[ble] config updated");
  } else {
    Serial.printf("[ble] unknown: %s\n", text);
  }
}

void commsLoop() {
  if (justConnected) {
    justConnected = false;
    delay(300);   // לתת לטלפון זמן להירשם ל־notify
    JsonDocument d;
    d["type"] = "hello";
    d["proto"] = PROTO_VERSION;
    d["fw"] = FW_VERSION;
    JsonArray s = d["sensors"].to<JsonArray>();
    s.add("front");
    JsonArray m = d["motors"].to<JsonArray>();
    m.add("left"); m.add("right"); m.add("front");
    String out; serializeJson(d, out); sendLine(out);
  }
  RxMsg msg;
  while (xQueueReceive(rxQueue, &msg, 0) == pdTRUE) handleMessage(msg.text);
}

bool commsConnected() { return connected; }
bool commsAlive() { return connected && millis() - lastPing < PING_TIMEOUT_MS; }

void commsSendSensors(int frontCm) {
  JsonDocument d;
  d["type"] = "sensors";
  d["t"] = millis();
  if (frontCm > 0) d["front_cm"] = frontCm; else d["front_cm"] = nullptr;
  String s; serializeJson(d, s); sendLine(s);
}

void commsSendButton(const char* kind) {
  JsonDocument d;
  d["type"] = "button";
  d["t"] = millis();
  d["kind"] = kind;
  String s; serializeJson(d, s); sendLine(s);
}

void commsSendAlert(const char* kind, int distanceCm) {
  JsonDocument d;
  d["type"] = "alert";
  d["t"] = millis();
  d["kind"] = kind;
  d["distance_cm"] = distanceCm;
  String s; serializeJson(d, s); sendLine(s);
}
