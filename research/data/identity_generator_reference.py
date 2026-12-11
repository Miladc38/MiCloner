#!/usr/bin/env python3
"""Reference algorithm for Mi Cloner per-clone device identities (research/07 §B.5).
Port 1:1 to Kotlin (engine module). Deterministic per clone seed, unique across clones, never sequential.

  seed      = 32 random bytes from a CSPRNG (SecureRandom), generated ONCE per clone at first build
  field(x)  = HMAC-SHA256(seed, "micloner/identity/v1/" + x)  -> independent stream per field
  profile   = f(seed, chosen brand/model, real device's Build.VERSION.RELEASE + Build.ID)

Uniqueness: seeds are 256-bit random; derived ANDROID_ID is 64-bit -> collision chance between n clones is
~ n^2 / 2^65 (1e-15 for 10 000 clones). Mi Cloner still checks every new profile against all known profiles
(its registry + identity.json read from every installed clone's APK) and regenerates the seed on any clash.
"""
import hmac, hashlib, json, os, sys, uuid

NS = b"micloner/identity/v1/"

def stream(seed: bytes, field: str):
    """Endless deterministic byte stream for one field (HMAC-SHA256 in counter mode)."""
    i = 0
    while True:
        for b in hmac.new(seed, NS + field.encode() + i.to_bytes(4, "big"), hashlib.sha256).digest():
            yield b
        i += 1

def digits(seed, field, n):
    s = stream(seed, field); out = []
    while len(out) < n:
        b = next(s)
        if b < 250: out.append(str(b % 10))          # rejection sampling: no modulo bias
    return "".join(out)

def chars(seed, field, n, alphabet):
    s = stream(seed, field); out = []; lim = 256 - 256 % len(alphabet)
    while len(out) < n:
        b = next(s)
        if b < lim: out.append(alphabet[b % len(alphabet)])
    return "".join(out)

def luhn_check_digit(body14: str) -> str:
    total = 0
    for i, ch in enumerate(reversed(body14)):      # rightmost body digit gets doubled
        d = int(ch)
        if i % 2 == 0:
            d *= 2
            if d > 9: d -= 9
        total += d
    return str((10 - total % 10) % 10)

def luhn_ok(num: str) -> bool:
    return luhn_check_digit(num[:-1]) == num[-1]

def imei(seed, field, rbi: str, tac_pool=None):
    """15 digits: TAC(8) + SNR(6) + Luhn. With a model-specific TAC pool (not available from open data for current
    models, see §B.5) pick one; otherwise RBI prefix (35 = BABT, 86 = TAF China) + 6 random digits."""
    if tac_pool:
        tac = tac_pool[int(digits(seed, field + "/tacidx", 6)) % len(tac_pool)]
    else:
        tac = rbi + digits(seed, field + "/tac", 8 - len(rbi))
    body = tac + digits(seed, field + "/snr", 6)
    return body + luhn_check_digit(body)

BAD_ANDROID_IDS = {"0000000000000000", "9774d56d682e549c"}   # all-zero; well-known duplicate from Android 2.2 era

def android_id(seed):
    for k in range(16):
        v = chars(seed, f"android_id/{k}", 16, "0123456789abcdef")
        if v not in BAD_ANDROID_IDS and v.lstrip("0") and len(v.lstrip("0")) >= 13:
            return v
    raise RuntimeError("unreachable")

def mac(seed, field):
    b = [next(stream(seed, field + f"/{i}")) for i in range(6)]
    b[0] = (b[0] & 0b11111100) | 0b10   # unicast + locally administered (what Android's MAC randomisation uses)
    return ":".join(f"{x:02x}" for x in b)

SERIAL_FMT = {   # approximate public formats (inferred; cosmetic: unreadable by apps on Android 10+)
    "Samsung": ("R5C", 8, "0123456789ABCDEFGHJKLMNPQRSTVWXYZ"),
    "Google": ("", 14, "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ"),
    "Xiaomi": ("", 8, "0123456789abcdef"),
}
def serial(seed, brand):
    pre, n, alpha = SERIAL_FMT.get(brand, ("", 12, "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"))
    return pre + chars(seed, "serial", n, alpha)

