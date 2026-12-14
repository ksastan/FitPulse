"""Disposable API 35 emulator only. Check tabs, history, permissions and real Health Connect IO."""
import re
import subprocess
import time
from xml.etree import ElementTree


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30)


def click_node(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node["bounds"]))
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def tap(package, label, scroll=False):
    nodes = []
    for _ in range(8):
        dump = adb("shell", "uiautomator", "dump", "/sdcard/fitpulse.xml")
        if "dumped" not in dump:
            time.sleep(1)
            continue
        xml = ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/fitpulse.xml"))
        nodes = [node.attrib for node in xml.iter("node") if node.get("text")]
        # A cold API 35 image can put a system launcher ANR above the already running activity.
        # Never dismiss an error dialog for FitPulse or Health Connect.
        if any(node["text"] == "Pixel Launcher isn't responding" for node in nodes):
            print("Waiting for Pixel Launcher on fresh emulator", flush=True)
            click_node(next(node for node in nodes if node["text"] == "Wait"))
            time.sleep(2)
            continue
        for node in nodes:
            if node["package"] == package and node["text"] == label and node["enabled"] == "true":
                click_node(node)
                print("Tapped", label, flush=True)
                return
        if scroll:
            adb("shell", "input", "swipe", "500", "1650", "500", "900", "250")
        time.sleep(1)
    raise AssertionError((label, [node["text"] for node in nodes]))


def expect_health_screen():
    for _ in range(25):
        focus = [line for line in adb("shell", "dumpsys", "window").splitlines()
                 if "mCurrentFocus" in line or "mFocusedApp" in line]
        if any("healthconnect" in line.lower() for line in focus):
            print("Health Connect opened:", focus, flush=True)
            return
        time.sleep(0.5)
    raise AssertionError(f"Health Connect did not open: {focus}")


def check_ui(variant, package):
    print("Checking", package, flush=True)
    adb("install", f"app/build/outputs/apk/{variant}/app-{variant}.apk")
    print(adb("shell", "am", "start", "-W", "-n", package + "/com.fitpulse.app.MainActivity"), flush=True)
    # Exercise all wizard steps, including starting over and returning to the existing plan.
    tap(package, "Мастер программы")
    tap(package, "С чистого листа")
    tap(package, "Текущий план")
    tap(package, "К занятиям")
    tap(package, "Проверить план")
    tap(package, "Сохранить программу")
    # Reopen the original tab after leaving the transient watch screen via another tab.
    tap(package, "Тренировка")
    tap(package, "Часы")
    tap(package, "План")
    tap(package, "Тренировка")
    tap(package, "Начать кардио", scroll=True)
    tap(package, "Сквош")
    tap(package, "Завершить тренировку")
    tap(package, "7")
    tap(package, "Завершить")
    tap(package, "План")
    # Start directly from Plan, finish, then verify the actual Plan controls return.
    tap(package, "Начать тренировку", scroll=True)
    tap(package, "Завершить тренировку")
    tap(package, "Завершить")
    tap(package, "План")
    time.sleep(0.5)
    adb("shell", "input", "swipe", "500", "700", "500", "1900", "250")
    tap(package, "Изменить")
    tap(package, "Готово")
    tap(package, "История")
    tap(package, "Изменить")
    tap(package, "Сохранить")
    tap(package, "Удалить")
    tap(package, "Удалить тренировку")
    tap(package, "Прогресс")
    tap(package, "30 дней")
    tap(package, "Показать тренировки")
    tap(package, "Свернуть")
    tap(package, "Часы")
    tap(package, "Разрешить доступ")
    expect_health_screen()
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(package, "Разрешить запись", scroll=True)
    expect_health_screen()
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(0.5)
    adb("shell", "input", "swipe", "500", "700", "500", "1900", "250")
    tap(package, "Настройки Health Connect")
    expect_health_screen()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")

def check_health_provider():
    # Only grant permissions on the temporary CI emulator, after testing the user-facing dialogs.
    for permission in ["READ_EXERCISE", "READ_HEART_RATE", "WRITE_EXERCISE", "WRITE_HEART_RATE"]:
        adb("shell", "pm", "grant", "com.fitpulse.app", "android.permission.health." + permission)
    adb("install", "test-apk/app-debug-androidTest.apk")
    result = subprocess.check_output([
        "adb", "shell", "am", "instrument", "-w",
        "com.fitpulse.app.test/androidx.test.runner.AndroidJUnitRunner"
    ], text=True, timeout=120)
    print(result, flush=True)
    if "OK (2 tests)" not in result:
        raise AssertionError("Health Connect or program persistence tests did not pass")


# Give the system launcher time to finish first-boot setup before installing the app.
time.sleep(15)
try:
    check_ui("debug", "com.fitpulse.app")
    check_ui("preview", "com.fitpulse.app.preview")
finally:
    check_health_provider()
