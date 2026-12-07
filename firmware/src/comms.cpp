#include "comms.h"
#include "config.h"
#include "haptics.h"
#include "safety.h"
#include <Arduino.h>

void commsBegin() {
  // TODO: WiFi.begin(WIFI_SSID, WIFI_PASS), MDNS.begin(MDNS_NAME),
  //       שרת WebSocket ב־WS_PORT. בחיבור: לשלוח hello.
  //       הודעות נכנסות: vibrate -> hapticsPlay, config -> safetySetThresholds,
  //       calibrate, ping -> pong.
}

void commsLoop() { /* TODO */ }
bool commsConnected() { return false; }
void commsSendSensors(const SensorReadings& r) { /* TODO: JSON type=sensors */ }
void commsSendFrame(const uint8_t* jpeg, size_t len) { /* TODO: בינארי: 4 בתים t + JPEG */ }
void commsSendButton(const char* kind) { /* TODO */ }
void commsSendAlert(const char* kind, int distance_cm) { /* TODO */ }
