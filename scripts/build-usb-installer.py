#!/usr/bin/env python3
"""
Builds an AOSP test-keys signed Recovery update.zip for Geely EX2 (IHU629G)
that:
  1. Enables WiFi ADB on TCP port 5555 (/data/property/persistent_properties)
  2. Stages and registers BOTH Smart Geely apps directly in Recovery:
     - com.geely.modehelper (sharedUserId=android.uid.system / 1000)
     - com.geely.assist.app (Smart Geely UI + arm64-v8a native libs)
  3. Cleanly aborts Recovery without wiping any user data.

Usage:
  python3 scripts/build-usb-installer.py [--out-dir /Users/admin/geely/geely-ex2-adb-unlock]
"""

import argparse
import hashlib
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSIST_APK = ROOT / "assistapp" / "assistapp.apk"
HELPER_APK = ROOT / "modehelper" / "modehelper.apk"
CERT_PEM = ROOT / "modehelper" / "platkey" / "platform.x509.pem"
KEY_PK8 = ROOT / "modehelper" / "platkey" / "platform.pk8"

FIRMWARE_DIRS = [
    "3C6025_SW0E22H0128H111100000_user_995",
    "3C6025_SW0E22H0306H111400000_user_995",
    "3C6025_SW0E22H0530H112100000_user_995",
]


def find_aapt() -> str:
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library" / "Android" / "sdk"))
    bt = sdk / "build-tools"
    if bt.is_dir():
        versions = sorted(bt.iterdir(), key=lambda p: [int(x) if x.isdigit() else x for x in re.split(r"(\d+)", p.name)])
        for v in reversed(versions):
            cand = v / "aapt"
            if cand.is_file():
                return str(cand)
    aapt = shutil.which("aapt")
    if aapt:
        return aapt
    raise RuntimeError("aapt not found in ANDROID_HOME/build-tools or PATH")


def read_apk_version_code(aapt: str, apk_path: Path) -> str:
    out = subprocess.check_output([aapt, "dump", "badging", str(apk_path)], text=True)
    m = re.search(r"versionCode='(\d+)'", out)
    if not m:
        raise RuntimeError(f"Could not parse versionCode from {apk_path}")
    return m.group(1)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def cert_der_hex(pem_path: Path) -> str:
    der = subprocess.check_output(["openssl", "x509", "-in", str(pem_path), "-outform", "DER"])
    return der.hex()


