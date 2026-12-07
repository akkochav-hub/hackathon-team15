// המקל החכם – הלולאה הראשית.
// אזהרות מקומיות עובדות תמיד, גם בלי חיבור לטלפון.
#include <Arduino.h>
#include "config.h"
#include "sensors.h"
#include "camera.h"
#include "haptics.h"
#include "button.h"
#include "safety.h"
#include "comms.h"

static unsigned long lastSensors = 0;
static unsigned long lastFrame = 0;

void setup() {
  Serial.begin(115200);
  sensorsBegin();
  hapticsBegin();
  buttonBegin();
  cameraBegin();
  commsBegin();
}

void loop() {
  unsigned long now = millis();
  commsLoop();
  hapticsUpdate();

  if (now - lastSensors >= SENSORS_PERIOD_MS) {
    lastSensors = now;
    SensorReadings r = sensorsRead();
    const char* alert = safetyCheck(r);           // רוטט מקומית אם צריך
    if (commsConnected()) {
      commsSendSensors(r);
      if (alert) commsSendAlert(alert, -1);
    }
  }

  if (commsConnected() && now - lastFrame >= FRAME_PERIOD_MS && sensorsIsSteady()) {
    lastFrame = now;
    const uint8_t* jpeg; size_t len;
    if (cameraCapture(&jpeg, &len)) commsSendFrame(jpeg, len);
  }

  ButtonEvent b = buttonPoll();
  if (b != ButtonEvent::None) {
    if (commsConnected()) commsSendButton(buttonEventName(b));
    else if (b == ButtonEvent::Sos) hapticsPlay(VibePattern::Triple, 100); // TODO: מה עושים במצוקה בלי טלפון?
  }
}
