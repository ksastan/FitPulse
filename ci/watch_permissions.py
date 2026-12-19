"""Disposable API 35 emulator only. Check tabs, history, permissions and real Health Connect IO."""
import re
import tempfile
from pathlib import Path
import subprocess
import time
from xml.etree import ElementTree


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30)


def click_node(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node["bounds"]))
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def visible_nodes():
    dump = adb("shell", "uiautomator", "dump", "/sdcard/fitpulse.xml")
    if "dumped" not in dump:
        time.sleep(1)
        return []
    xml = ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/fitpulse.xml"))
    nodes = [node.attrib for node in xml.iter("node") if node.get("text")]
    # Only the cold emulator launcher can be dismissed. Never hide an app or provider failure.
    if any(node["text"] == "Pixel Launcher isn't responding" for node in nodes):
        print("Waiting for Pixel Launcher on fresh emulator", flush=True)
        click_node(next(node for node in nodes if node["text"] == "Wait"))
        time.sleep(2)
        return []
    return nodes


def tap(package, label, scroll=False):
    for _ in range(12):
        nodes = visible_nodes()
        if not nodes:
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


def wait_for_text(package, label):
    # A click returns before Compose has dismissed its dialog and released Back.
    for _ in range(6):
        nodes = visible_nodes()
        if any(n["package"] == package and n["text"] == label for n in nodes):
            return
        time.sleep(0.5)
    raise AssertionError((label, [n["text"] for n in nodes]))


def check_health_screen(package, go_back=True):
    # PermissionsActivity may redirect to onboarding while mCurrentFocus is still null.
    # Wait for the provider's actual UI. Confirm FitPulse is visible again before the next tap.
    opened = False
    for _ in range(14):
        nodes = visible_nodes()
        packages = {node["package"] for node in nodes}
        if any(name.endswith(".healthconnect.controller") for name in packages):
            print("Health Connect opened:", packages, flush=True)
            if not go_back:
                return
            opened = True
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
        elif opened and package in packages:
            return
        time.sleep(0.5)
    raise AssertionError(f"Health Connect navigation failed: opened={opened}, visible={packages}")


def screenshot(name):
    folder = Path("timer-screenshots")
    folder.mkdir(exist_ok=True)
    time.sleep(1)
    image = subprocess.check_output(["adb", "exec-out", "screencap", "-p"], timeout=30)
    assert image.startswith(b"\x89PNG")
    (folder / f"{name}.png").write_bytes(image)


def check_ui(variant, package):
    print("Checking", package, flush=True)
    adb("install", f"app/build/outputs/apk/{variant}/app-{variant}.apk")
    print(adb("shell", "am", "start", "-W", "-n", package + "/com.fitpulse.app.MainActivity"), flush=True)
    if variant == "debug":
        # Pick Monday, independent of the current date on the runner.
        tap(package, "Пн")
        screenshot("today")
        tap(package, "Есть 25 минут")
        tap(package, "Отмена")
        tap(package, "Перенести")
        tap(package, "Отмена")
    tap(package, "Программа")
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
    tap(package, "Начать подход 1 из 3", scroll=True)
    tap(package, "Время подхода")
    tap(package, "Завершить и записать подход", scroll=True)
    tap(package, "Время отдыха")
    tap(package, "Пропустить")
    tap(package, "Завершить тренировку")
    tap(package, "Завершить")
    tap(package, "План")
    time.sleep(0.5)
    adb("shell", "input", "swipe", "500", "700", "500", "1900", "250")
    tap(package, "Изменить")
    tap(package, "Готово")
    if variant == "debug":
        tap(package, "Сегодня")
        tap(package, "Ориентиры ВОЗ и минуты", scroll=True)
        screenshot("who")
        tap(package, "Уточнить минуты", scroll=True)
        tap(package, "Отмена")
        wait_for_text(package, "Уточнить минуты")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap(package, "Карта мышц", scroll=True)
        screenshot("muscles")
        tap(package, "7 дней")
        tap(package, "По плану")
        screenshot("program-muscles")
        tap(package, "Сегодня")
        tap(package, "Карта мышц", scroll=True)
        tap(package, "← Сегодня")
        wait_for_text(package, "Аэробная активность · ВОЗ")
        tap(package, "Анализ")
        tap(package, "Подключить бесплатно")
        wait_for_text(package, "Открыть Workers AI")
        tap(package, "Отмена")
        tap(package, "365 дн.")
        tap(package, "Подготовить запрос", scroll=True)
        wait_for_text(package, "Посмотреть запрос")
        screenshot("weekly-review")
        tap(package, "Посмотреть запрос")
        wait_for_text(package, "Текст запроса")
        screenshot("review-preview")
        tap(package, "Закрыть")
        wait_for_text(package, "Посмотреть запрос")
    tap(package, "История")
    tap(package, "Изменить")
    tap(package, "Сохранить")
    tap(package, "Удалить")
    tap(package, "Удалить тренировку")
    tap(package, "Прогресс")
    tap(package, "30 дней")
    tap(package, "Показать тренировки")
    tap(package, "Свернуть")
    tap(package, "Аналитика")
    tap(package, "30 дней")
    tap(package, "Указать максимальную ЧСС", scroll=True)
    tap(package, "Отмена")
    tap(package, "Обзор")
    tap(package, "Часы")
    tap(package, "Разрешить доступ")
    check_health_screen(package)
    tap(package, "Разрешить запись", scroll=True)
    check_health_screen(package)
    time.sleep(0.5)
    adb("shell", "input", "swipe", "500", "700", "500", "1900", "250")
    tap(package, "Настройки Health Connect")
    check_health_screen(package, go_back=False)
    adb("shell", "input", "keyevent", "KEYCODE_HOME")