def make_updater_script(native_libs: list[str]) -> str:
    extract_libs_lines = []
    for lib_name in native_libs:
        extract_libs_lines.append(
            f'package_extract_file("smartgeely/lib/{lib_name}", "/tmp/sg-lib-{lib_name}");'
        )
    extract_libs_block = "\n".join(extract_libs_lines)

    return f'''ui_print(" ");
ui_print("==================================================");
ui_print("  SMART GEELY - USB ADB UNLOCK + AUTO INSTALLER");
ui_print(concat("  Unit: ", getprop("ro.product.device"), "   SW: ", getprop("ro.bicv.os.version")));
ui_print(concat("  Build: ", getprop("ro.build.version.incremental")));
ui_print("==================================================");
getprop("ro.product.device") == "IHU629G" || abort("Wrong device - IHU629G only");
ui_print("1/2: Enabling WiFi ADB on TCP port 5555...");
set_progress(0.200000);
mount("ext4", "EMMC", "/dev/block/platform/bootdevice/by-name/system", "/system");
mount("ext4", "EMMC", "/dev/block/platform/bootdevice/by-name/userdata", "/data");
ui_print(ifelse(is_mounted("/system"), "[OK] /system mounted", "[!!] /system NOT mounted"));
ui_print(ifelse(is_mounted("/data"), "[OK] /data mounted", "[!!] /data NOT mounted"));
is_mounted("/system") || abort("Failed to mount /system");
is_mounted("/data") || abort("Failed to mount /data");
run_program("/system/bin/sh", "-c", "f=/data/property/persistent_properties; st=/tmp/adb_enable.status; REC='\\\\012\\\\034\\\\012\\\\024persist.adb.tcp.port\\\\022\\\\0045555'; NEEDLE='\\\\024persist.adb.tcp.port\\\\022\\\\0045555'; before=0; [ -f \\"$f\\" ] && before=$(wc -c < \\"$f\\" | tr -d ' '); if [ ! -f \\"$f\\" ]; then if printf \\"$REC\\" > \\"$f\\"; then chmod 600 \\"$f\\"; out=created; else out=error_write; fi; elif grep -aqF \\"$(printf \\"$NEEDLE\\")\\" \\"$f\\"; then out=already; else if printf \\"$REC\\" >> \\"$f\\"; then out=added; else out=error_write; fi; fi; restorecon \\"$f\\" 2>/dev/null || :; after=0; [ -f \\"$f\\" ] && after=$(wc -c < \\"$f\\" | tr -d ' '); grep -aqF \\"$(printf \\"$NEEDLE\\")\\" \\"$f\\" || out=error_verify; printf 'status=%s (%s -> %s bytes)\\\\n' \\"$out\\" \\"$before\\" \\"$after\\" > \\"$st\\"");
ui_print("2/2: Installing Smart Geely + ModeHelper...");
set_progress(0.500000);
package_extract_file("smartgeely/modehelper.apk", "/tmp/sg-modehelper.apk");
package_extract_file("smartgeely/assistapp.apk", "/tmp/sg-assistapp.apk");
{extract_libs_block}
package_extract_file("smartgeely/stage-smartgeely.sh", "/tmp/stage-smartgeely.sh");
run_program("/system/bin/sh", "/tmp/stage-smartgeely.sh");
set_progress(1.000000);
ui_print("---");
ui_print(concat("ADB:        ", file_getprop("/tmp/adb_enable.status", "status")));
ui_print(concat("ModeHelper: ", file_getprop("/tmp/smartgeely-stage.status", "modehelper")));
ui_print(concat("SmartGeely: ", file_getprop("/tmp/smartgeely-stage.status", "assistapp")));
ui_print("---");
ui_print("After reboot: Smart Geely is ready, WiFi ADB on :5555");
ui_print("'Installation aborted' below is NORMAL (nothing wiped).");
ui_print("Hold the left steering/panel button to reboot.");
ui_print("==================================================");
abort("Done - ADB + Smart Geely installed - nothing wiped");
'''


