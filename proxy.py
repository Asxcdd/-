import re
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote, urlparse

import requests

# =====================================================================
# إعدادات Firebase والمستخدم (عدّل القيم التالية حسب مشروعك)
# =====================================================================
# رابط قاعدة بيانات Firebase Realtime Database (بدون شرطة مائلة في النهاية)
FIREBASE_DB_URL = "https://limit-app-fb76a-default-rtdb.europe-west1.firebasedatabase.app"

# معرف المستخدم الخاص بجهاز الآيفون داخل المسار /users/{USER_ID}.json
USER_ID = "iphone_user_1"
# =====================================================================

HOST = "0.0.0.0"
PORT = 8888
SYNC_INTERVAL = 5
BYTES_PER_MB = 1024 * 1024

USERNAME_REGEX = re.compile(r"^[a-zA-Z0-9_-]{2,32}$")

lock = threading.Lock()
sync_trigger = threading.Event()

state = {
    "is_active": False,
    "quota_limit_mb": 0.0,
    "used_mb": 0.0,
    "pending_bytes": 0,
    "firebase_connected": False,
}


def user_url() -> str:
    clean_id = USER_ID.strip()
    if not USERNAME_REGEX.match(clean_id):
        raise ValueError(f"معرف المستخدم غير صالح: {clean_id!r}")
    return f"{FIREBASE_DB_URL.strip().rstrip('/')}/users/{quote(clean_id, safe='')}.json"


def get_local_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


def sync_with_firebase_once(initial: bool = False) -> bool:
    url = user_url()
    with lock:
        pending = state["pending_bytes"]
        state["pending_bytes"] = 0

    try:
        r = requests.get(url, timeout=6)
        if r.status_code != 200:
            raise RuntimeError(f"HTTP {r.status_code}")

        data = r.json()
        if not isinstance(data, dict):
            with lock:
                state["pending_bytes"] += pending
                state["is_active"] = False
                state["firebase_connected"] = False
            print(f"[تنبيه Firebase] المستخدم '{USER_ID}' غير موجود في قاعدة البيانات (/users/{USER_ID}.json).")
            return False

        remote_used = max(0.0, float(data.get("used_mb", 0.0)))
        limit_mb = max(0.0, float(data.get("quota_limit_mb", 0.0)))
        remote_active = bool(data.get("is_active", False))

        new_used = round(remote_used + (pending / BYTES_PER_MB), 4)
        new_active = remote_active and (limit_mb > 0.0) and (new_used < limit_mb)

        if pending > 0 or new_active != remote_active:
            patch_res = requests.patch(
                url,
                json={"used_mb": new_used, "is_active": new_active},
                timeout=6,
            )
            if not (200 <= patch_res.status_code < 300):
                raise RuntimeError(f"PATCH HTTP {patch_res.status_code}")

        with lock:
            state["used_mb"] = new_used
            state["quota_limit_mb"] = limit_mb
            state["is_active"] = new_active
            state["firebase_connected"] = True

        if initial:
            status_ar = "نشط (النت يعمل)" if new_active else "متوقف / منتهي"
            print(
                f"[Firebase] تم الاتصال بنجاح | المستخدم: {USER_ID} | "
                f"الحالة: {status_ar} | المستهلك: {new_used:.2f} / {limit_mb:.0f} MB"
            )
        return True

    except Exception as exc:
        with lock:
            state["pending_bytes"] += pending
            state["firebase_connected"] = False
        print(f"[تحذير مزامنة Firebase] {exc}")
        return False


def sync_loop() -> None:
    while True:
        sync_trigger.wait(timeout=SYNC_INTERVAL)
        sync_trigger.clear()
        sync_with_firebase_once(initial=False)


def add_traffic(num_bytes: int) -> None:
    if num_bytes <= 0:
        return
    crossed_limit = False
    with lock:
        state["pending_bytes"] += num_bytes
        state["used_mb"] += num_bytes / BYTES_PER_MB
        if state["is_active"] and state["used_mb"] >= state["quota_limit_mb"]:
            state["is_active"] = False
            crossed_limit = True
    if crossed_limit:
        print(f"[تنبيه الباقة] انتهت باقة المستخدم '{USER_ID}' - تم إيقاف الاتصال فوراً!")
        sync_trigger.set()


def can_browse() -> bool:
    with lock:
        return state["is_active"] and (state["quota_limit_mb"] > 0.0) and (state["used_mb"] < state["quota_limit_mb"])


def pump(src: socket.socket, dst: socket.socket) -> None:
    try:
        while True:
            buf = src.recv(16384)
            if not buf:
                break
            add_traffic(len(buf))
            dst.sendall(buf)
    except Exception:
        pass
    finally:
        try:
            dst.shutdown(socket.SHUT_WR)
        except Exception:
            pass


def parse_connect_target(path: str) -> tuple[str, int]:
    if path.startswith("["):
        host_part, _, port_part = path[1:].partition("]:")
        port = int(port_part) if port_part else 443
        return host_part, port
    host_part, _, port_part = path.rpartition(":")
    if not host_part:
        return path, 443
    return host_part, int(port_part)


class ProxyHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args) -> None:
        return

    def _reject_forbidden(self) -> None:
        body = b"403 Forbidden: Internet quota exceeded or account inactive."
        try:
            self.send_response(403, "Forbidden")
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(body)
            self.wfile.flush()
        except Exception:
            pass

    def do_CONNECT(self) -> None:
        if not can_browse():
            self._reject_forbidden()
            sync_trigger.set()
            return

        try:
            target_host, target_port = parse_connect_target(self.path)
            if not target_host or not (1 <= target_port <= 65535):
                self.send_error(400, "Invalid CONNECT target")
                return
        except ValueError:
            self.send_error(400, "Invalid CONNECT target")
            return

        remote = None
        try:
            remote = socket.create_connection((target_host, target_port), timeout=12)
            self.send_response(200, "Connection Established")
            self.send_header("Proxy-Agent", "Gigatak-Proxy/1.0")
            self.end_headers()

            t1 = threading.Thread(target=pump, args=(self.connection, remote), daemon=True)
            t2 = threading.Thread(target=pump, args=(remote, self.connection), daemon=True)
            t1.start()
            t2.start()
            t1.join()
            t2.join()
        except Exception:
            if remote is None:
                try:
                    self.send_error(502, "Bad Gateway")
                except Exception:
                    pass
        finally:
            if remote is not None:
                try:
                    remote.close()
                except Exception:
                    pass

    def do_GET(self) -> None:
        self._proxy_http("GET")

    def do_POST(self) -> None:
        self._proxy_http("POST")

    def do_PUT(self) -> None:
        self._proxy_http("PUT")

    def do_DELETE(self) -> None:
        self._proxy_http("DELETE")

    def do_HEAD(self) -> None:
        self._proxy_http("HEAD")

    def do_OPTIONS(self) -> None:
        self._proxy_http("OPTIONS")

    def do_PATCH(self) -> None:
        self._proxy_http("PATCH")

    def _proxy_http(self, method: str) -> None:
        if not can_browse():
            self._reject_forbidden()
            sync_trigger.set()
            return

        parsed = urlparse(self.path)
        host = parsed.hostname
        if not host:
            host_header = self.headers.get("Host", "")
            host, _, port_str = host_header.rpartition(":")
            if not host:
                host = host_header
                port = 80
            else:
                port = int(port_str) if port_str.isdigit() else 80
        else:
            port = parsed.port or 80

        if not host:
            self.send_error(400, "Missing Host")
            return

        path = parsed.path or "/"
        if parsed.query:
            path += f"?{parsed.query}"

        content_len = 0
        raw_cl = self.headers.get("Content-Length")
        if raw_cl and raw_cl.isdigit():
            content_len = int(raw_cl)

        body = self.rfile.read(content_len) if content_len > 0 else b""

        host_hdr = host if port == 80 else f"{host}:{port}"
        lines = [f"{method} {path} HTTP/1.1", f"Host: {host_hdr}", "Connection: close"]
        for k, v in self.headers.items():
            if k.lower() not in ("host", "proxy-connection", "connection"):
                lines.append(f"{k}: {v}")
        raw_req = ("\r\n".join(lines) + "\r\n\r\n").encode("latin-1", errors="ignore") + body
        add_traffic(len(raw_req))

        try:
            with socket.create_connection((host, port), timeout=12) as remote:
                remote.sendall(raw_req)
                while True:
                    chunk = remote.recv(16384)
                    if not chunk:
                        break
                    add_traffic(len(chunk))
                    self.connection.sendall(chunk)
        except Exception:
            try:
                self.send_error(502, "Bad Gateway")
            except Exception:
                pass


class ReusableThreadingHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    if not USERNAME_REGEX.match(USER_ID.strip()):
        raise SystemExit(f"[خطأ] معرف المستخدم USER_ID غير صالح: {USER_ID!r}")

    lan_ip = get_local_lan_ip()
    print("=" * 60)
    print("  جيجاتك - بروكسي مراقبة استهلاك الآيفون (Windows Proxy)")
    print("=" * 60)
    print(f"• عنوان الاستماع : {HOST}:{PORT}")
    print(f"• إعدادات الآيفون : IP = {lan_ip} | Port = {PORT}")
    print(f"• قاعدة البيانات  : {FIREBASE_DB_URL}")
    print(f"• معرف المستخدم   : {USER_ID}")
    print("-" * 60)

    sync_with_firebase_once(initial=True)
    threading.Thread(target=sync_loop, daemon=True).start()

    server = ReusableThreadingHTTPServer((HOST, PORT), ProxyHandler)
    print(f"[جاهز] السيرفر يعمل الآن على البورت {PORT} (اضغط Ctrl+C للإيقاف)")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[إيقاف] جاري حفظ الاستهلاك المتبقي وإغلاق البروكسي...")
        sync_with_firebase_once(initial=False)
        server.server_close()
