"""מקבל את "התמונות" מה־ESP32 ב־Bluetooth Low Energy ומודד כמה עוברות בשנייה.

הרצה (במחשב עם Bluetooth):
    python receiver_ble.py [--seconds 20] [--frame-bytes 15000]

הערה: זה מודד BLE מול המחשב. מול טלפון הקצב יכול להיות שונה, אבל הסדר גודל דומה.
"""

import argparse
import asyncio
import time

from bleak import BleakClient, BleakScanner

from stats import Stats

DEVICE_NAME = "cane-speedtest"
DATA_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--seconds", type=float, default=20)
    ap.add_argument("--frame-bytes", type=int, default=15000,
                    help="חייב להיות זהה ל־FRAME_BYTES ב־test_config.h")
    args = ap.parse_args()

    print(f"מחפש את {DEVICE_NAME} ...")
    dev = await BleakScanner.find_device_by_name(DEVICE_NAME, timeout=15)
    if dev is None:
        print("לא נמצא. בדקו שה־ESP32 דולק ומריץ את בדיקת ה־BLE.")
        return

    stats = Stats()
    received = 0

    def on_data(_, data: bytearray):
        nonlocal received
        received += len(data)
        # כל FRAME_BYTES בתים שהגיעו = "תמונה" אחת
        while received >= args.frame_bytes:
            received -= args.frame_bytes
            stats.add_frame(args.frame_bytes)
        stats.add_bytes_only(len(data))
        stats.maybe_print()

    async with BleakClient(dev) as client:
        print(f"מחובר (MTU {client.mtu_size}). מודד {args.seconds:.0f} שניות.")
        await client.start_notify(DATA_UUID, on_data)
        await asyncio.sleep(args.seconds)
        await client.stop_notify(DATA_UUID)
    stats.summary("Bluetooth LE")


if __name__ == "__main__":
    asyncio.run(main())