def make_stage_script(
    cert_hex: str,
    helper_hash: str,
    helper_vcode: str,
    assist_hash: str,
    assist_vcode: str,
    native_libs: list[str],
) -> str:
    libs_list = " ".join(native_libs)
    return f'''#!/system/bin/sh
# Recovery-time registration of Smart Geely (com.geely.modehelper + com.geely.assist.app)
# so Android 9 accepts both APKs in /data/app on the next boot.
# Runs from updater-script after ADB is enabled; never aborts the updater (always exit 0).
PATH=/system/bin:/system/xbin:$PATH
status=/tmp/smartgeely-stage.status

st_helper="skipped_preflight"
st_assist="skipped_preflight"
write_status() {{
    printf 'modehelper=%s\\nassistapp=%s\\n' "$st_helper" "$st_assist" > "$status"
}}
write_status

reg=/data/system/packages.xml
new=/data/system/packages.xml.smartgeely-new
bak=/data/system/packages.xml.pre-smartgeely

helper_apk=/tmp/sg-modehelper.apk
helper_hash={helper_hash}
helper_vcode={helper_vcode}
helper_dest=/data/app/com.geely.modehelper-smartgeely
helper_stage=/data/app/vmdl-sg-modehelper.tmp

assist_apk=/tmp/sg-assistapp.apk
assist_hash={assist_hash}
assist_vcode={assist_vcode}
assist_dest=/data/app/com.geely.assist.app-smartgeely
assist_stage=/data/app/vmdl-sg-assistapp.tmp
assist_libs="{libs_list}"

# DER hex of AOSP platform test-key certificate (matched in full against target packages.xml).
cert={cert_hex}

for tool in grep sed sort tail head cut wc sha256sum chown chmod chcon ls mv cp rm sync mkdir; do
    command -v "$tool" >/dev/null 2>&1 || exit 0
done
[ -d /data/app ] && [ ! -L /data/app ] || exit 0
[ -f "$reg" ] && [ ! -L "$reg" ] && [ -r "$reg" ] || exit 0
[ "$(head -c 5 "$reg")" = "<?xml" ] || exit 0
[ "$(grep -c '^</packages>$' "$reg")" = 1 ] || exit 0
if [ -e /data/system/packages-backup.xml ]; then
    st_helper="skipped_registry_backup_present"
    st_assist="skipped_registry_backup_present"
    write_status
    exit 0
fi

# Find target's cert index for AOSP platform key.
found=$(grep -o "<cert index=\\"[0-9]*\\" key=\\"$cert\\"" "$reg" | head -n 1)
if [ -z "$found" ]; then
    st_helper="skipped_cert_not_found"
    st_assist="skipped_cert_not_found"
    write_status
    exit 0
fi
idx=$(printf '%s' "$found" | sed 's/^<cert index="\\([0-9]*\\)".*/\\1/')
case "$idx" in ''|*[!0-9]*) exit 0 ;; esac

# Next free uid for com.geely.assist.app (strictly above every existing uid, >= 10000).
top=$(grep -oE '[uU]serId="[0-9]+"' "$reg" | cut -d'"' -f2 | sort -n | tail -n 1)
[ -n "$top" ] || top=9999
[ "$top" -ge 9999 ] || top=9999
assist_uid=$((top + 1))
[ "$assist_uid" -le 19999 ] || exit 0

do_helper=1
if grep -q 'name="com.geely.modehelper"' "$reg"; then
    do_helper=0
    st_helper="already_installed"
else
    for existing in /data/app/*com.geely.modehelper* /data/app-private/*com.geely.modehelper*; do
        if [ -e "$existing" ] || [ -L "$existing" ]; then
            do_helper=0
            st_helper="skipped_existing_path"
            break
        fi
    done
fi

do_assist=1
if grep -q 'name="com.geely.assist.app"' "$reg"; then
    do_assist=0
    st_assist="already_installed"
else
    for existing in /data/app/*com.geely.assist.app* /data/app-private/*com.geely.assist.app*; do
        if [ -e "$existing" ] || [ -L "$existing" ]; then
            do_assist=0
            st_assist="skipped_existing_path"
            break
        fi
    done
fi

if [ "$do_helper" = 0 ] && [ "$do_assist" = 0 ]; then
    write_status
    exit 0
fi

# Verify hashes of APKs we plan to install.
if [ "$do_helper" = 1 ]; then
    actual=$(sha256sum "$helper_apk" 2>/dev/null) || {{ do_helper=0; st_helper="error_missing_apk"; }}
    if [ "$do_helper" = 1 ] && [ "${{actual%% *}}" != "$helper_hash" ]; then
        do_helper=0
        st_helper="error_hash_mismatch"
    fi
fi

if [ "$do_assist" = 1 ]; then
    actual=$(sha256sum "$assist_apk" 2>/dev/null) || {{ do_assist=0; st_assist="error_missing_apk"; }}
    if [ "$do_assist" = 1 ] && [ "${{actual%% *}}" != "$assist_hash" ]; then
        do_assist=0
        st_assist="error_hash_mismatch"
    fi
fi

if [ "$do_helper" = 0 ] && [ "$do_assist" = 0 ]; then
    write_status
    exit 0
fi

cleanup() {{
    rm -rf "$helper_stage" "$assist_stage" "$new"
}}
trap cleanup EXIT

# Stage ModeHelper APK
if [ "$do_helper" = 1 ]; then
    st_helper="error_staging"
    write_status
    rm -rf "$helper_stage"
    mkdir -p "$helper_stage" || {{ do_helper=0; }}
    if [ "$do_helper" = 1 ]; then
        cp "$helper_apk" "$helper_stage/base.apk" || {{ do_helper=0; }}
    fi
    if [ "$do_helper" = 1 ]; then
        actual=$(sha256sum "$helper_stage/base.apk")
        [ "${{actual%% *}}" = "$helper_hash" ] || {{ do_helper=0; }}
    fi
    if [ "$do_helper" = 1 ]; then
        chown 1000:1000 "$helper_stage" "$helper_stage/base.apk" || {{ do_helper=0; }}
        chmod 0755 "$helper_stage" || {{ do_helper=0; }}
        chmod 0644 "$helper_stage/base.apk" || {{ do_helper=0; }}
        chcon u:object_r:apk_data_file:s0 "$helper_stage" "$helper_stage/base.apk" || {{ do_helper=0; }}
    fi
fi

# Stage Smart Geely UI APK + arm64 native libraries
if [ "$do_assist" = 1 ]; then
    st_assist="error_staging"
    write_status
    rm -rf "$assist_stage"
    mkdir -p "$assist_stage/lib/arm64" || {{ do_assist=0; }}
    if [ "$do_assist" = 1 ]; then
        cp "$assist_apk" "$assist_stage/base.apk" || {{ do_assist=0; }}
    fi
    if [ "$do_assist" = 1 ]; then
        actual=$(sha256sum "$assist_stage/base.apk")
        [ "${{actual%% *}}" = "$assist_hash" ] || {{ do_assist=0; }}
    fi
    if [ "$do_assist" = 1 ]; then
        for lib in $assist_libs; do
            cp "/tmp/sg-lib-$lib" "$assist_stage/lib/arm64/$lib" || {{ do_assist=0; break; }}
            chown 1000:1000 "$assist_stage/lib/arm64/$lib" || {{ do_assist=0; break; }}
            chmod 0755 "$assist_stage/lib/arm64/$lib" || {{ do_assist=0; break; }}
            chcon u:object_r:apk_data_file:s0 "$assist_stage/lib/arm64/$lib" || {{ do_assist=0; break; }}
        done
    fi
    if [ "$do_assist" = 1 ]; then
        chown 1000:1000 "$assist_stage" "$assist_stage/base.apk" "$assist_stage/lib" "$assist_stage/lib/arm64" || {{ do_assist=0; }}
        chmod 0755 "$assist_stage" "$assist_stage/lib" "$assist_stage/lib/arm64" || {{ do_assist=0; }}
        chmod 0644 "$assist_stage/base.apk" || {{ do_assist=0; }}
        chcon u:object_r:apk_data_file:s0 "$assist_stage" "$assist_stage/base.apk" "$assist_stage/lib" "$assist_stage/lib/arm64" || {{ do_assist=0; }}
    fi
fi

if [ "$do_helper" = 0 ] && [ "$do_assist" = 0 ]; then
    write_status
    exit 0
fi
sync || exit 0

# Build updated packages.xml (insert new <package> blocks right before </packages>).
last=$(grep -n '^</packages>$' "$reg" | cut -d: -f1)
head -n $((last - 1)) "$reg" > "$new" || exit 0

if [ "$do_helper" = 1 ]; then
    {{
        printf '    <package name="com.geely.modehelper" codePath="%s" nativeLibraryPath="%s/lib" publicFlags="537443908" privateFlags="0" ft="1a1821176a8" it="1a182117a05" ut="1a182117a05" version="%s" sharedUserId="1000">\\n' "$helper_dest" "$helper_dest" "$helper_vcode"
        printf '        <sigs count="1" schemeVersion="2">\\n            <cert index="%s" />\\n        </sigs>\\n' "$idx"
        printf '    </package>\\n'
    }} >> "$new" || exit 0
fi

if [ "$do_assist" = 1 ]; then
    {{
        printf '    <package name="com.geely.assist.app" codePath="%s" nativeLibraryPath="%s/lib" primaryCpuAbi="arm64-v8a" publicFlags="537443908" privateFlags="0" ft="1a1821176a8" it="1a182117a05" ut="1a182117a05" version="%s" userId="%s">\\n' "$assist_dest" "$assist_dest" "$assist_vcode" "$assist_uid"
        printf '        <sigs count="1" schemeVersion="2">\\n            <cert index="%s" />\\n        </sigs>\\n' "$idx"
        printf '        <perms>\\n'
        for perm in com.geely.modehelper.permission.CONTROL android.permission.INTERNET android.permission.ACCESS_NETWORK_STATE \\
            android.permission.READ_EXTERNAL_STORAGE android.permission.WRITE_EXTERNAL_STORAGE android.permission.RECORD_AUDIO \\
            android.permission.SYSTEM_ALERT_WINDOW android.permission.FOREGROUND_SERVICE android.permission.BIND_APPWIDGET; do
            printf '            <item name="%s" granted="true" flags="0" />\\n' "$perm"
        done
        printf '        </perms>\\n    </package>\\n'
    }} >> "$new" || exit 0
fi

tail -n +"$last" "$reg" >> "$new" || exit 0

# Sanity checks on new packages.xml
[ "$(grep -c '^</packages>$' "$new")" = 1 ] || exit 0
[ "$(wc -c < "$new")" -gt "$(wc -c < "$reg")" ] || exit 0
if [ "$do_helper" = 1 ]; then
    [ "$(grep -c 'name="com.geely.modehelper"' "$new")" = 1 ] || exit 0
fi
if [ "$do_assist" = 1 ]; then
    [ "$(grep -c 'name="com.geely.assist.app"' "$new")" = 1 ] || exit 0
fi

cp "$reg" "$bak" || exit 0
chown 1000:1000 "$new" || exit 0
chmod 0660 "$new" || exit 0
chcon u:object_r:system_data_file:s0 "$new" || exit 0
sync || exit 0

# Move staged directories into /data/app
if [ "$do_helper" = 1 ]; then
    [ ! -e "$helper_dest" ] && [ ! -L "$helper_dest" ] || exit 0
    mv "$helper_stage" "$helper_dest" || exit 0
fi
if [ "$do_assist" = 1 ]; then
    [ ! -e "$assist_dest" ] && [ ! -L "$assist_dest" ] || {{ [ "$do_helper" = 1 ] && rm -rf "$helper_dest"; exit 0; }}
    mv "$assist_stage" "$assist_dest" || {{ [ "$do_helper" = 1 ] && rm -rf "$helper_dest"; exit 0; }}
fi

if ! mv "$new" "$reg"; then
    [ "$do_helper" = 1 ] && rm -rf "$helper_dest"
    [ "$do_assist" = 1 ] && rm -rf "$assist_dest"
    [ "$do_helper" = 1 ] && st_helper="error_registry_write"
    [ "$do_assist" = 1 ] && st_assist="error_registry_write"
    write_status
    exit 0
fi
trap - EXIT
sync

if [ "$do_helper" = 1 ]; then
    if grep -q 'name="com.geely.modehelper"' "$reg"; then st_helper="installed_ok"; else st_helper="error_verify"; fi
fi
if [ "$do_assist" = 1 ]; then
    if grep -q 'name="com.geely.assist.app"' "$reg"; then st_assist="installed_ok"; else st_assist="error_verify"; fi
fi
write_status
exit 0
'''


