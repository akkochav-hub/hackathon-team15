#include "comms.h"
#include "config.h"
#include "haptics.h"
#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>

static WebServer server(HTTP_PORT);
static volatile unsigned long lastRequest = 0;
static int frontCm = -1;
static int upCm = -1;
static const char* pendingButton = nullptr;   // נשמר עד שהאפליקציה קוראת אותו
static bool wasConnected = false;

// "57" -> 57. מחזיר false אם זה לא מספר שלם בין 0 ל־255.
static bool parseByte(const String& s, uint8_t* out) {
  if (s.length() == 0 || s.length() > 3) return false;
  for (size_t i = 0; i < s.length(); i++) {
    if (!isDigit(s[i])) return false;
  }
  long v = s.toInt();
  if (v < 0 || v > 255) return false;
  *out = (uint8_t)v;
  return true;
}

static void appendCm(String& json, const char* key, int cm) {
  json += "\"";
  json += key;
  json += "\":";
  if (cm < 0) json += "null";
  else json += cm;
}

static void handleCane() {
  lastRequest = millis();

  if (server.hasArg("v")) {
    uint8_t v;
    if (parseByte(server.arg("v"), &v)) {
      if (v != hapticsByte()) Serial.printf("[cane] vibration %u\n", v);
      hapticsSetByte(v);
    } else {
      Serial.printf("[cane] bad v: %s\n", server.arg("v").c_str());   // הרטט לא משתנה
    }
  }

  String json = "{";
  appendCm(json, "front_cm", frontCm);
  json += ",";
  appendCm(json, "up_cm", upCm);
  json += ",\"button\":";
  if (pendingButton) {
    json += "\"";
    json += pendingButton;
    json += "\"";
    Serial.printf("[cane] button delivered: %s\n", pendingButton);
    pendingButton = nullptr;
  } else {
    json += "null";
  }
  json += "}";

  server.send(200, "application/json", json);
}

static void handleRoot() {
  String page = "SmartCane interface board, fw " FW_VERSION "\n";
  page += "Try: /cane?v=0   (v = vibration byte, 0-255)\n";
  server.send(200, "text/plain", page);
}

static void handleNotFound() {
  server.send(404, "text/plain", "Only /cane\n");
}

void commsBegin() {
  WiFi.persistent(false);
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);   // בלי חיסכון בחשמל: תשובה מהירה יותר
  WiFi.config(IPAddress(BOARD_IP), IPAddress(GATEWAY_IP), IPAddress(SUBNET_MASK));
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  Serial.printf("[wifi] connecting to %s ...\n", WIFI_SSID);

  server.on("/cane", HTTP_GET, handleCane);
  server.on("/", HTTP_GET, handleRoot);
  server.onNotFound(handleNotFound);
  server.begin();
}

void commsLoop() {
  bool connected = WiFi.status() == WL_CONNECTED;
  if (connected != wasConnected) {
    wasConnected = connected;
    if (connected) {
      Serial.printf("[wifi] connected, http://%s/cane\n", WiFi.localIP().toString().c_str());
    } else {
      Serial.println("[wifi] disconnected, retrying...");
    }
  }
  server.handleClient();
}

void commsSetFrontCm(int cm) { frontCm = cm; }
void commsSetUpCm(int cm) { upCm = cm; }

void commsPushButton(const char* kind) {
  pendingButton = kind;   // לחיצה חדשה מחליפה לחיצה שעוד לא נקראה
}

unsigned long commsLastRequestMs() { return lastRequest; }
