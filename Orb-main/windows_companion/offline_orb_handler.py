#!/usr/bin/env python3
"""
Offline Orb — Windows Desktop Handler (LAN Companion)

Connects over your local Wi-Fi network to Offline Orb on Android using
mDNS auto-discovery (_offlineorb._tcp.local.) or direct IP:Port, signs all
requests with HMAC-SHA256 + timestamp + nonce replay protection, and lets you
toggle app network isolation directly from Windows.

Requires only Python 3.9+ standard library (tkinter included on Windows).
Optional enhancements: `pip install -r requirements.txt` for python-zeroconf
and Windows system tray support (pystray + pillow).
"""

from __future__ import annotations

import hashlib
import hmac
import ipaddress
import json
import math
import os
import secrets
import socket
import struct
import sys
import threading
import time
import tkinter as tk
from tkinter import ttk
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

try:
    from zeroconf import ServiceBrowser, ServiceListener, Zeroconf  # type: ignore
    HAS_ZEROCONF = True
except Exception:
    HAS_ZEROCONF = False

try:
    import pystray  # type: ignore
    from PIL import Image, ImageDraw  # type: ignore
    HAS_TRAY = True
except Exception:
    HAS_TRAY = False


APP_TITLE = "Offline Orb — Windows Handler"
DEFAULT_PORT = 8765
SERVICE_TYPE = "_offlineorb._tcp.local."
CONFIG_PATH = Path.home() / ".offline_orb_handler.json"

BG_BLACK = "#000000"
BG_SURFACE = "#111116"
BG_CARD = "#16161D"
BG_INPUT = "#1C1C24"
BORDER_SUBTLE = "#262632"
TEXT_PRIMARY = "#F4F4F8"
TEXT_SECONDARY = "#A2A2B4"
TEXT_MUTED = "#6D6D80"
ORB_AMBER = "#FFB703"
ORB_ORANGE = "#FB8500"
ORB_RED = "#FF4D4D"
ORB_CYAN = "#55C2FF"
ORB_BLUE = "#4A9DFF"

COOL_COLORS = ["#3B5BFF", "#4A9DFF", "#55C2FF", "#7F9BFF", "#B07BFF", "#E070F0"]
WARM_COLORS = ["#3A2FB0", "#8B3BD0", "#E8408F", "#FF6A55", "#FF8A1F", "#FFC14A"]


def is_private_lan_host(host: str) -> bool:
    """Restrict signed secret transmission to local LAN/loopback hosts."""
    host = host.strip()
    if not host:
        return False
    if host.lower() == "localhost":
        return True
    try:
        ip = ipaddress.ip_address(host)
        return ip.is_private or ip.is_loopback or ip.is_link_local
    except ValueError:
        if host.lower().endswith(".local"):
            return True
        try:
            resolved = socket.gethostbyname(host)
            ip = ipaddress.ip_address(resolved)
            return ip.is_private or ip.is_loopback or ip.is_link_local
        except Exception:
            return False


