// הבקר של המקל החכם.
// אזהרת מכשול קדמי עובדת תמיד, גם בלי טלפון.
// הטלפון מקבל מרחקים, אזהרות ולחיצות, ושולח פקודות רטט (שמאל/ימין לניווט).
#include <Arduino.h>
#include "config.h"
#include "sensors.h"
#include "haptics.h"
#include "button.h"
#include "safety.h"
#include "comms.h"

static unsigned long lastSensor = 0, lastSend = 0;
static int frontCm = -1;

void setup() {
  Serial.begin(115200);
  sensorsBegin();
  hapticsBegin();
  buttonBegin();
  commsBegin();
  hapticsPlayAll(VibePattern::Short, 60);   // "אני דולק"
  Serial.println("SmartCane controller ready");
}

void loop() {
  unsigned long now = millis();
  commsLoop();
  hapticsUpdate();

  if (now - lastSensor >= SENSOR_PERIOD_MS) {
    lastSensor = now;
    frontCm = sensorsReadFrontCm();
    if (safetyUpdate(frontCm) && commsConnected()) commsSendAlert("front", frontCm);
  }

  if (commsConnected() && now - lastSend >= SEND_PERIOD_MS) {
    lastSend = now;
    commsSendSensors(frontCm);
  }

  ButtonEvent b = buttonPoll();
  if (b != ButtonEvent::None) {
    Serial.printf("button: %s\n", buttonEventName(b));
    if (b == ButtonEvent::Sos) hapticsPlayAll(VibePattern::Triple, 100);   // אישור למשתמש
    else hapticsPlay(Motor::Front, VibePattern::Short, safetyIntensity());
    if (commsConnected()) commsSendButton(buttonEventName(b));
  }
}
