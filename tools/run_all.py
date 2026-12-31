#!/usr/bin/env python3
"""Play one bot against another on every map, from both sides.

    python tools/run_all.py rcCanWin_v11 examplefuncsplayer
    python tools/run_all.py rcCanWin_v11 rcCanWin_v10 --maps DefaultSmall,Meow --jobs 2

Needs Python 3.9+, JDK 21 and one earlier run of "gradlew build", which downloads the engine. Replays and
logs go to build/run_all, which git ignores. Keep the computer awake: sleep causes fake timeout losses.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
# 2027: check these against build.gradle and the new engine
ENGINE = "battlecode26-java"
JAVA = 21
MAP_ENDING = ".map26"
REPLAY_ENDING = ".bc26"
OPENS = ["jdk.internal.misc", "jdk.internal.math", "jdk.internal.util", "jdk.internal.access", "sun.security.action"]
NOT_LOADED = re.compile(r'Exception in thread "\w+\.RobotPlayer|known to have errors')
WIN = re.compile(r"\] +(\w+) \(([AB])\) wins \(round (\d+)\)")


def find_engine():
    version = (ROOT / "engine_version.txt").read_text().strip()
    gradle = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    folder = gradle / "caches/modules-2/files-2.1/org.battlecode" / ENGINE / version
    jar = next(folder.glob(f"*/{ENGINE}-{version}.jar"), None)
    if jar is None:
        sys.exit(f"Engine {version} not found. Run gradlew build first.")
    return jar


def find_java(name):
    """JDK 21 from JAVA_HOME or gradle.properties, because the engine cannot load bots built for a newer one."""
    homes = [os.environ.get("JAVA_HOME")]
    for line in (ROOT / "gradle.properties").read_text().splitlines():
        if line.startswith("org.gradle.java.home="):
            homes.append(line.split("=", 1)[1].strip())
    for home in filter(None, homes):
        release = Path(home) / "release"
        found = shutil.which(name, path=str(Path(home) / "bin"))
        if found and release.exists() and f'JAVA_VERSION="{JAVA}' in release.read_text():
            return found
    found = shutil.which(name)
    if found:
        version = subprocess.run([found, "-version"], capture_output=True, text=True)
        if re.search(rf"\b{JAVA}[.\s]", version.stdout + version.stderr):
            return found
    sys.exit(f"No JDK {JAVA} found. Install it and set JAVA_HOME to its folder.")


def play(job, classes, jar, out, map_dir):
    team_a, team_b, game_map = job
    base = out / f"{team_a}-vs-{team_b}-on-{game_map}"
    log = Path(f"{base}.log")
    replay = Path(f"{base}{REPLAY_ENDING}")
    options = {
        "server.mode": "headless", "game.map-path": map_dir, "server.wait-for-client": "false",
        "server.robot-player-to-system-out": "true", "server.debug": "false", "server.validate-maps": "true",
        "server.alternate-order": "false", "server.save-file": replay,
        "engine.debug-methods": "false", "engine.enable-profiler": "false", "engine.show-indicators": "true",
        "game.maps": game_map,
    }
    for side, team in (("a", team_a), ("b", team_b)):
        options.update({f"game.team-{side}": team, f"game.team-{side}.package": team,
                        f"game.team-{side}.language": "java", f"game.team-{side}.url": classes})
    command = [find_java("java"), "-Xmx1g", *(f"--add-opens=java.base/{p}=ALL-UNNAMED" for p in OPENS),
               *(f"-Dbc.{key}={value}" for key, value in options.items()),
               "-cp", str(jar), "battlecode.server.Main", "-c=-"]
    with log.open("w", encoding="utf-8") as f:
        subprocess.run(command, stdout=f, stderr=subprocess.STDOUT, cwd=ROOT)
    text = log.read_text(encoding="utf-8", errors="replace")
    win = WIN.search(text)
    notes = []
    if NOT_LOADED.search(text):
        return None, ["A BOT DID NOT LOAD, see the log"], text
    if "timed out" in text:
        notes.append("TIMED OUT, run it again")
    if "coin flip" in text:
        notes.append("tie, the engine picked at random")
    return win, notes, text


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("bot")
    parser.add_argument("opponent")
    parser.add_argument("--maps", help="only these maps, with commas in between")
    parser.add_argument("--map-dir", type=Path, default=ROOT / "maps", help="play the maps in this folder instead")
    parser.add_argument("--jobs", type=int, default=4, help="games at the same time (default 4)")
    args = parser.parse_args()
    if args.bot == args.opponent:
        parser.error("pick two different bots")

    jar = find_engine()
    out = ROOT / "build" / "run_all" / f"{args.bot}-vs-{args.opponent}"
    classes = out / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    sources = []
    for bot in (args.bot, args.opponent):
        found = sorted(str(p) for p in (ROOT / "src" / bot).rglob("*.java"))
        if not found:
            sys.exit(f"No bot in src/{bot}")
        sources += found
    subprocess.run([find_java("javac"), "-nowarn", "-cp", str(jar), "-sourcepath", str(ROOT / "src"),
                    "-d", str(classes), *sources], check=True)

    if args.maps:
        maps = args.maps.split(",")
    elif args.map_dir != ROOT / "maps":
        args.map_dir = args.map_dir.resolve()
        maps = sorted(p.stem for p in args.map_dir.glob(f"*{MAP_ENDING}"))
    else:
        with ZipFile(jar) as z:
            maps = sorted(Path(n).stem for n in z.namelist() if n.endswith(MAP_ENDING))

    jobs = [(a, b, m) for m in maps for a, b in ((args.bot, args.opponent), (args.opponent, args.bot))]
    wins = {"A": 0, "B": 0}
    lost, problems, exceptions = [], [], 0
    with ThreadPoolExecutor(args.jobs) as pool:
        for job, (win, notes, text) in zip(jobs, pool.map(lambda j: play(j, classes, jar, out, args.map_dir), jobs)):
            side = "A" if job[0] == args.bot else "B"
            result = "no result, see the log" if win is None else "WIN" if win[1] == args.bot else "LOSS"
            thrown = len(re.findall(rf"at (?:{re.escape(args.bot)}|skeleton)\.", text))
            exceptions += thrown
            if thrown:
                notes.append("exception in our bot or a skeleton, see the log")
            if result == "WIN":
                wins[side] += 1
            else:
                lost.append(f"{job[2]} {side}")
            if notes or win is None:
                problems.append(f"{job[2]} {side}: {', '.join(notes) or result}")
            print(f"{job[2]:<28}{side}  {result:<6}{'round ' + win[3] if win else ''}  {', '.join(notes)}", flush=True)

    print(f"\n{args.bot} vs {args.opponent}: {wins['A'] + wins['B']}/{len(jobs)} wins"
          f" ({wins['A']}/{len(maps)} as A, {wins['B']}/{len(maps)} as B)")
    print("Not won: " + (", ".join(lost) or "none"))
    print("Check these: " + ("; ".join(problems) or "nothing"))
    print(f"Replays and logs: {out}")


if __name__ == "__main__":
    main()
