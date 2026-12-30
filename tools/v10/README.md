# Benchmark rcCanWin_v10

Run from the repository root with Python 3.10+, JDK 21 and the Gradle dependency for the version in `engine_version.txt`. The runner reads the cached Battlecode 2026 engine and compiles all four players in a new output directory. It never changes an existing results directory.

```sh
./gradlew classes test
python3 tools/v10/benchmark.py build/v10-bundled --batch-size 43 --jobs 4
python3 tools/v10/benchmark.py build/v10-tunnels --random 30 --seed 126000 --batch-size 15 --jobs 3
python3 tools/v10/benchmark.py build/v10-check --random 15 --seed 6280633 --batch-size 15 --jobs 2
python3 tools/v10/benchmark.py build/v10-unseen --random 15 --seed 58690430 --batch-size 15 --jobs 3
python3 tools/v10/benchmark.py build/v10-crossings --random 15 --seed 81814689 --batch-size 15 --jobs 3
python3 tools/v10/benchmark.py build/v10-independent --random 15 --seed 98439811 --batch-size 15 --jobs 4
python3 tools/v10/benchmark.py build/v10-isolated --random 1 --seed 81814698 --jobs 2
python3 tools/v10/benchmark.py build/v10-development --random 30 --seed 3000 --jobs 4
python3 tools/v10/benchmark.py build/v10-regression --random 45 --seed 71000 --jobs 4
python3 tools/v10/benchmark.py build/v10-validation --random 30 --seed 81000 --jobs 4
```

If Gradle points at an unavailable JDK on macOS, use `./gradlew "-Dorg.gradle.java.home=$(/usr/libexec/java_home -v 21)" classes test`. For another map set, use `python3 tools/v10/benchmark.py build/v10-custom --map-dir /path/to/maps` with one uniquely named `.map26` file per map. The engine reads the names embedded in the map files. They must match their filenames.

## What is measured

Each map gets six headless games. V10 plays both A and B against examplefuncsplayer, v8 and v9 with the same map and seed. The default batch size of 1 starts a fresh JVM for each game. A larger batch size runs consecutive maps in the same engine process for each pairing and side. Use 43 to match the full bundled run. Keep the order and batch size fixed when comparing outcomes because running a map alone can change the result. Bundled maps and imported filenames are sorted, and generated maps run in seed order. The runner enables map validation and disables indicators, profiling and automatic side swapping. It checks each log against the replay and rejects incomplete matches, exceptions and missing results. Each result directory includes

- `games.csv` with outcomes, round counts, map metadata, cheese delivered, cat damage, upgrades and bytecode statistics per player.
- `rounds.csv` with V10 unit counts and the sum of actual baby and king bytecodes on each team round. Divide the sum of `team_bytecodes` by the number of rows to get the mean per round.
- `bytecodes.csv` with turn-weighted means, medians, 95th percentiles, peaks and counts at or above the per-unit limit from replay `bytecodesUsed`. The upgrade turn belongs to the baby rat. Subsequent turns belong to the king. Percentiles use the nearest rank across individual turns.
- `replays/` with logs and one replay per batch, `maps/` with any generated or imported maps, and `sha256.txt` with fingerprints of inputs and player classes.

A replay can appear in several CSV rows. Use the map name to select the match. When combining replay statistics, pass each replay path to `ReplayStats` once. The sum of `v10_baby_total` and `v10_king_total` divided by the sum of `rounds` gives mean team bytecodes per round. Each individual unit has its own limit.

Seeds 126000–126029 cover regression cases for blocked escapes, food shortages and long approaches. Seeds 6280633–6280647 were used to refine the opening. Seeds 58690430–58690444 were held out for the first evaluation and then reused to check recovery from food shortages during combat. Seeds 81814689–81814703 are now regression cases for long crossings. The first four sets total 75 generated maps. Seeds 98439811–98439825 were selected after freezing the updated player. Keep the isolated rerun of 81814698 separate from the 15-map batch to avoid counting the map twice. Seeds 71000–71044 became regression cases after a blocked approach was found in the first validation run. Seeds 81000–81029 were reserved for the next evaluation. For a new evaluation, choose untouched seeds and keep results separate from maps used for development. When comparing bytecode, report each role separately. Game lengths and the number of units can change with strategy.

## Generated maps

The local generator varies dimensions over the engine's bounds, starting positions, mine pairs, cats and waypoints. It cycles through the three symmetries and five terrain styles. Every 15 consecutive seeds cover the 15 combinations. The styles use light terrain, dense dirt, scattered walls, barriers with openings and short partitions. The generator requires a traversable route between spawns and to every mine after digging, then checks engine validity before and after serialization.

The generator is an independent stress test. Its distribution does not establish how the organizers will sample maps. A sweep measures the listed matchups only. It cannot prove a universal win rate or a global bytecode minimum.
