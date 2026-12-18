"""Run the v1 to v8 SQL against SQLite and compare with Room's generated schema."""
from pathlib import Path
import re
import sqlite3

src = Path("app/src/main/java/com/fitpulse/app/data/Database.kt").read_text()
schema = Path("app/build/generated/ksp/debug/kotlin/com/fitpulse/app/data/FitPulseDatabase_Impl.kt").read_text()
db = sqlite3.connect(":memory:")
ref = sqlite3.connect(":memory:")

for sql in re.findall(r'execSQL\("(CREATE TABLE IF NOT EXISTS `.*)"', schema):
    ref.execute(sql)

# Tables touched by the upgrade. A completed session must retain its original date and day.
db.executescript("""
CREATE TABLE plan_days (id INTEGER NOT NULL PRIMARY KEY, type TEXT NOT NULL,
    name TEXT NOT NULL, durationMin INTEGER NOT NULL);
CREATE TABLE exercises (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, dayId INTEGER NOT NULL,
    name TEXT NOT NULL, muscleGroup TEXT NOT NULL, equipment TEXT NOT NULL, setsTarget INTEGER NOT NULL,
    repsMin INTEGER NOT NULL, repsMax INTEGER NOT NULL, progressionStepKg REAL NOT NULL,
    orderIndex INTEGER NOT NULL, notes TEXT NOT NULL);
CREATE TABLE workout_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, dayId INTEGER NOT NULL,
    date TEXT NOT NULL, startedAt INTEGER NOT NULL, finishedAt INTEGER, durationMin INTEGER NOT NULL,
    minHr INTEGER, avgHr INTEGER, maxHr INTEGER);
CREATE TABLE set_logs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL,
    exerciseName TEXT NOT NULL, setIndex INTEGER NOT NULL, reps INTEGER NOT NULL,
    weightKg REAL NOT NULL, timestamp INTEGER NOT NULL);
INSERT INTO plan_days VALUES (4,'GYM','B',40),(5,'REST','Rest',0);
INSERT INTO exercises VALUES (7,4,'Press','Chest','BARBELL',3,6,8,2.5,0,'');
INSERT INTO workout_sessions VALUES (1,4,'2026-01-01',10,500,0,null,null,null),
    (2,4,'2026-02-01',20,null,0,null,null,null);
INSERT INTO set_logs VALUES (1,1,'Press',1,8,45,300);
""")
for sql in re.findall(r'db.execSQL\("(.+)"', src):
    if '$column' in sql:
        columns = re.search(r'for \(column in listOf\((.+)\)\)', src).group(1)
        for column in re.findall(r'"(\w+)"', columns):
            db.execute(sql.replace('$column', column))
    else:
        db.execute(sql)

for table in ['plan_days', 'exercises', 'workout_sessions', 'set_logs', 'previous_plan', 'live_hr']:
    query = f'PRAGMA table_info({table})'
    expected = ref.execute(query).fetchall()
    assert expected and db.execute(query).fetchall() == expected, table
assert db.execute('SELECT dayId, date FROM workout_sessions ORDER BY id').fetchall() == [
    (4, '2026-01-01'), (5, '2026-02-01')]
assert db.execute('SELECT type FROM plan_days ORDER BY id').fetchall() == [('REST',), ('GYM',)]
assert db.execute('SELECT dayId FROM exercises').fetchone() == (5,)
assert db.execute('SELECT weightKg, avgHr FROM set_logs').fetchone() == (45, None)
assert db.execute("SELECT sport, planName FROM workout_sessions ORDER BY id").fetchall() == [("GYM", "Силовая · Б"), ("GYM", "B")]
assert db.execute("SELECT effort, gameNote FROM workout_sessions").fetchall() == [(None, None)] * 2
assert db.execute("SELECT pulseSummary FROM workout_sessions").fetchall() == [(None,)] * 2
assert db.execute('SELECT muscleGroup, warmup FROM set_logs').fetchall() == [(None, 0)]
assert db.execute('SELECT shortMinutes FROM workout_sessions').fetchall() == [(None,), (None,)]
print('SQLite migration matches Room v8. History preserved and active day moved.')

# Exercise the exact local extraction routine on a copy, including the WAL.
import runpy
import tempfile
journal = runpy.run_path("tools/transfer_history.py")["journal"]
with tempfile.TemporaryDirectory() as folder:
    file = Path(folder) / "fitpulse.db"
    copy = sqlite3.connect(file)
    db.commit()
    db.backup(copy)
    copy.execute("PRAGMA journal_mode=WAL")
    copy.executescript("CREATE TABLE body_weight(id INTEGER, date TEXT, weightKg REAL);"
                       "INSERT INTO body_weight VALUES (1,'2026-01-01',72.5);")
    try:
        journal(file)
        raise AssertionError("Export accepted an active workout")
    except ValueError as exc:
        assert "завершите" in str(exc)
    copy.execute("UPDATE workout_sessions SET finishedAt=100 WHERE id=2")
    copy.commit()
    result = journal(file)
    assert set(result) == {"format", "sessions", "logs", "weights"}
    assert len(result["sessions"]) == 2 and result["logs"][0]["weightKg"] == 45
    assert result["weights"][0]["weightKg"] == 72.5
    copy.close()
print("One-time journal extraction passed.")
