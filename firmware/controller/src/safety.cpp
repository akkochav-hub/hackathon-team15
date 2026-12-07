#include "safety.h"
#include "config.h"
#include "haptics.h"
#include <Arduino.h>

enum class Zone { Clear, Warn, Danger };

static int warnCm = DEFAULT_WARN_CM;
static int dangerCm = DEFAULT_DANGER_CM;
static int intensity = DEFAULT_INTENSITY;
static Zone zone = Zone::Clear;
static unsigned long lastWarn = 0;

void safetySetThresholds(int w, int d) {
  if (w > 0) warnCm = w;
  if (d > 0) dangerCm = d;
}
void safetySetIntensity(int i) { intensity = constrain(i, 0, 100); }
int safetyIntensity() { return intensity; }

bool safetyUpdate(int frontCm) {
  Zone z = Zone::Clear;
  if (frontCm > 0 && frontCm < dangerCm) z = Zone::Danger;
  else if (frontCm > 0 && frontCm < warnCm) z = Zone::Warn;

  bool entered = (zone == Zone::Clear && z != Zone::Clear);
  unsigned long now = millis();

  if (z == Zone::Danger && zone != Zone::Danger) {
    hapticsPlay(Motor::Front, VibePattern::Continuous, 100);
  } else if (z == Zone::Warn) {
    if (zone == Zone::Danger) hapticsPlay(Motor::Front, VibePattern::Stop, 0);
    if (zone != Zone::Warn || now - lastWarn >= WARN_REPEAT_MS) {
      hapticsPlay(Motor::Front, VibePattern::Triple, intensity);
      lastWarn = now;
    }
  } else if (z == Zone::Clear && zone == Zone::Danger) {
    hapticsPlay(Motor::Front, VibePattern::Stop, 0);
  }
  zone = z;
  return entered;
}
