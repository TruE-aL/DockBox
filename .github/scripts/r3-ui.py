#!/usr/bin/env python3
"""Temporary R3 repro UI driver: market-install comic/novel on emulator via uiautomator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def adb(*args, check=False):
    r = subprocess.run(["adb", *args], capture_output=True, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {r.stderr}")
    return r.stdout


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


def wait_text(text, timeout=90):
    return wait_for(lambda n: n["text"] == text or n["desc"] == text, repr(text), timeout)


def tap(node):
    adb("shell", "input", "tap", str(node["x"]), str(node["y"]))
    time.sleep(1.2)


def swipe_up():
    adb("shell", "input", "swipe", "540", "1600", "540", "900", "400")
    time.sleep(1.2)


def open_market():
    node = wait_for(lambda n: "侧边栏" in (n["desc"] + n["text"]), "drawer button", 60)
    if node is None:
        tap({"x": 60, "y": 130})
    else:
        tap(node)
    market = wait_text("市场", 30)
    if market is None:
        raise RuntimeError("drawer has no 市场")
    tap(market)
    if wait_text("插件市场", 30) is None:
        raise RuntimeError("market panel did not open")


def find_install_for(title):
    """Scroll until title is visible and an 安装 button below it exists."""
    for _ in range(8):
        nodes = dump_nodes()
        title_node = next((n for n in nodes if n["text"] == title), None)
        if title_node:
            buttons = [
                n for n in nodes
                if n["text"] == "安装" and n["y1"] >= title_node["y1"] - 20
            ]
            if buttons:
                buttons.sort(key=lambda n: n["y1"])
                return buttons[0]
        swipe_up()
    return None


def install_plugin(title, tag, logdir):
    print(f"[ui] === installing {title} ===", flush=True)
    node = find_install_for(title)
    if node is None:
        dump_nodes()
        raise RuntimeError(f"no 安装 button for {title}")
    tap(node)
    confirm = wait_text("同意并安装", 180)
    if confirm is None:
        raise RuntimeError(f"no confirm dialog for {title}")
    time.sleep(0.5)
    tap(confirm)
    print(f"[ui] confirmed install for {title}, waiting for outcome", flush=True)
    time.sleep(12)
    log = adb("logcat", "-d", "-v", "threadtime", check=False)
    with open(f"{logdir}/{tag}-logcat.txt", "w", encoding="utf-8") as f:
        f.write(log)
    with open(f"{logdir}/{tag}-ui.xml", "w", encoding="utf-8") as f:
        adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
        f.write(adb("exec-out", "cat", "/sdcard/window.xml"))
    shot = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True)
    with open(f"{logdir}/{tag}-screen.png", "wb") as f:
        f.write(shot.stdout)
    lines = [ln for ln in log.splitlines() if "DockBox/" in ln or "NoSuchMethod" in ln or "InvocationTarget" in ln or "FATAL" in ln]
    print(f"[ui] --- key log lines ({tag}) ---", flush=True)
    for ln in lines[-80:]:
        print(ln, flush=True)


def check_drawer_has(title):
    node = wait_for(lambda n: "侧边栏" in (n["desc"] + n["text"]), "drawer button", 30)
    if node is None:
        tap({"x": 60, "y": 130})
    else:
        tap(node)
    found = wait_text(title, 8)
    if found:
        print(f"[ui] drawer contains {title}", flush=True)
        adb("shell", "input", "keyevent", "4")
        return True
    print(f"[ui] drawer does NOT contain {title}", flush=True)
    adb("shell", "input", "keyevent", "4")
    return False


def main():
    mode, title, tag, logdir = sys.argv[1:5]
    if mode == "install":
        open_market()
        install_plugin(title, tag, logdir)
    elif mode == "check":
        open_market()
        check_drawer_has(title)
    else:
        raise SystemExit("unknown mode")


if __name__ == "__main__":
    main()
