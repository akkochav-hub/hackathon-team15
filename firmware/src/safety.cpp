#include "safety.h"
#include "config.h"

static int frontWarn = DEFAULT_FRONT_WARN_CM;
static int headWarn  = DEFAULT_HEAD_WARN_CM;
static int dropWarn  = DEFAULT_DROP_WARN_CM;

void safetySetThresholds(int f, int h, int d) { frontWarn = f; headWarn = h; dropWarn = d; }

const char* safetyCheck(const SensorReadings& r) {
  // TODO: סדר עדיפויות: drop, head, front. לא לחזור על אותה אזהרה כל 100ms.
  return nullptr;
}
