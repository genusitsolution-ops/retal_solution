"""Emulator test of the Admin app only: replays answers recorded from a local test copy of the real admin API
(made-up accounts, no real data). POST actions answer like the server and are logged to admin-replay-posts.txt
so the test can check what the app sent. Requests without the admin token get 401 like the real server."""
import base64, json, re, sys, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
FX = json.load(open(sys.argv[1], encoding="utf-8"))
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8091
MESSAGES = {
    ("admin/signups.php", "approve"): "Owner approved and activated.", ("admin/signups.php", "reject"): "Registration rejected.",
    ("admin/owners.php", "status"): "Owner status updated.", ("admin/vendors.php", "convert"): "Owner converted to vendor.",
    ("admin/vendors.php", "update"): "Vendor updated.", ("admin/vendors.php", "approve"): "Commission approved.",
    ("admin/vendors.php", "mark_paid"): "Commission marked as paid.", ("admin/vendors.php", "reverse"): "Commission reversed.",
    ("admin/vendors.php", "remark"): "Remark saved.", ("admin/vendors.php", "pay_month"): "Payout saved and marked as paid.",
    ("admin/payments.php", "approve"): "Payment approved. The plan is active.", ("admin/payments.php", "reject"): "Payment rejected. The owner was notified.",
    ("admin/payments.php", "remarks"): "Remarks saved.",
    ("admin/vendors.php", "create_independent"): "Vendor registered.", ("admin/vendors.php", "update_independent"): "Vendor updated.",
    ("admin/owners.php", "reset_password"): "Password reset. The owner must set a new password at the next sign-in.",
    ("admin/vendors.php", "set_status"): "Vendor status updated.", ("admin/vendors.php", "reset_password"): "New temporary password created.",
}
# answers that carry data (the real server returns these; the password is a made-up test value)
def b_weak(pw):
    import re as _re
    return bool(pw) and (len(pw) < 8 or not _re.search(r"[A-Za-z]", pw) or not _re.search(r"\d", pw) or " " in pw)

DATA = {("admin/vendors.php", "create_independent"): lambda b: {"id": 101, "vendor_code": "VEN10101", "mobile": b.get("mobile", ""), "password": "TEMP8421"},
        ("admin/vendors.php", "reset_password"): lambda b: {"id": b.get("id"), "password": "RSTX5521"},
        # owner password reset: a typed password is never echoed back; a generated one is returned once
        ("admin/owners.php", "reset_password"): lambda b: dict({"id": b.get("id"), "phone": "9000000002", "generated": not b.get("password")},
                                                              **({} if b.get("password") else {"password": "QWER@4821"}))}
# ── WhatsApp (1.3.0): answers like admin/whatsapp.php, kept in memory so Retry / opt-outs / history behave like the server ──
SUP, WEB, PLAY = "+91 9876500001", "https://rentalsolution.co.in", "https://play.google.com/store/apps/details?id=com.genusit.prms"
OWNER_TXT = ("Dear Owner,\n\nCongratulations! Your Rental Solution account has been successfully activated.\n\nYou can now log in to your account and start "
             "managing your properties, rooms, tenants and rental activities.\n\nIf you face any issues or need assistance, please contact our support team:\n\n"
             f"Support: {SUP}\nWebsite: {WEB}\n\nThank you for choosing Rental Solution!")
def PAY_TXT(amount, utr, till):
    return ("Dear Owner,\n\nYour payment has been successfully verified and approved by Rental Solution Admin.\n\n"
            f"Amount: {amount}\nReference: {utr}\nValid till: {till}\n\nYour subscription/payment activation process has been completed successfully.\n\n"
            f"You can now continue using Rental Solution services.\n\nFor any assistance, please contact:\n\nSupport: {SUP}\nWebsite: {WEB}\n\nThank you for using Rental Solution!")
WA = {"settings": {"configured": True, "provider": "meta", "country_code": "91",
                   "promo_message": "Hello!\n\nDiscover Rental Solution – a smarter way to manage your rental properties.\n\nManage your properties, rooms, tenants, rent collection, payments and more from one application.\n\nDownload our app:\n{play_url}\n\nVisit our website:\n{website_url}\n\nFor assistance, contact us at {support}.\n\nThank you!\nTeam Rental Solution",
                   "promo_play_url": PLAY, "promo_website_url": WEB, "promo_image_url": "", "support": SUP},
      "messages": {}, "optouts": {"917766554433": {"phone": "+917766554433", "reason": "Asked not to be contacted", "source": "admin", "created_at": "2026-11-28 10:00:00"},
                                    "918877665544": {"phone": "+918877665544", "reason": "Replied STOP", "source": "reply", "created_at": "2026-11-28 11:00:00"}},
      "next": 700}
