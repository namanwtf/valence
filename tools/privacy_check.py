#!/usr/bin/env python3
"""Fail if a Valence APK could reach the network, track the user, or run in the background.

Usage: privacy_check.py [--aapt2 PATH] [--dexdump PATH] [--own-classes-only] APK...

Checks, per APK:
  * every permission is in ALLOWED_PERMISSIONS (each one belongs to a feature the user turns on; see the manifest);
    nothing in NEVER_ALLOWED is declared: no INTERNET, no network state, no wake lock, no foreground service, no boot receiver,
    no exact alarms, no QUERY_ALL_PACKAGES;
  * the application sets android:allowBackup="false";
  * no component has a foreground-service type;
  * no class of the dex files references network classes (NETWORK_CLASSES: java.net sockets, addresses and URL connections,
    java.nio socket channels, javax.net, android.net.Network and ConnectivityManager, android.net.http, Cronet, okhttp,
    Retrofit, Volley, Ktor, WebView, DownloadManager), found with the SDK's dexdump. For minified APKs (qa, release)
    every class is checked: R8 has removed library code nothing reaches. A debug APK carries whole libraries, used or not, so
    --own-classes-only limits the network check to Valence's own classes (io.github.namanwtf.*) there;
  * no analytics, crash-reporting or ad SDK class appears in the dex files.
"""
import argparse
import glob
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ALLOWED_PERMISSIONS = {
    # Pull the notification shade or quick settings down with a swipe on the home screen (normal permission; nothing is read).
    "android.permission.EXPAND_STATUS_BAR",
    # Open the system's uninstall confirmation from an app's menu (normal permission; the system asks the user).
    "android.permission.REQUEST_DELETE_PACKAGES",
    # At a Glance's next calendar event: a runtime permission asked for only when the user turns that setting on.
    "android.permission.READ_CALENDAR",
    # Contacts in drawer search: a runtime permission asked for only when the user turns that setting on.
    "android.permission.READ_CONTACTS",
}
NEVER_ALLOWED = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
    "android.permission.CHANGE_WIFI_STATE",
    "android.permission.WAKE_LOCK",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.SCHEDULE_EXACT_ALARM",
    "android.permission.USE_EXACT_ALARM",
    "android.permission.QUERY_ALL_PACKAGES",
    "android.permission.READ_PHONE_STATE",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.ACCESS_BACKGROUND_LOCATION",
    "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
    "android.permission.RECORD_AUDIO",
    "android.permission.CAMERA",
}
# Permissions the build tools add to every debug or minified APK for their own use: the app's own dynamic-receiver guard.
SELF_PERMISSION_SUFFIX = ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"

NETWORK_CLASSES = [
    "Ljava/net/Socket;", "Ljava/net/ServerSocket;", "Ljava/net/DatagramSocket;", "Ljava/net/HttpURLConnection;",
    "Ljava/net/URLConnection;", "Ljavax/net/", "Lokhttp3/", "Lretrofit2/", "Landroid/net/ConnectivityManager;",
    "Landroid/webkit/WebView;", "Landroid/app/DownloadManager;", "Ljava/nio/channels/SocketChannel;",
    "Ljava/nio/channels/DatagramChannel;", "Ljava/nio/channels/ServerSocketChannel;", "Ljava/net/InetAddress;",
    "Ljava/net/URL;.openConnection", "Ljava/net/URL;.openStream", "Ljava/net/URL;.getContent", "Landroid/net/http/",
    "Lorg/chromium/net/", "Lcom/android/volley/", "Lio/ktor/", "Ljava/net/MulticastSocket;", "Ljava/net/Inet4Address;",
    "Ljava/net/Inet6Address;", "Ljava/net/InetSocketAddress;", "Ljava/net/JarURLConnection;", "Landroid/net/Network;",
    "Landroid/net/SSLCertificateSocketFactory;", "Ljava/nio/channels/AsynchronousSocketChannel;",
    "Ljava/nio/channels/AsynchronousServerSocketChannel;",
]
TRACKERS = [
    "Lcom/google/firebase/", "Lcom/google/android/gms/", "Lcom/crashlytics/", "Lio/sentry/", "Lcom/bugsnag/",
    "Lcom/facebook/", "Lcom/flurry/", "Lcom/amplitude/", "Lcom/mixpanel/", "Lcom/appsflyer/", "Lcom/adjust/",
    "Lorg/acra/", "Lcom/instabug/", "Lcom/onesignal/", "Lcom/microsoft/appcenter/", "Lio/branch/",
]


