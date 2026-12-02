"""Exercise the installed camera app and its exports on the CI Android emulator."""
import re
import subprocess
import tempfile
from pathlib import Path
import time
import xml.etree.ElementTree as ET

APP = "com.xcology.livelens.headneck"


def adb(*args, binary=False):
    data = subprocess.check_output(["adb", *args], timeout=30)
    return data if binary else data.decode().strip()


def until(get, description, seconds=45):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        match = get()
        if match:
            return match
        time.sleep(.7)
    raise AssertionError(description)


def labels():
    adb("shell", "uiautomator", "dump", "/data/local/tmp/lens-ui.xml")
    tree = ET.fromstring(adb("exec-out", "cat", "/data/local/tmp/lens-ui.xml"))
    return {n.get("text"): n.get("bounds") for n in tree.iter("node") if n.get("text")}


def click(label):
    bounds = until(lambda: labels().get(label), "No control named " + label)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", bounds))
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def find_export(collection, projection):
    base = "content://media/external/" + collection + "/media"
    rows = adb("shell", "content", "query", "--uri", base, "--projection", projection)
    for line in reversed(rows.splitlines()):
        if "Xcology-" in line:
            return base, line
    return None


assert adb("shell", "getprop", "ro.kernel.qemu") == "1", "This smoke test needs a disposable emulator"
adb("shell", "pm", "grant", APP, "android.permission.CAMERA")
adb("shell", "am", "start", "-W", "-n", APP + "/com.xcology.livelens.LensActivity")
until(lambda: {"Move your face into view", "Face tracked"} & labels().keys(), "No processed camera frames", 90)
click("Save photo")
def published(collection):
    result = find_export(collection, "_id:_display_name:is_pending")
    return result if result and "is_pending=0" in result[1] else None

base, row = until(lambda: published("images"), "No finalized photo")
def pull_export(row, folder):
    name = re.search(r"_display_name=(Xcology-[0-9]+\.(?:jpg|mp4))", row).group(1)
    with tempfile.TemporaryDirectory() as tmp:
        dest = Path(tmp) / name
        adb("pull", "/sdcard/" + folder + "/Xcology/" + name, str(dest))
        return dest.read_bytes()

image = pull_export(row, "Pictures")
assert len(image)>1000 and image.startswith(b"\xff\xd8"), "Unreadable JPEG export"

click("Record clip")
until(lambda: "Stop clip" in labels(), "Video encoder did not start")
time.sleep(4)
click("Stop clip")
until(lambda: "Record clip" in labels(), "Recorder did not stop")
base, row = until(lambda: published("video"), "No finalized MP4")
video = pull_export(row, "Movies")
assert b"ftyp" in video[:48] and b"moov" in video and b"mdat" in video, "Unreadable MP4 export"
assert b"avc1" in video and len(video)>2000, "Expected an H.264 video track"
print("Live camera, JPEG export and H.264 MP4 export passed on the emulator")

