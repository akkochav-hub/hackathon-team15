"""חישוב ותצוגה של תוצאות בדיקת המהירות. משותף לשני המקלטים."""

import time

TARGET_FPS = 2  # הקצב שתכננו: תמונה כל חצי שנייה


class Stats:
    def __init__(self):
        self.start = time.monotonic()
        self.frames = 0
        self.bytes = 0
        self.lost = 0
        self.last_seq = None
        self.gaps = []
        self.last_frame_t = None
        self.last_print = self.start

    def add_frame(self, size, seq=None):
        now = time.monotonic()
        self.frames += 1
        if seq is not None:
            self.bytes += size
            if self.last_seq is not None and seq > self.last_seq + 1:
                self.lost += seq - self.last_seq - 1
            self.last_seq = seq
        if self.last_frame_t is not None:
            self.gaps.append(now - self.last_frame_t)
        self.last_frame_t = now

    def add_bytes_only(self, n):
        self.bytes += n

    def elapsed(self):
        return max(time.monotonic() - self.start, 1e-9)

    def maybe_print(self):
        now = time.monotonic()
        if now - self.last_print >= 1:
            self.last_print = now
            print(f"  {self.elapsed():5.1f}s | {self.frames / self.elapsed():5.1f} תמונות/ש' "
                  f"| {self.bytes / 1024 / self.elapsed():7.1f} KB/s")

    def summary(self, name):
        el = self.elapsed()
        fps = self.frames / el
        print(f"\n===== תוצאה: {name} =====")
        print(f"זמן: {el:.1f} שניות")
        print(f"תמונות: {self.frames} ({fps:.2f} בשנייה)")
        print(f"קצב: {self.bytes / 1024 / el:.1f} KB/s")
        if self.lost:
            print(f"תמונות שאבדו: {self.lost}")
        if self.gaps:
            g = sorted(self.gaps)
            print(f"זמן בין תמונות: חציון {g[len(g) // 2] * 1000:.0f}ms, "
                  f"הגרוע ביותר {g[-1] * 1000:.0f}ms")
        verdict = "✅ מספיק" if fps >= TARGET_FPS else "❌ לא מספיק"
        print(f"מול היעד ({TARGET_FPS} תמונות בשנייה): {verdict}")
