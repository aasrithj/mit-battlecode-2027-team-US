#!/usr/bin/env python3
"""Run a BC26 A/B matrix and check every server result against its replay."""
import argparse
import csv
import hashlib
import itertools
import os
from pathlib import Path
import re
import shutil
import subprocess
from concurrent.futures import ThreadPoolExecutor
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PLAYER = "rcCanWin_v10"
OPPONENTS = ("rcCanWin_v8", "rcCanWin_v9", "examplefuncsplayer")
OPENS = ("jdk.internal.misc", "jdk.internal.math", "jdk.internal.util", "jdk.internal.access", "sun.security.action")
WIN = re.compile(r"\[server\]\s+(\w+) \(([AB])\) wins \(round (\d+)\)")


def engine():
    version = (ROOT / "engine_version.txt").read_text().strip()
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    folder = cache / "caches/modules-2/files-2.1/org.battlecode/battlecode26-java" / version
    jar = next(folder.glob(f"*/battlecode26-java-{version}.jar"), None)
    if jar is None:
        raise SystemExit("Run ./gradlew classes with JDK 21 first to populate the Gradle cache.")
    return jar


def play(job, out, jar):
    maps, opponent, side = job
    name = maps[0] if len(maps) == 1 else f"{maps[0]}-to-{maps[-1]}"
    a, b = (PLAYER, opponent) if side == "A" else (opponent, PLAYER)
    base = out / "replays" / f"{a}-vs-{b}-on-{name}"
    log, replay = Path(f"{base}.log"), Path(f"{base}.bc26")
    classes = out / "players"
    opts = {
        "server.websocket": "false", "server.wait-for-client": "false", "server.mode": "headless",
        "server.robot-player-to-system-out": "true", "server.debug": "false",
        "engine.debug-methods": "false", "engine.enable-profiler": "false",
        "engine.show-indicators": "false", "server.validate-maps": "true",
        "server.alternate-order": "false", "game.map-path": out / "maps",
        "game.maps": ",".join(maps), "server.save-file": replay,
    }
    for key, team in (("game.team-a", a), ("game.team-b", b)):
        opts.update({key: team, key+".package": team, key+".language": "java", key+".url": classes})
    cmd = ["java", "-Xms48m", "-Xmx512m", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=2",
           "-XX:-StackTraceInThrowable",
           *(f"--add-opens=java.base/{s}=ALL-UNNAMED" for s in OPENS),
           *(f"-Dbc.{key}={v}" for key, v in opts.items()), "-cp", os.pathsep.join(map(str, (classes, jar))),
           "battlecode.server.Main", "-c=-"]
    with log.open("w") as f:
        status = subprocess.run(cmd, cwd=out, stdout=f, stderr=subprocess.STDOUT)
    text = log.read_text()
    wins = WIN.findall(text)
    if (status.returncode or len(wins) != len(maps) or text.count("Match Finished") != len(maps)
            or re.findall(rf"\[server\] {a} vs\. {b} on (.+)", text) != maps or not replay.is_file()
            or re.search(r"Exception|\[error\]|exceeded|disqualified|skipping|invalid bc", text, re.I)):
        raise RuntimeError(f"Incomplete or invalid game. Inspect {log}")
    if any(winner != (a if slot == "A" else b) for winner, slot, _ in wins):
        raise RuntimeError(f"Team mismatch in {log}")
    return [(replay, "W" if slot == side else "L", rounds) for _, slot, rounds in wins]