def sign_ota_zip(unsigned_zip: Path, signed_zip: Path, cert_pem: Path, key_pk8: Path) -> None:
    raw = unsigned_zip.read_bytes()
    # Verify standard EOCD with 0-length comment at EOF
    if raw[-22:-18] != b"PK\x05\x06" or raw[-2:] != b"\x00\x00":
        raise RuntimeError("Unexpected ZIP EOCD structure (expected 0-length comment)")
    signed_data = raw[:-2]  # Everything before the 2-byte comment length field

    with tempfile.NamedTemporaryFile() as f_in, tempfile.NamedTemporaryFile() as f_sig:
        f_in.write(signed_data)
        f_in.flush()
        subprocess.check_call([
            "openssl", "cms", "-sign", "-binary", "-outform", "DER",
            "-noattr", "-md", "sha1",
            "-signer", str(cert_pem),
            "-inkey", str(key_pk8),
            "-in", f_in.name,
            "-out", f_sig.name,
        ])
        sig_der = Path(f_sig.name).read_bytes()

    prefix = b"Signed by SignApk\x00"
    sig_start = len(sig_der) + 6
    comment_len = len(prefix) + len(sig_der) + 6
    footer = struct.pack("<HHH", sig_start, 0xFFFF, comment_len)
    comment = prefix + sig_der + footer
    assert len(comment) == comment_len

    final_bytes = signed_data + struct.pack("<H", comment_len) + comment
    signed_zip.write_bytes(final_bytes)

    # Self-verify using openssl cms -verify
    with tempfile.NamedTemporaryFile() as f_in, tempfile.NamedTemporaryFile() as f_sig:
        verify_data = final_bytes[: len(final_bytes) - comment_len - 2]
        verify_sig = final_bytes[len(final_bytes) - sig_start : len(final_bytes) - 6]
        f_in.write(verify_data)
        f_in.flush()
        f_sig.write(verify_sig)
        f_sig.flush()
        subprocess.check_call([
            "openssl", "cms", "-verify", "-binary", "-inform", "DER",
            "-in", f_sig.name,
            "-content", f_in.name,
            "-noverify",
            "-certfile", str(cert_pem),
            "-out", "/dev/null",
        ], stderr=subprocess.DEVNULL)