def check_update():
    # A synthetic session remains after check_ui deletes one of two workouts.
    with tempfile.TemporaryDirectory() as folder:
        def snapshot(name):
            dest = Path(folder) / name
            subprocess.run(["python3", "tools/transfer_history.py", "--package", "com.fitpulse.app.preview",
                            "--output", str(dest)], input="yes\n", text=True, timeout=60, check=True)
            return dest.read_bytes()

        before = snapshot("before.json")
        adb("install", "-r", "app/build/outputs/apk/preview/app-preview.apk")
        if before != snapshot("after.json"):
            raise AssertionError("Journal changed on reinstall")
        print("Same-signature reinstall preserved the exported journal", flush=True)


def check_health_provider():
    # Only grant permissions on the temporary CI emulator, after testing the user-facing dialogs.
    for permission in ["READ_EXERCISE", "READ_HEART_RATE", "WRITE_EXERCISE", "WRITE_HEART_RATE"]:
        adb("shell", "pm", "grant", "com.fitpulse.app", "android.permission.health." + permission)
    adb("install", "test-apk/app-debug-androidTest.apk")

    def instrument(*options):
        result = subprocess.check_output([
            "adb", "shell", "am", "instrument", "-w", *options,
            "com.fitpulse.app.test/androidx.test.runner.AndroidJUnitRunner"
        ], text=True, timeout=160)
        print(result, flush=True)
        if "OK (" not in result or "FAILURES!!!" in result:
            raise AssertionError("Android instrumentation failed")
        return result

    # Each UI suite launches MainActivity once in its own instrumentation process.
    # A second launch in the same process can reuse a finishing Android 15 task.
    timer = "com.fitpulse.app.RestTimerTest"
    if "OK (4 tests)" not in instrument("-e", "notClass", timer):
        raise AssertionError("Credentials, Health Connect, journal transfer or program persistence tests did not pass")
    adb("shell", "am", "force-stop", "com.fitpulse.app")
    if not re.search(r"OK \(1 tests?\)", instrument("-e", "class", timer, "-e", "captureTimers", "true")):
        raise AssertionError("Rest timer test did not pass")

    folder = Path("timer-screenshots")
    folder.mkdir(exist_ok=True)
    for phase in ["set", "rest", "ready", "analytics", "zones"]:
        image = subprocess.check_output(["adb", "exec-out", "run-as", "com.fitpulse.app",
                                         "cat", f"files/timer-{phase}.png"], timeout=30)
        if not image.startswith(b"\x89PNG"):
            raise AssertionError(f"Missing screenshot for {phase}")
        (folder / f"{phase}.png").write_bytes(image)


# Give the system launcher time to finish first-boot setup before installing the app.
time.sleep(15)
try:
    check_ui("debug", "com.fitpulse.app")
    check_ui("preview", "com.fitpulse.app.preview")
    check_update()
finally:
    check_health_provider()
