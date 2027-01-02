#!/usr/bin/env python3
"""Temporary R3 repro UI driver: market-install comic/novel on emulator via uiautomator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

MARKET_TITLES = ("插件市场", "Plugin Market")
INSTALL_LABELS = ("安装", "Install")
CONFIRM_LABELS = ("同意并安装", "Agree & install")
DRAWER_LABELS = ("打开侧边栏", "Open sidebar", "Open navigation menu")


def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True, text=True).stdout


def dump_nodes():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
        xml = adb("exec-out", "cat", "/sdcard/window.xml")
        if xml.strip().startswith("<?xml"):
            try:
                root = ET.fromstring(xml)
            except Exception:
                continue
            nodes = []
            for n in root.iter("node"):
                t = n.attrib.get("text", "")
                cd = n.attrib.get("content-desc", "")
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
                if not m:
                    continue
                x1, y1, x2, y2 = map(int, m.groups())
                if (t or cd) and x2 > x1 and y2 > y1:
                    nodes.append({
                        "text": t, "desc": cd,
                        "x": (x1 + x2) // 2, "y": (y1 + y2) // 2,
                        "x1": x1, "y1": y1, "x2": x2, "y2": y2,
                    })
            return nodes
        time.sleep(0.5)
    return []


def visible_summary(nodes):
    return " | ".join(f"{n['text'] or n['desc']}@{n['x']},{n['y']}" for n in nodes)


def wait_for(pred, desc, timeout=90, interval=1.0):
    deadline = time.time() + timeout
    last = []
    while time.time() < deadline:
        last = dump_nodes()
        for n in last:
            if pred(n):
                return n
        time.sleep(interval)
    print(f"[ui] TIMEOUT waiting for {desc}; visible: {visible_summary(last)}", flush=True)
    return None


def wait_text_any(texts, timeout=90):
    for t in texts:
        n = wait_for(lambda n, t=t: n["text"] == t or n["desc"] == t, repr(t), timeout)
        if n:
            return n
    return None


def wait_texts(texts, timeout=90):
    deadline = time.time() + timeout
    last = []
    while time.time() < deadline:
        last = dump_nodes()
        for n in last:
            if n["text"] in texts or n["desc"] in texts:
                return n
        time.sleep(1.0)
    print(f"[ui] TIMEOUT waiting for any of {texts}; visible: {visible_summary(last)}", flush=True)
    return None


def tap(node):
    adb("shell", "input", "tap", str(node["x"]), str(node["y"]))
    time.sleep(1.2)


def swipe_up():
    adb("shell", "input", "swipe", "540", "1600", "540", "900", "400")
    time.sleep(1.2)


def open_drawer():
    node = wait_for(
        lambda n: any(label in (n["desc"] + n["text"]) for label in DRAWER_LABELS),
        "drawer button",
        60,
    )
    if node is None:
        tap({"x": 60, "y": 130})
    else:
        tap(node)


def open_market():
    open_drawer()
    market = wait_texts(("市场", "Market"), 30)
    if market is None:
        raise RuntimeError("drawer has no market entry")
    tap(market)
    if wait_texts(MARKET_TITLES, 30) is None:
        raise RuntimeError("market panel did not open")


def find_install_for(plugin_id):
    """Scroll until plugin id is visible and an install button below it exists."""
    for _ in range(10):
        nodes = dump_nodes()
        title_node = next((n for n in nodes if plugin_id in n["text"]), None)
        if title_node:
            buttons = [
                n for n in nodes
                if n["text"] in INSTALL_LABELS and n["y1"] >= title_node["y1"] - 20
            ]
            if buttons:
                buttons.sort(key=lambda n: n["y1"])
                return buttons[0]
        swipe_up()
    return None


def install_plugin(plugin_id, tag, logdir):
    print(f"[ui] === installing {plugin_id} ===", flush=True)
    node = find_install_for(plugin_id)
    if node is None:
        raise RuntimeError(f"no install button for {plugin_id}")
    tap(node)
    confirm = wait_texts(CONFIRM_LABELS, 180)
    if confirm is None:
        raise RuntimeError(f"no confirm dialog for {plugin_id}")
    time.sleep(0.5)
    tap(confirm)
    print(f"[ui] confirmed install for {plugin_id}, waiting for outcome", flush=True)
    time.sleep(12)
    log = adb("logcat", "-d", "-v", "threadtime")
    with open(f"{logdir}/{tag}-logcat.txt", "w", encoding="utf-8") as f:
        f.write(log)
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
    with open(f"{logdir}/{tag}-ui.xml", "w", encoding="utf-8") as f:
        f.write(adb("exec-out", "cat", "/sdcard/window.xml"))
    shot = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True)
    with open(f"{logdir}/{tag}-screen.png", "wb") as f:
        f.write(shot.stdout)
    lines = [
        ln for ln in log.splitlines()
        if "DockBox/" in ln or "NoSuchMethod" in ln or "InvocationTarget" in ln
        or "FATAL" in ln or "Exception" in ln
    ]
    print(f"[ui] --- key log lines ({tag}) ---", flush=True)
    for ln in lines[-80:]:
        print(ln, flush=True)


def check_drawer_has(title):
    open_drawer()
    found = wait_texts(title, 8)
    if found:
        print(f"[ui] drawer contains one of {title}", flush=True)
        adb("shell", "input", "keyevent", "4")
        return True
    print(f"[ui] drawer does NOT contain any of {title}", flush=True)
    adb("shell", "input", "keyevent", "4")
    return False


def main():
    mode, arg1, tag, logdir = sys.argv[1:5]
    if mode == "install":
        open_market()
        install_plugin(arg1, tag, logdir)
    elif mode == "check":
        open_market()
        check_drawer_has(arg1.split(","))
    else:
        raise SystemExit("unknown mode")


if __name__ == "__main__":
    main()