LABEL = {"pending": "Not sent yet", "sent": "Sent", "delivered": "Delivered", "read": "Read", "failed": "Failed", "manual": "Opened in WhatsApp on the admin phone"}
def wa_msg(mid, kind, ref, owner, phone, status, body, error=None, attempts=1, reg=None, created="2026-11-29 10:15:00"):
    m = {"id": mid, "kind": kind, "ref_id": ref, "owner_id": owner, "phone": phone, "registered_status": reg, "status": status, "status_label": LABEL[status],
         "error": error, "attempts": attempts, "body": body, "created_at": created, "sent_at": created if status in ("sent", "delivered", "read") else None,
         "can_retry": status in ("pending", "failed")}
    WA["messages"][mid] = m; return m
def wa_set(m, status, error=None, bump=True):
    m.update(status=status, status_label=LABEL[status], error=error, can_retry=status in ("pending", "failed"))
    if bump: m["attempts"] += 1
    if status in ("sent", "manual"): m["sent_at"] = "2026-11-29 10:20:00"
    return m
def wa_preview():
    st = WA["settings"]
    return st["promo_message"].replace("{play_url}", st["promo_play_url"]).replace("{website_url}", st["promo_website_url"]).replace("{support}", SUP)
wa_msg(603, "owner_approved", 5, 5, "+919123470003", "read", OWNER_TXT, created="2026-11-09 18:20:00")
wa_msg(604, "payment_approved", 1, 3, "+919123470001", "delivered", PAY_TXT("Rs. 499.00", "412345678901", "08 Dec 2026"), created="2026-11-09 18:30:00")
wa_msg(602, "payment_approved", 2, 4, "+919123470002", "failed", PAY_TXT("Rs. 499.00", "512345678902", "08 Dec 2026"), error="[131026] Message undeliverable", created="2026-11-09 18:31:00")
wa_msg(605, "promo", None, None, "+918899776655", "sent", wa_preview(), reg="not_registered", created="2026-11-28 09:00:00")
REGISTERED = {"9123470003": {"id": 5, "name": "Vikas Mehta", "account_status": "active"}, "9123470004": {"id": 6, "name": "Pooja Rao", "account_status": "awaiting approval"}}
def wa_norm(num, cc):
    raw = str(num or "").strip(); d = re.sub(r"\D", "", raw); cc = re.sub(r"\D", "", str(cc or "")) or WA["settings"]["country_code"]
    if not d: return None
    if raw.startswith("+"): return d if 10 <= len(d) <= 15 and (not d.startswith("91") or len(d) != 12 or re.match(r"91[6-9]\d{9}$", d)) else None
    if len(d) == 11 and d[0] == "0": d = d[1:]
    local = d[len(cc):] if d.startswith(cc) and len(d) > 10 and len(d) - len(cc) >= 8 else d
    if cc == "91": return "91" + local if re.match(r"[6-9]\d{9}$", local) else None
    return cc + local if 6 <= len(local) <= 13 else None
def wa_get(q):
    if "settings" in q: return dict(WA["settings"], preview=wa_preview())
    if "check" in q:
        full = wa_norm(q.get("check"), q.get("cc"))
        if not full: return {"result": "invalid"}
        o = REGISTERED.get(full[-10:]) if full.startswith("91") else None
        r = {"result": "registered" if o else "not_registered", "phone": "+" + full, "opted_out": full in WA["optouts"]}
        if o: r["owner"] = o
        return r
    if "optouts" in q: return {"optouts": list(WA["optouts"].values())}
    k = q.get("kind", "")
    return {"configured": True, "messages": sorted([m for m in WA["messages"].values() if not k or m["kind"] == k], key=lambda m: -m["id"])}
