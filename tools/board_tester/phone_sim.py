import json
import queue
import threading
import time
import tkinter as tk
from tkinter import scrolledtext, ttk
import urllib.request

ESP_PORT = 80
POLL_INTERVAL_MS = 100
LEVEL_NAMES = {0: "OFF", 1: "LOW", 2: "MED", 3: "HIGH"}


class PhoneClientTesterApp:
    def __init__(self, root: tk.Tk):
        self.root = root
        self.root.title("ISight Sync Client Tester (PC -> ESP32-C3)")
        self.root.geometry("820x620")

        self.log_queue = queue.Queue()
        self.lock = threading.Lock()
        self.motor_byte = 0
        self.req_in_flight = False
        self.ok_count = 0
        self.err_count = 0
        self.last_ok_ts = 0.0

        self._build_ui()
        self.root.protocol("WM_DELETE_WINDOW", self.root.destroy)
        self._poll_loop()
        self._refresh_logs()

    def _log(self, msg: str):
        ts = time.strftime("%H:%M:%S")
        self.log_queue.put(f"[{ts}] {msg}")

    def _build_ui(self):
        main = ttk.Frame(self.root, padding=10)
        main.pack(fill=tk.BOTH, expand=True)

        # --- Target & Connection Row ---
        top = ttk.LabelFrame(main, text="ESP32-C3 Target", padding=8)
        top.pack(fill=tk.X, pady=(0, 8))

        row = ttk.Frame(top)
        row.pack(fill=tk.X)

        ttk.Label(row, text="ESP32 IP:").pack(side=tk.LEFT)
        self.esp_ip_var = tk.StringVar(value="192.168.157.153")
        ttk.Entry(row, textvariable=self.esp_ip_var, width=18, font=("Consolas", 10)).pack(side=tk.LEFT, padx=6)

        self.polling_var = tk.BooleanVar(value=True)
        ttk.Checkbutton(
            row,
            text="Poll /sync (בטל כדי לדמות נתק -> בזז x3 + גיבוי)",
            variable=self.polling_var,
            command=self._on_poll_toggle,
        ).pack(side=tk.LEFT, padx=8)

        ttk.Button(row, text="Send Once", command=lambda: self._send_sync(log_result=True)).pack(side=tk.RIGHT)

        status_row = ttk.Frame(top)
        status_row.pack(fill=tk.X, pady=(8, 0))

        self.conn_badge = tk.Label(
            status_row, text="NOT CONNECTED", bg="#7f8c8d", fg="white",
            font=("Segoe UI", 10, "bold"), padx=10, pady=4
        )
        self.conn_badge.pack(side=tk.LEFT)

        self.url_preview = ttk.Label(
            status_row, text="  GET http://192.168.157.153/sync?motor_state=0", font=("Consolas", 9)
        )
        self.url_preview.pack(side=tk.LEFT, padx=6)

        self.stats_label = ttk.Label(status_row, text="OK: 0 | Err: 0")
        self.stats_label.pack(side=tk.RIGHT)

        # --- Middle Split ---
        mid = ttk.Frame(main)
        mid.pack(fill=tk.X, pady=(0, 8))

        # Left: Motors
        motor_frame = ttk.LabelFrame(mid, text="Motors (motor_state=0..255)", padding=10)
        motor_frame.pack(side=tk.LEFT, fill=tk.BOTH, expand=True, padx=(0, 6))

        self.motor_vars = []
        gpio_nums = [4, 5, 6, 7]
        for i in range(4):
            r = ttk.Frame(motor_frame)
            r.pack(fill=tk.X, pady=3)
            ttk.Label(r, text=f"M{i + 1} (GPIO {gpio_nums[i]}):", width=14).pack(side=tk.LEFT)
            var = tk.IntVar(value=0)
            self.motor_vars.append(var)
            for lvl in range(4):
                ttk.Radiobutton(
                    r, text=LEVEL_NAMES[lvl], value=lvl, variable=var, command=self._update_byte
                ).pack(side=tk.LEFT, padx=4)

        self.byte_label = ttk.Label(motor_frame, text="motor_state=0 | 0x00 | 0b00000000", font=("Consolas", 10, "bold"))
        self.byte_label.pack(anchor="w", pady=(8, 6))

        presets = ttk.Frame(motor_frame)
        presets.pack(fill=tk.X)
        ttk.Button(presets, text="All OFF (0)", command=lambda: self._set_preset(0, 0, 0, 0)).pack(side=tk.LEFT, padx=2)
        ttk.Button(presets, text="1-2-3-0 (108)", command=lambda: self._set_preset(1, 2, 3, 0)).pack(side=tk.LEFT, padx=2)
        ttk.Button(presets, text="All HIGH (255)", command=lambda: self._set_preset(3, 3, 3, 3)).pack(side=tk.LEFT, padx=2)

        # Right: Returned Telemetry
        telem_frame = ttk.LabelFrame(mid, text="ESP32 Telemetry (200 OK Response)", padding=10)
        telem_frame.pack(side=tk.RIGHT, fill=tk.BOTH, expand=True, padx=(6, 0))

        self.dist_label = tk.Label(
            telem_frame, text="Distance: -- cm", font=("Consolas", 14, "bold"),
            bg="#2c3e50", fg="white", pady=8
        )
        self.dist_label.pack(fill=tk.X, pady=(0, 8))

        badges = ttk.Frame(telem_frame)
        badges.pack(fill=tk.X, pady=(0, 8))

        self.btn_badge = tk.Label(badges, text="BUTTON: OFF", bg="#34495e", fg="white", font=("Segoe UI", 9, "bold"), pady=6)
        self.btn_badge.pack(side=tk.LEFT, expand=True, fill=tk.X, padx=(0, 4))

        self.sos_badge = tk.Label(badges, text="SOS: OFF", bg="#34495e", fg="white", font=("Segoe UI", 9, "bold"), pady=6)
        self.sos_badge.pack(side=tk.LEFT, expand=True, fill=tk.X, padx=4)

        self.fall_badge = tk.Label(badges, text="FALL: OFF", bg="#34495e", fg="white", font=("Segoe UI", 9, "bold"), pady=6)
        self.fall_badge.pack(side=tk.LEFT, expand=True, fill=tk.X, padx=(4, 0))

        self.raw_label = ttk.Label(telem_frame, text="Raw JSON: -", wraplength=340, font=("Consolas", 8))
        self.raw_label.pack(anchor="w")

        # --- Bottom: Log ---
        log_frame = ttk.LabelFrame(main, text="Live Log", padding=6)
        log_frame.pack(fill=tk.BOTH, expand=True)

        self.log_text = scrolledtext.ScrolledText(log_frame, height=11, font=("Consolas", 9), state=tk.DISABLED)
        self.log_text.pack(fill=tk.BOTH, expand=True)

    def _on_poll_toggle(self):
        state = "RESUMED" if self.polling_var.get() else "PAUSED (simulating disconnect)"
        self._log(f"Polling {state}")

    def _set_preset(self, m1, m2, m3, m4):
        for var, val in zip(self.motor_vars, (m1, m2, m3, m4)):
            var.set(val)
        self._update_byte()

    def _update_byte(self):
        m1, m2, m3, m4 = [v.get() for v in self.motor_vars]
        val = (m1 << 6) | (m2 << 4) | (m3 << 2) | m4
        with self.lock:
            self.motor_byte = val
        self.byte_label.config(text=f"motor_state={val} | 0x{val:02X} | 0b{val:08b}")
        self.url_preview.config(text=f"  GET http://{self.esp_ip_var.get().strip()}/sync?motor_state={val}")

    def _send_sync(self, log_result: bool = False):
        ip = self.esp_ip_var.get().strip()
        if not ip or self.req_in_flight:
            return
        self.req_in_flight = True

        with self.lock:
            val = self.motor_byte

        url = f"http://{ip}:{ESP_PORT}/sync?motor_state={val}"
        self.url_preview.config(text=f"  GET {url}")

        def worker():
            try:
                with urllib.request.urlopen(url, timeout=1.0) as resp:
                    body = resp.read().decode("utf-8", errors="replace")
                self.ok_count += 1
                self.last_ok_ts = time.monotonic()
                if log_result:
                    self._log(f"GET {url} -> {body}")
                self.root.after(0, lambda b=body: self._apply_response(b))
            except Exception as e:
                self.err_count += 1
                self._log(f"FAILED {url}: {e}")
            finally:
                self.req_in_flight = False

        threading.Thread(target=worker, daemon=True).start()

    def _apply_response(self, body: str):
        self.raw_label.config(text=f"Raw JSON: {body}")
        try:
            data = json.loads(body)
            if data.get("valid"):
                self.dist_label.config(text=f"Distance: {data['distance_cm']:.2f} cm", bg="#1e8449")
            else:
                self.dist_label.config(text="Distance: TIMEOUT (-1)", bg="#922b21")

            btn = bool(data.get("button_pressed", False))
            sos = bool(data.get("sos_state", False))
            fall = bool(data.get("fall_state", False))

            if btn:
                self._log("EVENT: button_pressed = true")

            self.btn_badge.config(text=f"BUTTON: {'PRESSED' if btn else 'OFF'}", bg="#2980b9" if btn else "#34495e")
            self.sos_badge.config(text=f"SOS: {'ACTIVE' if sos else 'OFF'}", bg="#c0392b" if sos else "#34495e")
            self.fall_badge.config(text=f"FALL: {'DETECTED' if fall else 'OFF'}", bg="#d35400" if fall else "#34495e")
        except Exception:
            pass

    def _poll_loop(self):
        if self.polling_var.get():
            self._send_sync(log_result=False)

        self.stats_label.config(text=f"OK: {self.ok_count} | Err: {self.err_count}")
        if self.last_ok_ts > 0 and (time.monotonic() - self.last_ok_ts) < 1.5:
            self.conn_badge.config(text="CONNECTED", bg="#27ae60")
        elif not self.polling_var.get():
            self.conn_badge.config(text="POLLING PAUSED", bg="#d35400")
        else:
            self.conn_badge.config(text="DISCONNECTED", bg="#c0392b")

        self.root.after(POLL_INTERVAL_MS, self._poll_loop)

    def _refresh_logs(self):
        while not self.log_queue.empty():
            line = self.log_queue.get_nowait()
            self.log_text.config(state=tk.NORMAL)
            self.log_text.insert(tk.END, line + "\n")
            self.log_text.see(tk.END)
            self.log_text.config(state=tk.DISABLED)
        self.root.after(100, self._refresh_logs)


if __name__ == "__main__":
    root = tk.Tk()
    PhoneClientTesterApp(root)
    root.mainloop()
