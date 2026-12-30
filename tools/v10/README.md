# Benchmark mybot_v10

Run from the repository root with Python 3.10+, JDK 21 and the Gradle dependency for the version in `engine_version.txt`. The runner reads the cached Battlecode 2026 engine and compiles the three players in a new output directory. It never changes an existing results directory.

```sh
./gradlew classes test
python3 tools/v10/benchmark.py build/v10-bundled --jobs 4
python3 tools/v10/benchmark.py build/v10-development --random 30 --seed 3000 --jobs 4
python3 tools/v10/benchmark.py build/v10-regression --random 45 --seed 71000 --jobs 4
python3 tools/v10/benchmark.py build/v10-validation --random 30 --seed 81000 --jobs 4
```

If Gradle points at an unavailable JDK on macOS, use `./gradlew "-Dorg.gradle.java.home=$(/usr/libexec/java_home -v 21)" classes test`. For another map set, use `python3 tools/v10/benchmark.py build/v10-custom --map-dir /path/to/maps` with one uniquely named `.map26` file per map. The engine reads the names embedded in the map files. They must match their filenames.

## What is measured

Each map gets four fresh headless games. V10 plays both A and B against each of v8 and v9 with the same map and seed. The runner enables map validation and disables indicators, profiling and automatic side swapping. It checks each log against the replay and rejects incomplete matches, exceptions and missing results. Each result directory includes

- `games.csv` with outcomes, round counts, map metadata, cheese delivered, cat damage, upgrades and bytecode statistics per player.
- `bytecodes.csv` with turn-weighted means, medians, 95th percentiles, peaks and counts at or above the per-unit limit from replay `bytecodesUsed`. The upgrade turn belongs to the baby rat. Subsequent turns belong to the king. Percentiles use the nearest rank across individual turns.
- `replays/` with logs and single-match replays, `maps/` with any generated or imported maps, and `sha256.txt` with fingerprints of inputs and player classes.

Seeds 71000–71044 became regression cases after a blocked approach was found in the first validation run. Seeds 81000–81029 were reserved for the next evaluation. For a new evaluation, choose untouched seeds and keep results separate from maps used for development. When comparing bytecode, report each role separately. Game lengths and the number of units can change with strategy.

## Generated maps

The local generator varies dimensions over the engine's bounds, starting positions, mine pairs, cats and waypoints. It cycles through the three symmetries and five terrain styles. Every 15 consecutive seeds cover the 15 combinations. The styles use light terrain, dense dirt, scattered walls, barriers with openings and short partitions. The generator requires a traversable route between spawns and to every mine after digging, then checks engine validity before and after serialization.

The generator is an independent stress test. Its distribution does not establish how the organizers will sample maps. A sweep measures the listed matchups only. It cannot prove a universal win rate or a global bytecode minimum.
