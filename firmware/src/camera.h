#pragma once
#include <stddef.h>
#include <stdint.h>
bool cameraBegin();
// מצלם JPEG. מחזיר false אם אין תמונה. המצביע תקף עד הקריאה הבאה.
bool cameraCapture(const uint8_t** data, size_t* len);