def fill(template, seed, model):
    """Brand incremental/product templates: {d8} digits, {n3} digits, {h7} hex, {L4} letters, {yl}{ml} year/month letters."""
    import re
    def rep(m):
        k = m.group(1)
        if k == "device": return model["device"]
        if k == "model": return model["model"]
        if k == "modelCode": return model["model"].replace("SM-", "")
        kind, n = k[0], int(k[1:]) if k[1:].isdigit() else 1
        if k in ("yl", "ml", "c"): return chars(seed, "inc/" + k, 1, "ABCDEFGHIJKL" if k != "c" else "123456789")
        if kind in "dn": return digits(seed, "inc/" + k, n)
        if kind == "h": return chars(seed, "inc/" + k, n, "0123456789abcdef")
        if kind == "L": return chars(seed, "inc/" + k, n, "ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        return m.group(0)
    return re.sub(r"\{(\w+)\}", rep, template)

def make_profile(seed: bytes, brand: str, model: dict, meta: dict, real_release: str, real_build_id: str):
    product = fill(meta["product"], seed, model)
    inc = fill(meta["incremental"], seed, model)
    bbrand = model.get("buildBrand", meta["brand"])
    return {
        "schema": 1, "seedHex": seed.hex(), "profileId": str(uuid.UUID(bytes=hashlib.sha256(seed).digest()[:16], version=4)),
        "brandKey": brand, "marketingName": model["marketingName"],
        "build": {"MANUFACTURER": meta["manufacturer"], "BRAND": bbrand, "MODEL": model["model"], "DEVICE": model["device"],
                  "PRODUCT": product, "FINGERPRINT": f"{bbrand}/{product}/{model['device']}:{real_release}/{real_build_id}/{inc}:user/release-keys",
                  "INCREMENTAL": inc, "TYPE": "user", "TAGS": "release-keys"},
        "androidId": android_id(seed), "serial": serial(seed, brand),
        "imei": [imei(seed, "imei1", meta["imeiRbi"][0]), imei(seed, "imei2", meta["imeiRbi"][0])],
        "wifiMac": mac(seed, "wifi"), "bluetoothMac": mac(seed, "bt"),
        "gsfId": chars(seed, "gsf", 16, "0123456789abcdef"),
        "adId": str(uuid.UUID(bytes=hmac.new(seed, NS + b"adid", hashlib.sha256).digest()[:16], version=4)),
        "mediaDrmId": chars(seed, "drm", 64, "0123456789abcdef"),
    }

if __name__ == "__main__":
    db = json.load(open(os.path.join(os.path.dirname(__file__), "devices.json")))
    brand, name = (sys.argv[1], sys.argv[2]) if len(sys.argv) > 2 else ("Samsung", "Galaxy S26")
    model = next(m for m in db["brands"][brand] if m["marketingName"] == name)
    seen = set(); profiles = []
    for _ in range(5):                       # five clones, all "Galaxy S26"
        while True:
            seed = os.urandom(32)            # per-clone seed; persisted in the clone (assets) + Mi Cloner record
            p = make_profile(seed, brand, model, db["brandMeta"][brand], "16", "BP2A.250605.031.A3")
            key = (p["androidId"], p["imei"][0], p["serial"], p["build"]["INCREMENTAL"])
            if not any(k in seen for k in key): break   # regenerate on ANY field clash
        seen.update(key); profiles.append(p)
        assert all(luhn_ok(x) for x in p["imei"])
    for p in profiles:
        print(p["androidId"], p["imei"][0], p["serial"], p["build"]["FINGERPRINT"], p["wifiMac"])
    # determinism: same seed -> identical profile
    s = bytes.fromhex(profiles[0]["seedHex"])
    assert make_profile(s, brand, model, db["brandMeta"][brand], "16", "BP2A.250605.031.A3") == profiles[0]
    print("deterministic per seed: OK; Luhn OK; 5 distinct profiles")
