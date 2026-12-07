#include "button.h"
#include "config.h"
#include <Arduino.h>

void buttonBegin() { pinMode(PIN_BUTTON, INPUT_PULLUP); }

ButtonEvent buttonPoll() {
  // TODO: debounce ומדידת משך הלחיצה (BUTTON_LONG_MS, BUTTON_SOS_MS)
  return ButtonEvent::None;
}

const char* buttonEventName(ButtonEvent e) {
  switch (e) {
    case ButtonEvent::Short: return "short";
    case ButtonEvent::Long:  return "long";
    case ButtonEvent::Sos:   return "sos";
    default:                 return "";
  }
}