def summarize(out, jar, records):
    command = ["java", "-Xmx512m", f"-Dv10.rounds={out / 'rounds.csv'}", "-cp",
               os.pathsep.join(map(str, (out / "tools", jar))), "ReplayStats"]
    path = out / "games.csv"
    with path.open("w") as csvfile:
        result = subprocess.run([*command, *dict.fromkeys(r[0] for r in records.values())], stdout=csvfile,
                                stderr=subprocess.PIPE, text=True)
    if result.returncode:
        raise RuntimeError(result.stderr)
    with path.open() as f:
        games = list(csv.DictReader(f))
    pending = records.copy()
    for row in games:
        key = row["map"], row["opponent"], row["v10_side"]
        replay, outcome, rounds = pending.pop(key)
        if (row["replay"], row["result"], row["rounds"]) != (replay.name, outcome, rounds):
            raise RuntimeError(f"Replay differs from server result in {replay}")
    if pending:
        raise RuntimeError(f"Missing games {pending.keys()}")
    fields = ("turns", "total", "mean", "p50", "p95", "peak", "at_limit")
    header = ",".join(["team"] + [role+"_"+f for role in ("baby", "king") for f in fields])
    (out / "bytecodes.csv").write_text(header + "\n" + result.stderr)
    for opponent, side in itertools.product(OPPONENTS, "AB"):
        group = [r for r in games if r["opponent"] == opponent and r["v10_side"] == side]
        losses = [r["map"] for r in group if r["result"] != "W"]
        print(f"v10 {side} vs {opponent} {len(group)-len(losses)}/{len(group)} wins, losses {losses}")
    print(result.stderr, end="")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("output", type=Path, help="New directory for compiled players, logs, maps, replays and CSVs")
    p.add_argument("--jobs", type=int, default=4)
    p.add_argument("--batch-size", type=int, default=1, help="Consecutive maps per engine process")
    p.add_argument("--seed", type=int, default=71000)
    group = p.add_mutually_exclusive_group()
    group.add_argument("--random", type=int, default=0, help="Use this many generated maps instead of the bundled maps")
    group.add_argument("--map-dir", type=Path, help="Benchmark all .map26 files in this directory")
    args = p.parse_args()
    if args.jobs < 1 or args.batch_size < 1 or args.random < 0:
        p.error("Invalid job or map count")
    out, jar = args.output.resolve(), engine()
    out.mkdir(parents=True, exist_ok=False)
    for folder in ("tools", "players", "maps", "replays"):
        (out / folder).mkdir()
    sources = [ROOT / "src" / t / "RobotPlayer.java" for t in (*OPPONENTS, PLAYER)]
    helpers = [HERE / "RandomMaps.java", HERE / "ReplayStats.java"]
    for files, dest in ((sources, "players"), (helpers, "tools")):
        subprocess.run(["javac", "--release", "21", "-cp", jar, "-sourcepath", ROOT / "src", "-d", out / dest, *files], check=True)
    with (out / "sha256.txt").open("w") as f:
        for file in [jar, *sources, *helpers, Path(__file__), *sorted((out / "players").rglob("*.class"))]:
            print(hashlib.sha256(file.read_bytes()).hexdigest(), file, file=f)
    if args.map_dir is not None:
        maps = []
        for path in sorted(args.map_dir.glob("*.map26")):
            if not path.is_file() or "," in path.name or "\n" in path.name:
                p.error(f"Invalid map file {path}")
            shutil.copyfile(path, out / "maps" / path.name)
            maps.append(path.stem)
    elif args.random:
        cmd = ["java", "-cp", os.pathsep.join(map(str, (out / "tools", jar))), "RandomMaps",
               out / "maps", str(args.seed), str(args.random)]
        maps = subprocess.check_output(cmd, text=True).splitlines()
        if maps != [f"Generated_{s}" for s in range(args.seed, args.seed+args.random)]:
            raise RuntimeError("Wrong generated map set")
    else:
        with ZipFile(jar) as z:
            maps = sorted(Path(f).stem for f in z.namelist() if f.endswith(".map26"))
    if not maps or len(maps) != len(set(maps)):
        raise RuntimeError("Empty or duplicate map set")
    with (out / "sha256.txt").open("a") as f:
        for path in sorted((out / "maps").glob("*.map26")):
            print(hashlib.sha256(path.read_bytes()).hexdigest(), path, file=f)
    batches = [maps[i:i+args.batch_size] for i in range(0, len(maps), args.batch_size)]
    jobs = list(itertools.product(batches, OPPONENTS, "AB"))
    records = {}
    with ThreadPoolExecutor(args.jobs) as pool:
        games = pool.map(lambda key: play(key, out, jar), jobs)
        for (batch, opponent, side), results in zip(jobs, games, strict=True):
            for name, result in zip(batch, results, strict=True):
                records[name, opponent, side] = result
                print(len(records), "/", len(maps)*2*len(OPPONENTS), name, opponent, side, *result[1:], flush=True)
    summarize(out, jar, records)


if __name__ == "__main__":
    main()