def find_tool(name, given):
    if given:
        return given
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if home:
        found = sorted(glob.glob(os.path.join(home, "build-tools", "*", name)))
        if found:
            return found[-1]
    path = shutil.which(name)
    if path:
        return path
    sys.exit(f"cannot find {name}: set ANDROID_HOME or pass --{name}")


def check_manifest(aapt2, apk):
    errors = []
    perms = subprocess.run([aapt2, "dump", "permissions", apk], check=True, capture_output=True, text=True).stdout
    declared = set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", perms))
    for p in sorted(declared):
        if p.endswith(SELF_PERMISSION_SUFFIX):
            continue
        if p in NEVER_ALLOWED:
            errors.append(f"declares {p}, which Valence never uses")
        elif p not in ALLOWED_PERMISSIONS:
            errors.append(f"declares {p}, which is not on the allowed list (tools/privacy_check.py)")
    tree = subprocess.run([aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk], check=True,
                          capture_output=True, text=True).stdout
    app = re.search(r"E: application.*?(?=\n\s+E: )", tree, re.S)
    if not app or not re.search(r"allowBackup\(0x[0-9a-f]+\)=(false\b|\(type 0x12\)0x0\b)", app.group(0)):
        errors.append("application does not set android:allowBackup=\"false\"")
    if "foregroundServiceType" in tree:
        errors.append("a component declares a foreground-service type")
    return errors


def dex_references(dexdump, apk):
    text = []
    with tempfile.TemporaryDirectory() as tmp:
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                if re.fullmatch(r"classes\d*\.dex", name):
                    path = z.extract(name, tmp)
                    out = subprocess.run([dexdump, "-d", path], check=True, capture_output=True, text=True,
                                         errors="replace").stdout
                    text.append(out)
    return "\n".join(text)


OWN_PREFIXES = ("Lio/github/namanwtf/",)


def split_classes(dump):
    """{class descriptor: its dexdump text} for every class in the dump."""
    parts = re.split(r"^\s*Class descriptor\s*:\s*'([^']+)'", dump, flags=re.M)
    return {parts[i]: parts[i + 1] for i in range(1, len(parts) - 1, 2)}


def network_violations(classes, own_only):
    found = []
    for name, body in sorted(classes.items()):
        if own_only and not name.startswith(OWN_PREFIXES):
            continue
        for cls in NETWORK_CLASSES:
            if cls in body:
                found.append(f"{name} references network class {cls}")
    return found


def check_dex(dexdump, apk, own_only=False):
    errors = []
    dump = dex_references(dexdump, apk)
    classes = split_classes(dump)
    if not classes:
        return ["no dex code found (could not check)"]
    if not any(c.startswith(OWN_PREFIXES) for c in classes):
        errors.append("no class of Valence's own packages found (are the names kept? see app/proguard-rules.pro)")
    errors += network_violations(classes, own_only)
    for cls in TRACKERS:
        if cls in dump:
            errors.append(f"dex contains tracker/analytics class {cls}")
    return errors


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--aapt2")
    ap.add_argument("--dexdump")
    ap.add_argument("--own-classes-only", action="store_true")
    ap.add_argument("apks", nargs="+")
    args = ap.parse_args(argv)
    aapt2 = find_tool("aapt2", args.aapt2)
    dexdump = find_tool("dexdump", args.dexdump)
    failed = False
    for apk in args.apks:
        errors = check_manifest(aapt2, apk) + check_dex(dexdump, apk, args.own_classes_only)
        if errors:
            failed = True
            for e in errors:
                print(f"::error::{os.path.basename(apk)}: {e}")
        else:
            print(f"ok: {os.path.basename(apk)}: no network, no trackers, no background work")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