def main() -> None:
    parser = argparse.ArgumentParser(description="Build Smart Geely USB Recovery update.zip")
    parser.add_argument(
        "--out-dir",
        default="/Users/admin/geely/geely-ex2-adb-unlock",
        help="Root folder containing the 3 firmware directories",
    )
    parser.add_argument(
        "--donor-zip",
        default="",
        help="Path to an existing Geely EX2 update.zip containing update-binary, otacert, metadata",
    )
    args = parser.parse_args()

    for p in (ASSIST_APK, HELPER_APK, CERT_PEM, KEY_PK8):
        if not p.is_file():
            sys.exit(f"Missing required file: {p}")

    out_root = Path(args.out_dir)
    donor_zip = Path(args.donor_zip) if args.donor_zip else out_root / FIRMWARE_DIRS[0] / "OS" / "update.zip"
    if not donor_zip.is_file():
        sys.exit(f"Missing donor update.zip: {donor_zip}")

    aapt = find_aapt()
    assist_vcode = read_apk_version_code(aapt, ASSIST_APK)
    helper_vcode = read_apk_version_code(aapt, HELPER_APK)
    assist_hash = sha256_file(ASSIST_APK)
    helper_hash = sha256_file(HELPER_APK)
    cert_hex = cert_der_hex(CERT_PEM)

    print(f"assistapp.apk:  vCode={assist_vcode} sha256={assist_hash[:12]}...")
    print(f"modehelper.apk: vCode={helper_vcode} sha256={helper_hash[:12]}...")

    # Extract donor recovery binary & metadata
    with zipfile.ZipFile(donor_zip, "r") as dz:
        update_binary = dz.read("META-INF/com/google/android/update-binary")
        otacert = dz.read("META-INF/com/android/otacert")
        metadata = dz.read("META-INF/com/android/metadata")

    # Extract arm64-v8a native libs from assistapp.apk
    native_libs: dict[str, bytes] = {}
    with zipfile.ZipFile(ASSIST_APK, "r") as az:
        for name in az.namelist():
            if name.startswith("lib/arm64-v8a/") and name.endswith(".so"):
                base = os.path.basename(name)
                native_libs[base] = az.read(name)
    lib_names = sorted(native_libs.keys())
    print(f"Native arm64-v8a libs: {lib_names}")

    updater_script = make_updater_script(lib_names).encode("utf-8")
    stage_script = make_stage_script(
        cert_hex=cert_hex,
        helper_hash=helper_hash,
        helper_vcode=helper_vcode,
        assist_hash=assist_hash,
        assist_vcode=assist_vcode,
        native_libs=lib_names,
    ).encode("utf-8")

    with tempfile.TemporaryDirectory() as td:
        unsigned = Path(td) / "unsigned.zip"
        signed = Path(td) / "update.zip"
        with zipfile.ZipFile(unsigned, "w", compression=zipfile.ZIP_DEFLATED) as z:
            z.writestr("META-INF/com/google/android/updater-script", updater_script)
            z.writestr("META-INF/com/google/android/update-binary", update_binary)
            z.writestr("META-INF/com/android/otacert", otacert)
            z.writestr("META-INF/com/android/metadata", metadata)
            z.write(HELPER_APK, "smartgeely/modehelper.apk")
            z.write(ASSIST_APK, "smartgeely/assistapp.apk")
            for lib_name in lib_names:
                z.writestr(f"smartgeely/lib/{lib_name}", native_libs[lib_name])
            z.writestr("smartgeely/stage-smartgeely.sh", stage_script)

        sign_ota_zip(unsigned, signed, CERT_PEM, KEY_PK8)
        final_hash = sha256_file(signed)
        final_size = signed.stat().st_size
        print(f"Signed update.zip verified OK! size={final_size:,} bytes sha256={final_hash[:12]}...")

        for fw_dir in FIRMWARE_DIRS:
            dest = out_root / fw_dir / "OS" / "update.zip"
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(signed, dest)
            print(f"  -> {dest}")


if __name__ == "__main__":
    main()
