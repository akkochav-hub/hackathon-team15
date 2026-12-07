"""מקל מדומה – מתנהג כמו ה־ESP32, כדי לפתח את האפליקציה בלי חומרה.

מה הוא עושה:
- פותח שרת WebSocket (כמו המקל).
- כשאפליקציה מתחברת: שולח hello, ואחר כך מרחק קדמי כ־5 פעמים בשנייה.
- עובר כל כמה שניות בין תרחישים: דרך פנויה, מכשול רחוק, מכשול קרוב.
- התמונות לא כאן: הן מגיעות מהמצלמה (או מ־fake_camera.py).
- ההבדל מהבקר האמיתי: כאן WebSocket, שם BLE. ההודעות זהות.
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
import json
import time

import websockets

PROTO = 1
SENSORS_PERIOD = 0.2
PING_TIMEOUT = 3.0
SCENARIO_SECONDS = 5

# תרחישים: ערכי חיישנים שהמקל "מודד". None = אין מדידה.
SCENARIOS = [
    ("דרך פנויה", dict(front_cm=None)),
    ("מכשול רחוק", dict(front_cm=120)),
    ("מכשול קרוב", dict(front_cm=45)),
]
THRESHOLDS = dict(warn_cm=150, danger_cm=60)

START = time.monotonic()


def now_ms() -> int:
    return int((time.monotonic() - START) * 1000)


def local_alert(s: dict):
    """כמו safety בבקר: אזהרה כשהמכשול הקדמי מתחת לסף."""
    if s["front_cm"] is not None and s["front_cm"] < THRESHOLDS["warn_cm"]:
        return "front", s["front_cm"]
    return None


async def handle(ws):
    print("📱 אפליקציה התחברה")
    last_ping = time.monotonic()
    standalone = False
    await ws.send(json.dumps({"type": "hello", "proto": PROTO, "fw": "fake-0.2",
                              "sensors": ["front"], "motors": ["left", "right", "front"]}))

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
            elif kind == "vibrate":
                print(f"📳 רטט: מנוע {msg.get('motor', 'all')}, דפוס {msg.get('pattern', 'short')}")
            elif kind == "config":
                THRESHOLDS.update({k: v for k, v in msg.items() if k in THRESHOLDS})
                print("⚙️ config:", msg)
            else:
                print("⬅️ התקבל:", msg)

    async def sender():
        nonlocal standalone
        last_alert = None
        while True:
            name, s = SCENARIOS[int((time.monotonic() - START) // SCENARIO_SECONDS) % len(SCENARIOS)]
            await ws.send(json.dumps({"type": "sensors", "t": now_ms(), **s}))

            alert = local_alert(s)
            if alert and last_alert is None:  # כמו הבקר: רק בכניסה לאזור אזהרה
                print(f"📳 [{name}] אזהרה מקומית: {alert[0]}")
                await ws.send(json.dumps({"type": "alert", "t": now_ms(),
                                          "kind": alert[0], "distance_cm": alert[1]}))
            last_alert = alert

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
    print(f"🦯 בקר מדומה מאזין בפורט {args.port}")
    async with websockets.serve(lambda ws, *_: handle(ws), "0.0.0.0", args.port):
        await asyncio.Future()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        print("\nביי")