def build_signed_headers(secret_hex: str, method: str, path: str, body: str) -> Dict[str, str]:
    ts = str(int(time.time()))
    nonce = secrets.token_hex(12)
    canonical = f"{method.upper()}\n{path}\n{ts}\n{nonce}\n{body}"
    sig = hmac.new(
        secret_hex.encode("utf-8"),
        canonical.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()
    return {
        "X-Orb-Timestamp": ts,
        "X-Orb-Nonce": nonce,
        "X-Orb-Signature": sig,
        "Content-Type": "application/json",
    }


def _decode_dns_name(packet: bytes, offset: int) -> Tuple[str, int]:
    labels: List[str] = []
    jumped = False
    original_next = offset
    visited = set()
    while offset < len(packet):
        if offset in visited:
            break
        visited.add(offset)
        length = packet[offset]
        if length == 0:
            offset += 1
            if not jumped:
                original_next = offset
            break
        if (length & 0xC0) == 0xC0:
            if offset + 1 >= len(packet):
                break
            pointer = ((length & 0x3F) << 8) | packet[offset + 1]
            if not jumped:
                original_next = offset + 2
            offset = pointer
            jumped = True
        else:
            offset += 1
            label_bytes = packet[offset : offset + length]
            labels.append(label_bytes.decode("utf-8", errors="ignore"))
            offset += length
            if not jumped:
                original_next = offset
    return ".".join(labels) + ("" if not labels else "."), original_next


def _encode_mdns_query(service_type: str) -> bytes:
    header = struct.pack(">HHHHHH", 0, 0, 1, 0, 0, 0)
    parts = [p for p in service_type.strip(".").split(".") if p]
    qname = b"".join(bytes([len(p)]) + p.encode("utf-8") for p in parts) + b"\x00"
    # QTYPE PTR (12), QCLASS IN (1) | QU unicast-response bit (0x8000)
    question = qname + struct.pack(">HH", 12, 0x8001)
    return header + question


def discover_via_stdlib_mdns(timeout_sec: float = 2.0) -> List[Tuple[str, int, str]]:
    """Pure-Python mDNS PTR+SRV+A query over 224.0.0.251:5353 (no pip dependencies)."""
    found_a: Dict[str, str] = {}
    found_srv: List[Tuple[str, int, str]] = []

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.settimeout(0.35)
        sock.bind(("", 0))
        query = _encode_mdns_query(SERVICE_TYPE)
        sock.sendto(query, ("224.0.0.251", 5353))

        deadline = time.time() + timeout_sec
        while time.time() < deadline:
            try:
                data, addr = sock.recvfrom(4096)
            except socket.timeout:
                continue
            except Exception:
                break
            if len(data) < 12:
                continue
            _, _, qdcount, ancount, nscount, arcount = struct.unpack(">HHHHHH", data[:12])
            pos = 12
            for _ in range(qdcount):
                _, pos = _decode_dns_name(data, pos)
                pos += 4
            total_rr = ancount + nscount + arcount
            for _ in range(total_rr):
                if pos >= len(data):
                    break
                name, pos = _decode_dns_name(data, pos)
                if pos + 10 > len(data):
                    break
                rtype, _rclass, _ttl, rdlength = struct.unpack(">HHIH", data[pos : pos + 10])
                pos += 10
                rdata_start = pos
                if rdata_start + rdlength > len(data):
                    break
                if rtype == 1 and rdlength == 4:  # A record
                    ip_str = socket.inet_ntoa(data[rdata_start : rdata_start + 4])
                    found_a[name.lower()] = ip_str
                elif rtype == 33 and rdlength >= 6:  # SRV record
                    _prio, _weight, port = struct.unpack(">HHH", data[rdata_start : rdata_start + 6])
                    target, _ = _decode_dns_name(data, rdata_start + 6)
                    if "_offlineorb._tcp" in name.lower():
                        found_srv.append((name, port, target.lower()))
                pos = rdata_start + rdlength
    except Exception:
        return []
    finally:
        sock.close()

    results: List[Tuple[str, int, str]] = []
    for svc_name, port, target in found_srv:
        ip = found_a.get(target)
        if ip:
            results.append((ip, port, svc_name.rstrip(".")))
    return results


def probe_lan_ping(host: str, port: int, timeout: float = 1.5) -> Optional[Dict[str, Any]]:
    url = f"http://{host}:{port}/api/ping"
    req = urllib.request.Request(url, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            if resp.status == 200:
                return json.loads(resp.read().decode("utf-8"))
    except Exception:
        return None
    return None


class OrbMiniRenderer:
    """Animated dotted 3D fluid mini-orb rendered smoothly on a tkinter Canvas."""

    def __init__(self, canvas: tk.Canvas, size: int = 160) -> None:
        self.canvas = canvas
        self.size = size
        self.cx = size / 2.0
        self.cy = size / 2.0
        self.radius = size * 0.34
        self.points: List[Tuple[float, float, float]] = []
        self.items: List[int] = []
        self.t = 0.0
        self.active = False
        self.connecting = False

        rows, cols = 16, 28
        for r in range(rows + 1):
            phi = math.pi * r / rows
            sp, cp = math.sin(phi), math.cos(phi)
            for c in range(cols):
                th = 2.0 * math.pi * c / cols
                self.points.append((sp * math.cos(th), cp, sp * math.sin(th)))
                dot = self.canvas.create_oval(0, 0, 2, 2, fill=ORB_CYAN, outline="")
                self.items.append(dot)

    def set_state(self, active: bool, connecting: bool = False) -> None:
        self.active = active
        self.connecting = connecting

    def step(self, dt: float) -> None:
        speed = 2.2 if self.active else (1.5 if self.connecting else 0.9)
        self.t += dt * speed
        amp = 0.14 if self.active else 0.095
        palette = WARM_COLORS if self.active else COOL_COLORS
        yaw = self.t * 0.42
        cyw, syw = math.cos(yaw), math.sin(yaw)
        pitch = 0.28
        cp, sp = math.cos(pitch), math.sin(pitch)

        rendered: List[Tuple[float, int, float, float, float, str]] = []
        for idx, (nx, ny, nz) in enumerate(self.points):
            w1 = math.sin(nx * 3.1 + self.t * 1.4) * math.cos(ny * 2.7 - self.t * 1.1)
            w2 = math.sin(nz * 3.4 - self.t * 1.2 + nx * 1.8)
            disp = 0.55 * w1 + 0.45 * w2
            r = self.radius * (1.0 + amp * disp)
            px, py, pz = nx * r, ny * r, nz * r

            x1 = px * cyw + pz * syw
            z1 = -px * syw + pz * cyw
            y1 = py * cp - z1 * sp
            z2 = py * sp + z1 * cp

            sx = self.cx + x1
            sy = self.cy - y1
            depth = (z2 / (self.radius * 1.2) + 1.0) * 0.5
            depth = max(0.0, min(1.0, depth))

            c_pos = (0.5 + 0.5 * math.sin(disp * 2.2 + self.t * 0.5 + ny * 1.1)) * (len(palette) - 1)
            c_idx = min(len(palette) - 1, max(0, int(round(c_pos))))
            color = palette[c_idx]
            dot_r = 1.0 + depth * 1.65
            rendered.append((z2, self.items[idx], sx, sy, dot_r, color))

        rendered.sort(key=lambda entry: entry[0])
        for _z, item_id, sx, sy, dot_r, color in rendered:
            self.canvas.coords(item_id, sx - dot_r, sy - dot_r, sx + dot_r, sy + dot_r)
            self.canvas.itemconfigure(item_id, fill=color)
            self.canvas.tag_raise(item_id)


class OfflineOrbHandlerApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title(APP_TITLE)
        self.root.configure(bg=BG_BLACK)
        self.root.geometry("460x720")
        self.root.minsize(420, 640)
        self._apply_window_icon()

        self.host_var = tk.StringVar(value="")
        self.port_var = tk.StringVar(value=str(DEFAULT_PORT))
        self.secret_var = tk.StringVar(value="")
        self.duration_var = tk.IntVar(value=0)  # 0 = Phone default
        self.show_secret_var = tk.BooleanVar(value=False)

        self.active = False
        self.connecting = False
        self.rigid_locked = False
        self.master_key_enabled = False
        self.timer_remaining = 0
        self.blocked_count = 0
        self.packets_dropped = 0

        self._stop_event = threading.Event()
        self._tray_icon = None
        self._load_config()
        self._build_ui()
        self._start_background_loops()

        self.root.protocol("WM_DELETE_WINDOW", self._on_close)

    def _apply_window_icon(self) -> None:
        base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
        for candidate in (
            base / "assets" / "offline_orb.ico",
            Path(__file__).resolve().parent / "assets" / "offline_orb.ico",
        ):
            if candidate.exists():
                try:
                    self.root.iconbitmap(str(candidate))
                    return
                except Exception:
                    pass

    def _load_config(self) -> None:
        if not CONFIG_PATH.exists():
            return
        try:
            data = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
            self.host_var.set(str(data.get("host", "")))
            self.port_var.set(str(data.get("port", DEFAULT_PORT)))
            self.secret_var.set(str(data.get("secret", "")))
        except Exception:
            pass

    def _save_config(self) -> None:
        payload = {
            "host": self.host_var.get().strip(),
            "port": self._safe_port(),
            "secret": self.secret_var.get().strip(),
        }
        try:
            CONFIG_PATH.write_text(json.dumps(payload, indent=2), encoding="utf-8")
            try:
                os.chmod(CONFIG_PATH, 0o600)
            except Exception:
                pass
        except Exception:
            pass

    def _safe_port(self) -> int:
        try:
            p = int(self.port_var.get().strip())
            return p if 1 <= p <= 65535 else DEFAULT_PORT
        except ValueError:
            return DEFAULT_PORT

    def _build_ui(self) -> None:
        container = tk.Frame(self.root, bg=BG_BLACK, padx=20, pady=16)
        container.pack(fill=tk.BOTH, expand=True)

        # Header
        header = tk.Frame(container, bg=BG_BLACK)
        header.pack(fill=tk.X)
        tk.Label(
            header,
            text="OFFLINE ORB",
            fg=TEXT_PRIMARY,
            bg=BG_BLACK,
            font=("Segoe UI", 13, "bold"),
        ).pack(side=tk.LEFT)
        tk.Label(
            header,
            text="WINDOWS LAN HANDLER",
            fg=ORB_AMBER,
            bg=BG_BLACK,
            font=("Segoe UI", 9, "bold"),
        ).pack(side=tk.RIGHT, pady=(4, 0))

        # Mini Orb Canvas
        orb_wrap = tk.Frame(container, bg=BG_BLACK)
        orb_wrap.pack(pady=(10, 4))
        self.orb_canvas = tk.Canvas(
            orb_wrap,
            width=170,
            height=170,
            bg=BG_BLACK,
            highlightthickness=0,
            cursor="hand2",
        )
        self.orb_canvas.pack()
        self.orb_renderer = OrbMiniRenderer(self.orb_canvas, size=170)
        self.orb_canvas.bind("<Button-1>", lambda _e: self.toggle_isolation())

        self.status_badge = tk.Label(
            container,
            text="DISCONNECTED • ENTER IP OR DISCOVER",
            fg=TEXT_SECONDARY,
            bg=BG_BLACK,
            font=("Consolas", 10, "bold"),
        )
        self.status_badge.pack(pady=(2, 2))

        self.metrics_label = tk.Label(
            container,
            text="Tap the orb or button below to toggle phone isolation",
            fg=TEXT_MUTED,
            bg=BG_BLACK,
            font=("Segoe UI", 9),
        )
        self.metrics_label.pack(pady=(0, 12))

        # Primary Action Button
        self.toggle_btn = tk.Button(
            container,
            text="ENABLE PHONE ISOLATION",
            command=self.toggle_isolation,
            fg="#09090B",
            bg=ORB_AMBER,
            activebackground=ORB_ORANGE,
            activeforeground="#09090B",
            relief=tk.FLAT,
            font=("Segoe UI", 10, "bold"),
            height=2,
            cursor="hand2",
        )
        self.toggle_btn.pack(fill=tk.X, pady=(0, 12))

        # Timer Presets Card
        timer_card = tk.Frame(container, bg=BG_CARD, highlightbackground=BORDER_SUBTLE, highlightthickness=1, padx=14, pady=10)
        timer_card.pack(fill=tk.X, pady=(0, 10))
        tk.Label(
            timer_card,
            text="TIMER OVERRIDE FOR NEXT ACTIVATION",
            fg=TEXT_MUTED,
            bg=BG_CARD,
            font=("Segoe UI", 8, "bold"),
        ).pack(anchor=tk.W, pady=(0, 6))

        presets_row = tk.Frame(timer_card, bg=BG_CARD)
        presets_row.pack(fill=tk.X)
        self.preset_buttons: Dict[int, tk.Button] = {}
        for label, secs in [("Phone Default", 0), ("15m", 900), ("30m", 1800), ("1h", 3600), ("2h", 7200)]:
            btn = tk.Button(
                presets_row,
                text=label,
                command=lambda s=secs: self._select_duration(s),
                relief=tk.FLAT,
                font=("Segoe UI", 9, "bold"),
                padx=8,
                pady=5,
                cursor="hand2",
            )
            btn.pack(side=tk.LEFT, padx=(0, 6))
            self.preset_buttons[secs] = btn
        self._refresh_preset_styles()

        # Pairing & Network Card
        net_card = tk.Frame(container, bg=BG_CARD, highlightbackground=BORDER_SUBTLE, highlightthickness=1, padx=14, pady=12)
        net_card.pack(fill=tk.X, pady=(0, 10))

        top_net = tk.Frame(net_card, bg=BG_CARD)
        top_net.pack(fill=tk.X, pady=(0, 8))
        tk.Label(
            top_net,
            text="PHONE LAN CONNECTION",
            fg=TEXT_MUTED,
            bg=BG_CARD,
            font=("Segoe UI", 8, "bold"),
        ).pack(side=tk.LEFT)
        self.discover_btn = tk.Button(
            top_net,
            text="Auto-Discover on Wi-Fi",
            command=self.discover_phone,
            fg=ORB_AMBER,
            bg=BG_INPUT,
            activebackground="#262632",
            activeforeground=ORB_AMBER,
            relief=tk.FLAT,
            font=("Segoe UI", 8, "bold"),
            padx=10,
            pady=3,
            cursor="hand2",
        )
        self.discover_btn.pack(side=tk.RIGHT)

        row_ip = tk.Frame(net_card, bg=BG_CARD)
        row_ip.pack(fill=tk.X, pady=(0, 8))
        ip_col = tk.Frame(row_ip, bg=BG_CARD)
        ip_col.pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(0, 8))
        tk.Label(ip_col, text="Phone Wi-Fi IP", fg=TEXT_SECONDARY, bg=BG_CARD, font=("Segoe UI", 8)).pack(anchor=tk.W)
        tk.Entry(
            ip_col,
            textvariable=self.host_var,
            bg=BG_INPUT,
            fg=TEXT_PRIMARY,
            insertbackground=TEXT_PRIMARY,
            relief=tk.FLAT,
            font=("Consolas", 10),
        ).pack(fill=tk.X, ipady=5)

        port_col = tk.Frame(row_ip, bg=BG_CARD, width=82)
        port_col.pack(side=tk.RIGHT)
        port_col.pack_propagate(False)
        tk.Label(port_col, text="Port", fg=TEXT_SECONDARY, bg=BG_CARD, font=("Segoe UI", 8)).pack(anchor=tk.W)
        tk.Entry(
            port_col,
            textvariable=self.port_var,
            bg=BG_INPUT,
            fg=TEXT_PRIMARY,
            insertbackground=TEXT_PRIMARY,
            relief=tk.FLAT,
            font=("Consolas", 10),
        ).pack(fill=tk.X, ipady=5)

        key_header = tk.Frame(net_card, bg=BG_CARD)
        key_header.pack(fill=tk.X)
        tk.Label(key_header, text="Pairing Key (from Phone Settings)", fg=TEXT_SECONDARY, bg=BG_CARD, font=("Segoe UI", 8)).pack(side=tk.LEFT)
        tk.Checkbutton(
            key_header,
            text="Show",
            variable=self.show_secret_var,
            command=self._toggle_secret_mask,
            fg=TEXT_MUTED,
            bg=BG_CARD,
            selectcolor=BG_INPUT,
            activebackground=BG_CARD,
            activeforeground=TEXT_PRIMARY,
            font=("Segoe UI", 8),
        ).pack(side=tk.RIGHT)

        self.secret_entry = tk.Entry(
            net_card,
            textvariable=self.secret_var,
            show="•",
            bg=BG_INPUT,
            fg=TEXT_PRIMARY,
            insertbackground=TEXT_PRIMARY,
            relief=tk.FLAT,
            font=("Consolas", 10),
        )
        self.secret_entry.pack(fill=tk.X, ipady=5, pady=(2, 8))

        btn_row = tk.Frame(net_card, bg=BG_CARD)
        btn_row.pack(fill=tk.X)
        tk.Button(
            btn_row,
            text="Save & Test Connection",
            command=self.test_and_sync,
            fg=TEXT_PRIMARY,
            bg=BG_INPUT,
            activebackground="#272734",
            activeforeground=TEXT_PRIMARY,
            relief=tk.FLAT,
            font=("Segoe UI", 9, "bold"),
            pady=6,
            cursor="hand2",
        ).pack(side=tk.LEFT, fill=tk.X, expand=True)

        # Feedback Banner
        self.feedback_label = tk.Label(
            container,
            text="",
            fg=TEXT_SECONDARY,
            bg=BG_BLACK,
            wraplength=410,
            justify=tk.LEFT,
            font=("Segoe UI", 9),
        )
        self.feedback_label.pack(fill=tk.X, pady=(2, 0))

    def _toggle_secret_mask(self) -> None:
        self.secret_entry.configure(show="" if self.show_secret_var.get() else "•")

    def _select_duration(self, seconds: int) -> None:
        self.duration_var.set(seconds)
        self._refresh_preset_styles()

    def _refresh_preset_styles(self) -> None:
        selected = self.duration_var.get()
        for secs, btn in self.preset_buttons.items():
            if secs == selected:
                btn.configure(bg=ORB_AMBER, fg="#09090B", activebackground=ORB_ORANGE)
            else:
                btn.configure(bg=BG_INPUT, fg=TEXT_PRIMARY, activebackground="#272734")

    def _set_feedback(self, text: str, color: str = TEXT_SECONDARY) -> None:
        self.root.after(0, lambda: self.feedback_label.configure(text=text, fg=color))

    def _start_background_loops(self) -> None:
        # 30 FPS orb animation loop
        def animate() -> None:
            if self._stop_event.is_set():
                return
            self.orb_renderer.set_state(self.active, self.connecting)
            self.orb_renderer.step(0.033)
            self.root.after(33, animate)

        self.root.after(33, animate)

        # Periodic status poller
        def poll_loop() -> None:
            while not self._stop_event.is_set():
                if self.host_var.get().strip() and self.secret_var.get().strip():
                    self._fetch_status_sync(quiet=True)
                else:
                    # Attempt quiet initial discovery once if no host is saved
                    if not self.host_var.get().strip():
                        self._discover_sync(quiet=True)
                self._stop_event.wait(3.0)

        threading.Thread(target=poll_loop, daemon=True).start()

        if HAS_TRAY:
            threading.Thread(target=self._init_tray, daemon=True).start()

    def _init_tray(self) -> None:
        try:
            img = Image.new("RGBA", (64, 64), (0, 0, 0, 255))
            draw = ImageDraw.Draw(img)
            draw.ellipse((10, 10, 54, 54), fill=(255, 183, 3, 255))
            menu = pystray.Menu(
                pystray.MenuItem("Open Handler", lambda _icon, _item: self.root.after(0, self.root.deiconify)),
                pystray.MenuItem("Toggle Phone Isolation", lambda _icon, _item: self.root.after(0, self.toggle_isolation)),
                pystray.MenuItem("Quit", lambda _icon, _item: self.root.after(0, self._quit_completely)),
            )
            self._tray_icon = pystray.Icon("offline_orb_handler", img, APP_TITLE, menu)
            self._tray_icon.run()
        except Exception:
            self._tray_icon = None

    def discover_phone(self) -> None:
        self._set_feedback("Scanning local Wi-Fi for _offlineorb._tcp...", ORB_CYAN)
        threading.Thread(target=lambda: self._discover_sync(quiet=False), daemon=True).start()

    def _discover_sync(self, quiet: bool) -> None:
        found: Optional[Tuple[str, int, str]] = None

        if HAS_ZEROCONF:
            found = self._discover_zeroconf()

        if found is None:
            mdns_hits = discover_via_stdlib_mdns(timeout_sec=2.0)
            for ip, port, svc in mdns_hits:
                if probe_lan_ping(ip, port) is not None:
                    found = (ip, port, svc)
                    break

        if found is not None:
            ip, port, svc = found
            self.root.after(0, lambda: self._apply_discovered(ip, port, svc))
        elif not quiet:
            self._set_feedback(
                "No mDNS broadcast found yet. Verify 'Desktop Handler' is ON in phone Settings on the same Wi-Fi, or enter the IP shown on your phone.",
                ORB_ORANGE,
            )

    def _discover_zeroconf(self) -> Optional[Tuple[str, int, str]]:
        result: List[Tuple[str, int, str]] = []
        done = threading.Event()

        class Listener(ServiceListener):
            def add_service(self, zc: Zeroconf, s_type: str, name: str) -> None:
                info = zc.get_service_info(s_type, name)
                if info and info.parsed_addresses():
                    ipv4s = [a for a in info.parsed_addresses() if "." in a]
                    if ipv4s:
                        result.append((ipv4s[0], info.port or DEFAULT_PORT, name))
                        done.set()

            def remove_service(self, zc: Zeroconf, s_type: str, name: str) -> None:
                pass

            def update_service(self, zc: Zeroconf, s_type: str, name: str) -> None:
                pass

        zc = None
        try:
            zc = Zeroconf()
            ServiceBrowser(zc, SERVICE_TYPE, Listener())
            done.wait(2.2)
        except Exception:
            return None
        finally:
            if zc is not None:
                try:
                    zc.close()
                except Exception:
                    pass
        return result[0] if result else None

    def _apply_discovered(self, ip: str, port: int, svc: str) -> None:
        self.host_var.set(ip)
        self.port_var.set(str(port))
        self._save_config()
        self._set_feedback(f"Found {svc} at {ip}:{port}. Enter pairing key if needed.", ORB_AMBER)
        if self.secret_var.get().strip():
            self.test_and_sync()

    def test_and_sync(self) -> None:
        self._save_config()
        self._set_feedback("Contacting phone over LAN...", ORB_CYAN)
        threading.Thread(target=lambda: self._fetch_status_sync(quiet=False), daemon=True).start()

    def toggle_isolation(self) -> None:
        self._save_config()
        host = self.host_var.get().strip()
        secret = self.secret_var.get().strip()
        if not host or not secret:
            self._set_feedback("Enter your phone's IP (or click Auto-Discover) and Pairing Key first.", ORB_ORANGE)
            return

        self._set_feedback("Sending signed LAN command...", ORB_CYAN)
        threading.Thread(target=self._send_toggle_sync, daemon=True).start()

    def _request_json(self, method: str, path: str, body_dict: Optional[Dict[str, Any]] = None) -> Tuple[int, Dict[str, Any]]:
        host = self.host_var.get().strip()
        port = self._safe_port()
        secret = self.secret_var.get().strip()
        if not is_private_lan_host(host):
            raise ValueError("Host must be a local private Wi-Fi/LAN IP address.")

        body = json.dumps(body_dict) if body_dict is not None else ""
        headers = build_signed_headers(secret, method, path, body)
        url = f"http://{host}:{port}{path}"
        data = body.encode("utf-8") if body else None
        req = urllib.request.Request(url, data=data, headers=headers, method=method)

        try:
            with urllib.request.urlopen(req, timeout=4.0) as resp:
                raw = resp.read().decode("utf-8")
                return resp.status, (json.loads(raw) if raw else {})
        except urllib.error.HTTPError as err:
            raw = err.read().decode("utf-8", errors="ignore")
            try:
                parsed = json.loads(raw) if raw else {}
            except Exception:
                parsed = {"error": raw or str(err)}
            return err.code, parsed

    def _fetch_status_sync(self, quiet: bool) -> None:
        try:
            code, payload = self._request_json("GET", "/api/status")
            self.root.after(0, lambda: self._apply_server_payload(code, payload, quiet=quiet))
        except Exception as exc:
            if not quiet:
                self._set_feedback(f"Connection failed: {exc}", ORB_RED)

    def _send_toggle_sync(self) -> None:
        try:
            # If activating and duration preset selected, send durationSeconds
            dur = self.duration_var.get()
            body: Optional[Dict[str, Any]] = None
            if not self.active and dur > 0:
                body = {"durationSeconds": dur}
            code, payload = self._request_json("POST", "/api/toggle", body)
            self.root.after(0, lambda: self._apply_server_payload(code, payload, quiet=False))
        except Exception as exc:
            self._set_feedback(f"Command failed: {exc}", ORB_RED)

    def _apply_server_payload(self, code: int, payload: Dict[str, Any], quiet: bool) -> None:
        if "active" in payload:
            self.active = bool(payload.get("active", False))
            self.connecting = bool(payload.get("connecting", False))
            self.rigid_locked = bool(payload.get("rigidLocked", False))
            self.master_key_enabled = bool(payload.get("masterKeyEnabled", False))
            self.timer_remaining = int(payload.get("timerRemainingSeconds", 0) or 0)
            self.blocked_count = int(payload.get("blockedCount", 0) or 0)
            self.packets_dropped = int(payload.get("packetsDropped", 0) or 0)
            self._refresh_status_ui()

        if code == 200:
            msg = payload.get("message")
            if msg:
                self._set_feedback(msg, ORB_AMBER)
            elif not quiet:
                self._set_feedback("Connected & synced with Offline Orb.", ORB_AMBER)
        else:
            err = payload.get("error") or f"HTTP {code}"
            color = ORB_ORANGE if code in (409, 423) else ORB_RED
            self._set_feedback(err, color)

    def _refresh_status_ui(self) -> None:
        if self.active:
            if self.rigid_locked:
                self.status_badge.configure(
                    text=f"ISOLATION ACTIVE • RIGID LOCKED ({self.blocked_count} APPS)",
                    fg=ORB_RED,
                )
            else:
                self.status_badge.configure(
                    text=f"ISOLATION ACTIVE ({self.blocked_count} APPS SINKED)",
                    fg=ORB_AMBER,
                )
        elif self.connecting:
            self.status_badge.configure(text="CONNECTING ISOLATION SINK...", fg=ORB_ORANGE)
        else:
            self.status_badge.configure(
                text=f"STANDBY • {self.blocked_count} APPS SELECTED",
                fg=ORB_CYAN,
            )

        timer_str = ""
        if self.active and self.timer_remaining > 0:
            mins, secs = divmod(self.timer_remaining, 60)
            hrs, mins = divmod(mins, 60)
            timer_str = f" • Timer {hrs:02d}:{mins:02d}:{secs:02d}" if hrs else f" • Timer {mins:02d}:{secs:02d}"
        self.metrics_label.configure(
            text=f"Packets dropped: {self.packets_dropped}{timer_str}"
        )

        if self.active:
            if self.rigid_locked and not self.master_key_enabled:
                self.toggle_btn.configure(
                    text="RIGID MODE LOCKED ON PHONE",
                    bg="#281619",
                    fg=ORB_RED,
                    activebackground="#351B1F",
                )
            elif self.rigid_locked and self.master_key_enabled:
                self.toggle_btn.configure(
                    text="MASTER UNLOCK & DISABLE ISOLATION",
                    bg="#2C171B",
                    fg="#FF6B6B",
                    activebackground="#3C1F24",
                )
            else:
                self.toggle_btn.configure(
                    text="DISABLE PHONE ISOLATION",
                    bg="#2B1618",
                    fg="#FF5A5A",
                    activebackground="#3B1E21",
                )
        else:
            self.toggle_btn.configure(
                text="ENABLE PHONE ISOLATION",
                bg=ORB_AMBER,
                fg="#09090B",
                activebackground=ORB_ORANGE,
            )

    def _on_close(self) -> None:
        if self._tray_icon is not None:
            self.root.withdraw()
            return
        self._quit_completely()

    def _quit_completely(self) -> None:
        self._stop_event.set()
        self._save_config()
        if self._tray_icon is not None:
            try:
                self._tray_icon.stop()
            except Exception:
                pass
        self.root.destroy()


def main() -> None:
    root = tk.Tk()
    OfflineOrbHandlerApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