def wa_err(code, http, msg): return (http, {"status": "error", "code": code, "message": msg})
def wa_post(b):
    a = b.get("action")
    if a == "save_promo":
        for k in ("promo_play_url", "promo_website_url", "promo_image_url"):
            v = str(b.get(k, "")).strip()
            if (v or k != "promo_image_url") and not re.match(r"https://\S+$", v): return wa_err("VALIDATION", 422, "Enter a full https:// link.")
        if not str(b.get("promo_message", "")).strip(): return wa_err("VALIDATION", 422, "Enter the message (up to 1000 characters).")
        for k in ("promo_message", "promo_play_url", "promo_website_url", "promo_image_url"): WA["settings"][k] = str(b.get(k, "")).strip()
        return 200, {"status": "success", "message": "Promotional message saved.", "data": dict(WA["settings"], preview=wa_preview())}
    if a == "send_promo":
        full = wa_norm(b.get("phone"), b.get("cc"))
        if not full: return wa_err("INVALID_NUMBER", 422, "Enter a valid mobile number.")
        if not b.get("consent"): return wa_err("CONSENT_REQUIRED", 422, "Confirm that this person agreed to receive promotional WhatsApp messages.")
        if full in WA["optouts"]: return wa_err("OPTED_OUT", 409, "This number has opted out of promotional messages. Nothing was sent.")
        if not b.get("confirm_duplicate") and any(m["kind"] == "promo" and m["phone"] == "+" + full and m["status"] != "failed" for m in WA["messages"].values()):
            return wa_err("DUPLICATE", 409, "A promotional message was already sent to this number in the last 24 hours.")
        o = REGISTERED.get(full[-10:]) if full.startswith("91") else None
        WA["next"] += 1
        fail = full.endswith("9988776655")   # this test number fails once (provider error), then Retry works
        m = wa_msg(WA["next"], "promo", None, o["id"] if o else None, "+" + full, "failed" if fail else "sent", wa_preview(),
                   error="[131026] Message undeliverable" if fail else None, reg="registered" if o else "not_registered", created="2026-11-29 10:30:00")
        return 200, {"status": "success", "message": "WhatsApp could not deliver it." if fail else "Promotional message sent.", "data": m}
    if a in ("retry", "manual"):
        m = WA["messages"].get(b.get("id"))
        if not m: return wa_err("NOT_FOUND", 404, "Message not found.")
        if m["status"] not in ("pending", "failed"): return wa_err("ALREADY_SENT", 409, "This message was already sent; it is not sent twice.")
        wa_set(m, "sent" if a == "retry" else "manual", bump=a == "retry")
        return 200, {"status": "success", "message": "Sent." if a == "retry" else "Recorded as opened in WhatsApp on your phone.", "data": m}
    if a in ("optout", "optin"):
        full = wa_norm(b.get("phone"), b.get("cc"))
        if not full: return wa_err("INVALID_NUMBER", 422, "Enter a valid mobile number.")
        if a == "optout":
            WA["optouts"][full] = {"phone": "+" + full, "reason": b.get("reason") or None, "source": "admin", "created_at": "2026-11-29 10:40:00"}
            return 200, {"status": "success", "message": "Number added to the opt-out list. It will not get promotional messages.", "data": {"phone": "+" + full}}
        WA["optouts"].pop(full, None)
        return 200, {"status": "success", "message": "Number removed from the opt-out list.", "data": {"phone": "+" + full}}
    if a == "notify":
        kind, ref = b.get("kind"), b.get("ref_id")
        m = next((m for m in WA["messages"].values() if m["kind"] == kind and m["ref_id"] == ref), None)
        if not m:
            WA["next"] += 1; m = wa_msg(WA["next"], kind, ref, ref, "+919123470001", "sent", OWNER_TXT if kind == "owner_approved" else PAY_TXT("Rs. 499.00", "-", "-"))
        return 200, {"status": "success", "message": "Success", "data": m}
    return wa_err("VALIDATION", 422, "Unknown action.")
def wa_ref(kind, ref): return next((m for m in WA["messages"].values() if m["kind"] == kind and m["ref_id"] == ref), None)
def signup_approved(b):
    WA["next"] += 1
    m = wa_msg(WA["next"], "owner_approved", 6, 6, "+919123470004", "failed", OWNER_TXT, error="[131026] Message undeliverable")
    return {"owner_id": 6, "notes": [], "whatsapp": m}
def payment_approved(b):
    WA["next"] += 1
    m = wa_msg(WA["next"], "payment_approved", b.get("id"), 5, "+919123470003", "sent", PAY_TXT("Rs. 400.00", "712345678904", "08 Dec 2026"))
    return {"id": b.get("id"), "whatsapp": m}
DATA[("admin/signups.php", "approve")] = signup_approved
DATA[("admin/payments.php", "approve")] = payment_approved

REQUIRED = {("admin/signups.php", "reject"): "reason", ("admin/payments.php", "reject"): "reason", ("admin/vendors.php", "reverse"): "reason",
            ("admin/vendors.php", "pay_month"): "payout_reference"}

