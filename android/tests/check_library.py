"""Checks the finished library: its permissions, its entry points, its processors and its memory-page layout."""
import io
import re
import struct
import sys
import zipfile
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
PERMISSIONS = {"SEND_SMS", "RECEIVE_SMS", "READ_SMS", "READ_PHONE_STATE"}
ENTRY = b"Java_com_goreecloud_messages_carrier_NativeAdmission_admit"


def load_alignments(elf):
    """Alignment of every loadable segment of a 64-bit little-endian ELF file."""
    assert elf[:6] == b"\x7fELF\x02\x01", "not a 64-bit library"
    offset, = struct.unpack_from("<Q", elf, 32)
    size, count = struct.unpack_from("<HH", elf, 54)
    headers = [struct.unpack_from("<IIQQQQQQ", elf, offset + i * size) for i in range(count)]
    return [h[7] for h in headers if h[0] == 1]


with zipfile.ZipFile(sys.argv[1]) as aar:
    manifest = ET.parse(io.BytesIO(aar.read("AndroidManifest.xml"))).getroot()
    permissions = {e.get(ANDROID + "name").removeprefix("android.permission.") for e in manifest.iter("uses-permission")}
    assert permissions == PERMISSIONS, f"unexpected permissions: {permissions ^ PERMISSIONS}"
    receivers = {e.get(ANDROID + "name").rsplit(".", 1)[1]: e for e in manifest.iter("receiver")}
    assert set(receivers) == {"SmsReceiver", "SmsResultReceiver"}, receivers.keys()
    assert receivers["SmsReceiver"].get(ANDROID + "permission") == "android.permission.BROADCAST_SMS"
    assert receivers["SmsResultReceiver"].get(ANDROID + "exported") == "false"
    assert not [e for tag in ("activity", "service", "provider") for e in manifest.iter(tag)], "unexpected entry point"

    libraries = {n for n in aar.namelist() if n.startswith("jni/") and n.endswith(".so")}
    assert libraries == {f"jni/{abi}/libmessages_android.so" for abi in ("arm64-v8a", "x86_64")}, libraries
    for name in sorted(libraries):
        elf = aar.read(name)
        assert set(re.findall(rb"Java_\w+", elf)) == {ENTRY}, "unexpected native entry point"
        alignments = load_alignments(elf)
        assert alignments and all(a >= 0x4000 for a in alignments), f"{name} does not fit 16 KB pages: {alignments}"
        print(name, len(elf), "bytes, 16 KB pages")
print("Permissions, receivers, processors and page layout are as reviewed.")
