#pragma once
enum class VibePattern { Short, Double, Triple, Continuous, Stop };
void hapticsBegin();
void hapticsPlay(VibePattern p, int intensity /*0-100*/);
void hapticsUpdate();   // לקרוא בכל סיבוב של loop
VibePattern hapticsFromString(const char* s);