class H(BaseHTTPRequestHandler):
    def send(self, code, obj, ctype="application/json; charset=utf-8", raw=None):
        b = raw if raw is not None else json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code); self.send_header("Content-Type", ctype); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def route(self):
        u = urllib.parse.urlparse(self.path)
        return u.path.split("/api/v1/", 1)[-1], dict(urllib.parse.parse_qsl(u.query))
    def authed(self):
        return self.headers.get("Authorization") == "Bearer replay-admin-token"
    def do_GET(self):
        path, q = self.route()
        if not self.authed(): return self.send(401, {"status": "error", "code": "UNAUTHENTICATED", "message": "Authentication required."})
        if path == "admin/payments.php" and "file" in q:
            f = FX["__files__"].get(q["file"])
            return self.send(200, None, "image/png", base64.b64decode(f)) if f else self.send(404, {"status": "error", "code": "NOT_FOUND", "message": "Screenshot not found."})
        if path == "admin/whatsapp.php": return self.send(200, {"status": "success", "message": "Success", "data": wa_get(q)})
        key = path + ("?" + "&".join(f"{k}={v}" for k, v in sorted(q.items()) if v != "") if any(v != "" for v in q.values()) else "")
        hit = FX.get(key)
        if hit is None:
            open("admin-replay-misses.txt", "a").write("GET " + key + "\n")
            return self.send(404, {"status": "error", "code": "NOT_FOUND", "message": "Not recorded for this test."})
        body = hit["body"]
        if path in ("admin/payments.php", "admin/owners.php") and q.get("id") and isinstance(body.get("data"), dict):   # current WhatsApp state
            body = json.loads(json.dumps(body)); i = int(q["id"])
            if path == "admin/payments.php" and body["data"].get("status") == "approved": body["data"]["whatsapp"] = wa_ref("payment_approved", i)
            if path == "admin/owners.php": body["data"]["whatsapp_activation"] = wa_ref("owner_approved", i)
        self.send(hit["status"], body)
    def do_POST(self):
        path, _ = self.route()
        n = int(self.headers.get("Content-Length") or 0)
        body = json.loads(self.rfile.read(n) or b"{}")
        if path == "auth/login.php":
            u, p = body.get("username"), body.get("password")
            if u == "testadmin" and p == "Test@1234": return self.send(200, FX["POST auth/login.php"])
            if u == "testowner" and p == "Test@1234": return self.send(200, FX["POST auth/login.php#owner"])
            return self.send(401, {"status": "error", "code": "INVALID_CREDENTIALS", "message": "Invalid credentials or account inactive."})
        if not self.authed(): return self.send(401, {"status": "error", "code": "UNAUTHENTICATED", "message": "Authentication required."})
        a = body.get("action", "")
        open("admin-replay-posts.txt", "a").write(json.dumps({"path": path, **body}, ensure_ascii=False) + "\n")
        if path == "admin/whatsapp.php":
            code, out = wa_post(body); return self.send(code, out)
        need = REQUIRED.get((path, a))
        if need and not str(body.get(need, "")).strip():
            return self.send(422, {"status": "error", "code": "VALIDATION", "message": "Missing " + need})
        if (path, a) == ("admin/payments.php", "approve") and not body.get("verified"):
            return self.send(422, {"status": "error", "code": "VALIDATION", "message": "Confirm that you found this payment in your bank or UPI statement."})
        if (path, a) == ("admin/owners.php", "reset_password") and b_weak(body.get("password")):
            return self.send(422, {"status": "error", "code": "VALIDATION", "message": "Use 8 to 64 characters with letters and numbers, without spaces."})
        if (path, a) == ("admin/vendors.php", "set_status") and body.get("status") == "suspended" and not str(body.get("reason", "")).strip():
            return self.send(422, {"status": "error", "code": "VALIDATION", "message": "Missing reason"})
        if (path, a) in (("admin/vendors.php", "create_independent"), ("admin/vendors.php", "update_independent")):
            if str(body.get("mobile", "")) == "9000000001":   # the server refuses a mobile another vendor already uses
                return self.send(409, {"status": "error", "code": "DUPLICATE", "message": "Another vendor already uses this mobile number."})
        msg = MESSAGES.get((path, a))
        if not msg: return self.send(422, {"status": "error", "code": "VALIDATION", "message": "Unknown action."})
        data = DATA.get((path, a), lambda b: {})(body)
        self.send(201 if a == "create_independent" else 200, {"status": "success", "message": msg, "data": data})
    def log_message(self, *a): pass

ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
