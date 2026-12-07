#pragma once
// שלושה מנועי רטט. כל הדפוסים לא חוסמים: hapticsUpdate() בכל סיבוב של loop.
enum class Motor { Left = 0, Right = 1, Front = 2 };
enum class VibePattern { Short, Double, Triple, Continuous, Stop };

void hapticsBegin();
void hapticsPlay(Motor m, VibePattern p, int intensity /*0-100*/);
void hapticsPlayAll(VibePattern p, int intensity);
void hapticsUpdate();
bool hapticsIsBusy(Motor m);

VibePattern hapticsPatternFromString(const char* s);
bool hapticsMotorFromString(const char* s, Motor* out);   // "left"/"right"/"front"
