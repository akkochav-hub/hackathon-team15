// בדיקת WiFi: ה־ESP32 מתחבר לנקודה החמה, פותח WebSocket בפורט 81,
// ושולח "תמונות" בגודל FRAME_BYTES ללקוח שמתחבר.
#include <Arduino.h>
#include <WiFi.h>
#include <WebSocketsServer.h>
#include "test_config.h"

static WebSocketsServer ws(81);
static uint8_t frame[FRAME_BYTES];
static int client = -1;
static uint32_t seq = 0;
static unsigned long lastSend = 0;

static void onEvent(uint8_t num, WStype_t type, uint8_t*, size_t) {
  if (type == WStype_CONNECTED) {
    client = num;
    seq = 0;
    Serial.printf("client %u connected\n", num);
  } else if (type == WStype_DISCONNECTED && client == num) {
    client = -1;
    Serial.println("client disconnected");
  }
}

void setup() {
  Serial.begin(115200);
  for (size_t i = 0; i < FRAME_BYTES; i++) frame[i] = random(256);
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  Serial.print("connecting");
  while (WiFi.status() != WL_CONNECTED) { delay(300); Serial.print("."); }
  Serial.printf("\nIP: %s\nrun: python receiver_wifi.py %s\n",
                WiFi.localIP().toString().c_str(), WiFi.localIP().toString().c_str());
  ws.begin();
  ws.onEvent(onEvent);
}

void loop() {
  ws.loop();
  if (client < 0) return;
  unsigned long now = millis();
  if (TARGET_FPS > 0 && now - lastSend < 1000UL / TARGET_FPS) return;
  lastSend = now;
  uint32_t t = now;
  memcpy(frame, &seq, 4);      // 4 בתים: מספר תמונה
  memcpy(frame + 4, &t, 4);    // 4 בתים: זמן שליחה
  seq++;
  ws.sendBIN(client, frame, FRAME_BYTES);
}
