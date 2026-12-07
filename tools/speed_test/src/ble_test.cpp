// בדיקת Bluetooth Low Energy: ה־ESP32 מפרסם את עצמו בשם "cane-speedtest",
// ושולח "תמונות" בגודל FRAME_BYTES כרצף של notifications.
#include <Arduino.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>
#include "test_config.h"

#define SERVICE_UUID "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
#define DATA_UUID    "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

static BLECharacteristic* dataChar = nullptr;
static volatile bool connected = false;
static uint8_t frame[FRAME_BYTES];
static uint32_t seq = 0;
static unsigned long lastSend = 0;

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer*) override { connected = true; seq = 0; Serial.println("client connected"); }
  void onDisconnect(BLEServer* s) override {
    connected = false;
    Serial.println("client disconnected");
    s->getAdvertising()->start();
  }
};

void setup() {
  Serial.begin(115200);
  for (size_t i = 0; i < FRAME_BYTES; i++) frame[i] = random(256);
  BLEDevice::init("cane-speedtest");
  BLEDevice::setMTU(517);
  BLEServer* server = BLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());
  BLEService* service = server->createService(SERVICE_UUID);
  dataChar = service->createCharacteristic(DATA_UUID, BLECharacteristic::PROPERTY_NOTIFY);
  dataChar->addDescriptor(new BLE2902());
  service->start();
  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->start();
  Serial.println("advertising as cane-speedtest\nrun: python receiver_ble.py");
}

void loop() {
  if (!connected) { delay(50); return; }
  unsigned long now = millis();
  if (TARGET_FPS > 0 && now - lastSend < 1000UL / TARGET_FPS) return;
  lastSend = now;
  uint32_t t = now;
  memcpy(frame, &seq, 4);
  memcpy(frame + 4, &t, 4);
  seq++;
  for (size_t off = 0; off < FRAME_BYTES && connected; off += BLE_CHUNK) {
    size_t n = min((size_t)BLE_CHUNK, (size_t)(FRAME_BYTES - off));
    dataChar->setValue(frame + off, n);
    dataChar->notify();
    delay(BLE_GAP_MS);
  }
}
