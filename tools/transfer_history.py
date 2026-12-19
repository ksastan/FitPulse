"""One-time LOCAL extraction from a debuggable FitPulse phone install with adb."""
import argparse
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import tempfile

PACKAGES = ["com.fitpulse.app", "com.fitpulse.app.preview"]
MAX = 16 * 1024 * 1024


def journal(database):
    db = sqlite3.connect(database)
    try:
        db.row_factory = sqlite3.Row
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise ValueError("Повреждённая копия базы")
        if db.execute("SELECT COUNT(*) FROM workout_sessions WHERE finishedAt IS NULL").fetchone()[0]:
            raise ValueError("Откройте старое приложение и завершите тренировку перед переносом.")
        result = {"format": "fitpulse-history-1"}
        for name, table in [("sessions", "workout_sessions"), ("logs", "set_logs"), ("weights", "body_weight")]:
            result[name] = [dict(row) for row in db.execute(f"SELECT * FROM {table} ORDER BY id")]
        for row in result["logs"]:
            if "warmup" in row:
                row["warmup"] = bool(row["warmup"])
        ids = {s["id"] for s in result["sessions"]}
        if not ids and not result["weights"]:
            raise ValueError("Пустой журнал. Проверьте выбранное приложение.")
        if any(row["sessionId"] not in ids for row in result["logs"]):
            raise ValueError("Подход без тренировки")
        return result
    finally:
        db.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--package", choices=PACKAGES, required=True)
    parser.add_argument("--serial", help="adb device serial")
    parser.add_argument("--output", type=Path, default=Path("fitpulse-history.json"))
    args = parser.parse_args()
    adb = ["adb"] + (["-s", args.serial] if args.serial else [])
    read = adb + ["exec-out", "run-as", args.package]
    if args.output.exists():
        raise SystemExit("Файл уже существует. Выберите другое имя через --output.")
    if input("Завершите тренировку. Закрыть старый FitPulse и скопировать личный журнал? [yes] ") != "yes":
        return
    os.umask(0o077)
    subprocess.run(adb + ["shell", "am", "force-stop", args.package], check=True)
    names = subprocess.check_output(read + ["ls", "-1", "databases"]).splitlines()
    if b"fitpulse.db" not in names:
        raise SystemExit("База недоступна. Проверьте пакет, доступ ADB и поддержку run-as. Не удаляйте приложение.")
    with tempfile.TemporaryDirectory() as folder:
        for suffix in ("", "-wal", "-journal"):
            name = "fitpulse.db" + suffix
            if name.encode() in names:
                with (Path(folder) / name).open("xb") as out:
                    subprocess.run(read + ["cat", "databases/" + name], stdout=out, check=True)
        data = journal(Path(folder) / "fitpulse.db")
    raw = json.dumps(data, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode()
    if len(raw) > MAX:
        raise SystemExit("Журнал больше 16 МиБ. Не удаляйте приложение.")
    with args.output.open("xb") as out:
        out.write(raw)
    print("Тренировки, подходы, вес:", *(len(data[k]) for k in ("sessions", "logs", "weights")))
    print("Личный файл без шифрования:", args.output, "Не публикуйте его.")


if __name__ == "__main__":
    main()
