"""מקל מדומה – מתנהג כמו ה־ESP32, כדי לפתח את האפליקציה בלי חומרה.

מה הוא עושה:
- פותח שרת WebSocket (כמו המקל).
- כשאפליקציה מתחברת: שולח hello, ואחר כך חיישנים כ־10 פעמים בשנייה
  ותמונות מתיקיית samples כ־2 פעמים בשנייה.
- עובר כל כמה שניות בין תרחישים: דרך פנויה, מכשול קדימה, מכשול בגובה הראש, ירידה.
- מדפיס כל הודעה שמגיעה מהאפליקציה (vibrate, config...) ועונה pong על ping.
- אם אין ping במשך 3 שניות, מדפיס שהוא עובר למצב עצמאי (כמו המקל האמיתי).

הרצה:
    pip install -r requirements.txt
    python fake_cane.py                # פורט 81, כמו המקל
    python fake_cane.py --port 8181    # אם פורט 81 תפוס או חסום

מהאפליקציה מתחברים ל־ws://<כתובת המחשב>:<פורט>
הודעות לפי מסמך הממשק (interface.md).
"""

import argparse
import asyncio
import itertools
import json
import pathlib
import struct
import time

import websockets

PROTO = 1
SENSORS_PERIOD = 0.1
FRAME_PERIOD = 0.5
PING_TIMEOUT = 3.0
SCENARIO_SECONDS = 5

# תרחישים: ערכי חיישנים שהמקל "מודד". None = אין מדידה.
SCENARIOS = [
    ("דרך פנויה", dict(front_cm=300, head_cm=300, down_cm=40)),
    ("מכשול קדימה", dict(front_cm=80, head_cm=300, down_cm=40)),
    ("מכשול בגובה הראש", dict(front_cm=300, head_cm=90, down_cm=40)),
    ("ירידה / מדרגה", dict(front_cm=300, head_cm=300, down_cm=75)),
]
THRESHOLDS = dict(front_warn_cm=120, head_warn_cm=150, drop_warn_cm=15)
NORMAL_DOWN_CM = 40

START = time.monotonic()


def now_ms() -> int:
    return int((time.monotonic() - START) * 1000)


def local_alert(s: dict):
    """אותה לוגיקה כמו safety במקל: ירידה, ראש, קדימה."""
    if s["down_cm"] is not None and s["down_cm"] - NORMAL_DOWN_CM > THRESHOLDS["drop_warn_cm"]:
        return "drop", s["down_cm"]
    if s["head_cm"] is not None and s["head_cm"] < THRESHOLDS["head_warn_cm"]:
        return "head", s["head_cm"]
    if s["front_cm"] is not None and s["front_cm"] < THRESHOLDS["front_warn_cm"]:
        return "front", s["front_cm"]
    return None


async def handle(ws, samples):
    print("📱 אפליקציה התחברה")
    last_ping = time.monotonic()
    standalone = False
    await ws.send(json.dumps({"type": "hello", "proto": PROTO, "fw": "fake-0.1",
                              "sensors": ["front", "head", "down", "imu"],
                              "camera": bool(samples)}))

    async def receiver():
        nonlocal last_ping
        async for raw in ws:
            try:
                msg = json.loads(raw)
            except (TypeError, ValueError):
                print("⚠️ הודעה לא תקינה:", raw)
                continue
            kind = msg.get("type")
            if kind == "ping":
                last_ping = time.monotonic()
                await ws.send(json.dumps({"type": "pong", "t": now_ms()}))
            elif kind == "config":
                THRESHOLDS.update({k: v for k, v in msg.items() if k in THRESHOLDS})
                print("⚙️ config:", msg)
            else:
                print("⬅️ התקבל:", msg)

    async def sender():
        nonlocal standalone
        frames = itertools.cycle(samples) if samples else None
        next_frame = 0.0
        last_alert = None
        while True:
            name, s = SCENARIOS[int((time.monotonic() - START) // SCENARIO_SECONDS) % len(SCENARIOS)]
            s = dict(s, tilt_deg=30, battery=87)
            await ws.send(json.dumps({"type": "sensors", "t": now_ms(), **s}))

            alert = local_alert(s)
            if alert and alert != last_alert:
                print(f"📳 [{name}] אזהרה מקומית: {alert[0]}")
                await ws.send(json.dumps({"type": "alert", "t": now_ms(),
                                          "kind": alert[0], "distance_cm": alert[1]}))
            last_alert = alert

            if frames and time.monotonic() >= next_frame:
                next_frame = time.monotonic() + FRAME_PERIOD
                jpeg = next(frames).read_bytes()
                await ws.send(struct.pack("<I", now_ms() & 0xFFFFFFFF) + jpeg)

            silent = time.monotonic() - last_ping > PING_TIMEOUT
            if silent != standalone:
                standalone = silent
                print("🔌 אין ping – מצב עצמאי" if silent else "✅ ping חזר")
            await asyncio.sleep(SENSORS_PERIOD)

    tasks = [asyncio.create_task(receiver()), asyncio.create_task(sender())]
    done, pending = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
    for t in pending:
        t.cancel()
    for t in done:
        if t.exception() and not isinstance(t.exception(), websockets.ConnectionClosed):
            raise t.exception()
    print("📱 אפליקציה התנתקה")


async def main():
    ap = argparse.ArgumentParser(description="מקל מדומה")
    ap.add_argument("--port", type=int, default=81)
    args = ap.parse_args()
    samples = sorted(p for p in (pathlib.Path(__file__).parent / "samples").glob("*")
                     if p.suffix.lower() in (".jpg", ".jpeg"))
    print(f"🦯 מקל מדומה מאזין בפורט {args.port}. תמונות לדוגמה: {len(samples)}")
    async with websockets.serve(lambda ws, *_: handle(ws, samples), "0.0.0.0", args.port):
        await asyncio.Future()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        print("\nביי")
