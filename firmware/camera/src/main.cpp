// המצלמה של המקל החכם (ESP32-CAM).
// פותחת רשת WiFi משלה (בלי נקודה חמה בטלפון), ומזרימה וידאו:
//   http://192.168.4.1/stream   וידאו רציף (MJPEG)
//   http://192.168.4.1/capture  תמונה בודדת
// מתחברים לרשת "SmartCane-CAM" מהמחשב/טלפון שמריץ את הזיהוי.
//
// חשמל: להזין מ־5V של הסוללה, עם קבל 100-470uF בין 5V ל־GND קרוב למודול,
// אחרת המודול מתאפס (Brownout) כשה־WiFi משדר.
#include <Arduino.h>
#include <WiFi.h>
#include "esp_camera.h"
#include "esp_http_server.h"
#include "camera.h"

#define AP_SSID "SmartCane-CAM"
#define AP_PASS "cane1234"      // לפחות 8 תווים

static const char* BOUNDARY = "frame";
static httpd_handle_t server = nullptr;

static esp_err_t captureHandler(httpd_req_t* req) {
  camera_fb_t* fb = esp_camera_fb_get();
  if (!fb) { httpd_resp_send_500(req); return ESP_FAIL; }
  httpd_resp_set_type(req, "image/jpeg");
  httpd_resp_set_hdr(req, "Access-Control-Allow-Origin", "*");
  esp_err_t res = httpd_resp_send(req, (const char*)fb->buf, fb->len);
  esp_camera_fb_return(fb);
  return res;
}

static esp_err_t streamHandler(httpd_req_t* req) {
  char header[64];
  httpd_resp_set_type(req, "multipart/x-mixed-replace;boundary=frame");
  httpd_resp_set_hdr(req, "Access-Control-Allow-Origin", "*");
  while (true) {
    camera_fb_t* fb = esp_camera_fb_get();
    if (!fb) { Serial.println("capture failed"); return ESP_FAIL; }
    int hlen = snprintf(header, sizeof(header),
                        "\r\n--%s\r\nContent-Type: image/jpeg\r\nContent-Length: %u\r\n\r\n",
                        BOUNDARY, (unsigned)fb->len);
    esp_err_t res = httpd_resp_send_chunk(req, header, hlen);
    if (res == ESP_OK) res = httpd_resp_send_chunk(req, (const char*)fb->buf, fb->len);
    esp_camera_fb_return(fb);
    if (res != ESP_OK) break;   // הלקוח התנתק
  }
  return ESP_OK;
}

static esp_err_t indexHandler(httpd_req_t* req) {
  static const char page[] =
      "<html><body style='margin:0;background:#000'>"
      "<img src='/stream' style='width:100%'></body></html>";
  httpd_resp_set_type(req, "text/html");
  return httpd_resp_send(req, page, sizeof(page) - 1);
}

static void startServer() {
  httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
  cfg.server_port = 80;
  if (httpd_start(&server, &cfg) != ESP_OK) { Serial.println("http start failed"); return; }
  httpd_uri_t idx = {"/", HTTP_GET, indexHandler, nullptr};
  httpd_uri_t cap = {"/capture", HTTP_GET, captureHandler, nullptr};
  httpd_uri_t str = {"/stream", HTTP_GET, streamHandler, nullptr};
  httpd_register_uri_handler(server, &idx);
  httpd_register_uri_handler(server, &cap);
  httpd_register_uri_handler(server, &str);
}

void setup() {
  Serial.begin(115200);
  if (!cameraBegin()) { Serial.println("stopping: no camera"); while (true) delay(1000); }
  WiFi.mode(WIFI_AP);
  WiFi.softAP(AP_SSID, AP_PASS);
  Serial.printf("WiFi: %s / %s\n", AP_SSID, AP_PASS);
  Serial.printf("stream: http://%s/stream\n", WiFi.softAPIP().toString().c_str());
  startServer();
}

void loop() { delay(1000); }
