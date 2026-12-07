// לוח הממשק של המקל החכם (ESP32 DevKit), לפי docs/interface.md גרסה 3.1.
//
// מתחבר לרשת של לוח המצלמה (SmartCane-CAM) בכתובת 192.168.4.2,
// ועונה לאפליקציה ב־GET /cane?v=<בייט רטט>:
//   - מפעיל 4 מנועי רטט לפי הבייט,
//   - מחזיר את המרחק מהאולטרסוני ואת לחיצת הכפתור האחרונה.
// בטיחות: אם לא הגיעה פנייה 2 שניות, מכבה את כל המנועים.
// הלוח רק מבצע ומדווח. כל ההחלטות (מה להרגיש, מה להגיד) באפליקציה.
#include <Arduino.h>
#include "config.h"
#include "sensors.h"
#include "haptics.h"
#include "button.h"
#include "comms.h"

static unsigned long lastSensor = 0;

void setup() {
  Serial.begin(115200);
  sensorsBegin();
  hapticsBegin();
  buttonBegin();
  hapticsStartupBuzz();   // "אני דולק"
  commsBegin();
  Serial.println("SmartCane interface board " FW_VERSION " ready");
}

void loop() {
  unsigned long now = millis();
  commsLoop();

  // מרחק
  if (now - lastSensor >= SENSOR_PERIOD_MS) {
    lastSensor = now;
    commsSetFrontCm(sensorsReadFrontCm());
    // ❓ החיישן השני (up_cm): כשיוחלט הכיוון, מוסיפים כאן. עד אז נשלח null.
  }

  // כפתור
  ButtonEvent b = buttonPoll();
  if (b != ButtonEvent::None) {
    Serial.printf("[button] %s\n", buttonEventName(b));
    commsPushButton(buttonEventName(b));
  }

  // בטיחות: בלי פנייה מהאפליקציה 2 שניות -> מכבים את המנועים
  unsigned long last = commsLastRequestMs();
  if (hapticsByte() != 0 && last != 0 && millis() - last > WATCHDOG_MS) {
    hapticsOff();
    Serial.println("[safety] no request for 2 s, motors off");
  }
}
