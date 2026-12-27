#!/usr/bin/env python3
"""Builds ui/src/main/assets/chrome_policies.json from Chromium's policy definitions.

Usage: tools/chrome_policies.py <chromium>/components/policy/resources/templates/policy_definitions

Keeps every policy Chrome supports on Android today, except deprecated ones and those that only
work through Google's cloud management (a device owner can't set those).
"""
import glob, json, os, re, sys
import yaml

src = sys.argv[1]
out_path = os.path.join(os.path.dirname(__file__), "..", "ui", "src", "main", "assets", "chrome_policies.json")

GROUPS = {
    "GenerativeAI": "AI features", "ContentSettings": "Site permissions", "SafeBrowsing": "Safe Browsing",
    "DefaultSearchProvider": "Search engine", "PasswordManager": "Passwords", "PrivacySandbox": "Ad privacy",
    "Proxy": "Proxy", "Network": "Network", "LocalNetworkAccessSettings": "Local network access",
    "HTTPAuthentication": "Sign-in to servers (HTTP authentication)", "CertificateManagement": "Certificates",
    "CryptographyCompliance": "Cryptography", "ScreenCapture": "Screen capture", "WebRtc": "WebRTC (calls in pages)",
    "Startup": "Home page and new tab", "Signin": "Chrome sign-in", "Extensions": "Extensions",
    "CloudReporting": "Reporting", "ProtectedContent": "Protected content", "Printing": "Printing",
    "Sharing": "Sharing", "GoogleCast": "Casting", "Miscellaneous": "Everything else",
}

def clean(text):
    if not text: return ""
    text = re.sub(r"<ph [^>]*>(.*?)</ph>", lambda m: (re.search(r"<ex>(.*?)</ex>", m.group(1), re.S) or [None, re.sub(r"<ex>.*?</ex>", "", m.group(1), flags=re.S)])[1], text, flags=re.S)
    paras = [re.sub(r"\s+", " ", p).strip() for p in re.split(r"\n\s*\n", text)]
    return "\n\n".join(p for p in paras if p)

def android_range(d):
    for s in d.get("supported_on", []) or []:
        if s.startswith("android:"):
            lo, _, hi = s.split(":")[1].partition("-")
            return int(lo), hi
    return None

def on_android(item):
    so = item.get("supported_on")
    return so is None or any(s.startswith("android:") and s.endswith("-") for s in so)

policies = []
for f in sorted(glob.glob(os.path.join(src, "*", "*.yaml"))):
    name = os.path.basename(f)[:-5]
    d = yaml.safe_load(open(f))
    if not isinstance(d, dict) or "schema" not in d: continue
    rng = android_range(d)
    if rng is None or rng[1]: continue
    if d.get("deprecated") or (d.get("features") or {}).get("cloud_only"): continue
    schema, items = d["schema"], [i for i in (d.get("items") or []) if on_android(i)]
    t = schema.get("type")
    options = []
    if t == "boolean": kind = "bool"
    elif t in ("integer", "string") and ("enum" in schema or items):
        kind = "choice"
        options = [{"v": i["value"], "label": clean(i.get("caption")) or str(i["value"])} for i in items if "value" in i]
    elif t == "integer": kind = "int"
    elif t == "string": kind = "text"
    elif t == "array" and (schema.get("items") or {}).get("type") == "string": kind = "list"
    else: kind = "json"
    p = {"name": name, "title": clean(d.get("caption")) or name, "desc": clean(d.get("desc")),
         "group": GROUPS.get(f.split(os.sep)[-2], f.split(os.sep)[-2]), "min": rng[0], "kind": kind}
    if options: p["options"] = options
    if kind == "bool":
        labels = {i["value"]: clean(i.get("caption")) for i in items if isinstance(i.get("value"), bool)}
        if labels.get(True): p["on"] = labels[True]
        if labels.get(False): p["off"] = labels[False]
    if isinstance(d.get("default"), (bool, int, str)) and kind in ("bool", "choice"): p["default"] = d["default"]
    ex = d.get("example_value")
    if kind == "json" and ex is not None: p["example"] = json.dumps(ex, indent=2)
    elif kind == "list" and isinstance(ex, list): p["example"] = "\n".join(map(str, ex))
    elif kind in ("text", "int") and ex is not None: p["example"] = str(ex)
    policies.append(p)

json.dump(policies, open(out_path, "w"), ensure_ascii=False, separators=(",", ":"))
print(len(policies), "policies ->", os.path.normpath(out_path))
