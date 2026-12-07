"""מקבל את "התמונות" מה־ESP32 ב־WiFi ומודד כמה מגיעות בשנייה.

הרצה (המחשב מחובר לאותה נקודה חמה כמו ה־ESP32):
    python receiver_wifi.py <IP של ה־ESP32> [--seconds 20]
"""

import argparse
import asyncio
import struct
import time

import websockets

from stats import Stats


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ip")
    ap.add_argument("--port", type=int, default=81)
    ap.add_argument("--seconds", type=float, default=20)
    args = ap.parse_args()

    url = f"ws://{args.ip}:{args.port}"
    print(f"מתחבר ל־{url} ...")
    stats = Stats()
    async with websockets.connect(url, max_size=None) as ws:
        print(f"מחובר. מודד {args.seconds:.0f} שניות.")
        end = time.monotonic() + args.seconds
        while time.monotonic() < end:
            try:
                msg = await asyncio.wait_for(ws.recv(), timeout=end - time.monotonic())
            except asyncio.TimeoutError:
                break
            if isinstance(msg, (bytes, bytearray)) and len(msg) >= 4:
                seq = struct.unpack_from("<I", msg, 0)[0]
                stats.add_frame(len(msg), seq)
                stats.maybe_print()
    stats.summary("WiFi")


if __name__ == "__main__":
    asyncio.run(main())
