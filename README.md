# rcCanWin

Our bots, tools and notes for [MIT Battlecode](https://battlecode.org). The code runs on the 2026 engine until the 2027 game is released at kickoff on Monday, January 4.

## For the 2027 bot

1. **The base should know which paths are dead ends before it runs.** Our king ran up a corridor, the cat closed it behind him, and he died there. `MapMemory.isDeadEnd` in the skeleton checks for this.
2. **Our own robots should stay out of its way.** Our rats boxed the king in while a cat attacked him. The `MAKE_WAY` state in the skeleton is for this.

Also learned in 2026:

- A robot that follows a wall needs a move limit and must try both ways, or it circles a block forever.
- Bringing resources home safely mattered more than collecting more of them. Loaded robots should go around enemies.
- If no resources come in, stop spending. An early v10 kept buying rats and traps after its attack got stuck, and its king starved.
- Small changes in win counts are mostly noise. One distance setting won 53-33 and the next one 42-44. Look for the cause in a replay instead of tuning numbers.

## Where things are

| Folder | What it is |
| --- | --- |
| `src/rcCanWin` | The bot we submit. It plays our best version, so only the version number in it changes |
| `src/rcCanWin_v1` to `src/rcCanWin_v12` | Every version we saved, one file each. Do not change how they play, or old results no longer compare |
| `src/skeleton` | The code that our bots share |
| `src/examplefuncsplayer` | The example bot from the organizers |
| `test` | Unit tests |
| `tools` | Scripts to run many games and read replays |

## Skeletons

A bot is one file, `RobotPlayer.java`. Everything it shares with other bots is in a skeleton.

| Skeleton | What it is |
| --- | --- |
| `skeleton_01` | A simple start for the 2027 bot |
| `skeleton_02` | The parts of v10. v10 and v11 both use it |
| `skeleton_03` | The parts of v12. It adds path planning, which we can reuse in 2027 |

Each part is its own file, so we can work on different parts at the same time.

| File | What it does | What changes for 2027 |
| --- | --- | --- |
| `Robot` | What every robot has: map, navigation, combat, messages | Little |
| `MapMemory` | Remembers tiles. In `skeleton_01` it also finds dead ends, and in `skeleton_03` it rules out map symmetries | Little |
| `PathFinder` | Only in `skeleton_03`: plans the shortest way around every wall we have seen | The bytecode budget |
| `Navigation` | Walks to a target, follows walls, goes around dangers | Turning and digging |
| `Combat` | Finds enemies, attacks, remembers dangers | Enemy types and distances |
| `Comms` | The only place that knows which shared array slot means what | The limits and who may write |
| `King`, `Rat` | What each robot decides. `Rat` is a state machine | Nearly everything |
| `Scout`, `Supply` | Not in `skeleton_01`: attacks the enemy king, and tracks how much cheese comes in | Nearly everything |

Search `skeleton_01` for `2027:` to find the places that depend on the game.

To make a new version:

1. Copy the folder of the last version and change the `package` line to the new name.
2. In that one file, extend the class you want to change and override only the methods that differ. `rcCanWin_v11` shows how: it changes when the king builds and how hard we bite.
3. If the skeleton has no method for your change, move that part of the skeleton into its own `protected` method first, without changing what it does.
4. For bigger changes, copy the skeleton to `skeleton_04`. Changing how a skeleton plays also changes every old version that uses it.

## Results

All 43 maps from both sides, played with `tools/run_all.py` on December 31, 2026 (v10 and v11) and January 1, 2027 (v12).

| Bot | Opponent | Wins as A | Wins as B | Total | Known losses |
| --- | --- | --- | --- | --- | --- |
| `rcCanWin_v12` | `examplefuncsplayer` | 43 | 43 | 86 of 86 | None |
| `rcCanWin_v12` | `rcCanWin_v11` | 30 | 31 | 61 of 86 | 25 games |
| `rcCanWin_v12` | `rcCanWin_v10` | 37 | 35 | 72 of 86 | 14 games |
| `rcCanWin_v12` | `rcCanWin_v9` | 41 | 42 | 83 of 86 | averystrangespace as A, whatsthecatdoin as A and B |
| `rcCanWin_v11` | `examplefuncsplayer` | 43 | 43 | 86 of 86 | None |
| `rcCanWin_v11` | `rcCanWin_v10` | 30 | 33 | 63 of 86 | 23 games |
| `rcCanWin_v11` | `rcCanWin_v9` | 41 | 43 | 84 of 86 | cheesebottles as A, wallsofparadis as A |
| `rcCanWin_v11` | `rcCanWin_v8` | 43 | 42 | 85 of 86 | cheesebottles as B |
| `rcCanWin_v10` | `examplefuncsplayer` | 43 | 43 | 86 of 86 | None |
| `rcCanWin_v10` | `rcCanWin_v9` | 43 | 43 | 86 of 86 | None |

v12 is the bot we work with and submit. v10 stays as it is, to compare new versions against. v10 wins the three games that v11 loses to v9 and v8.

On 45 random maps that we did not use while making v11 or v12, v11 won 74 of 90 games against v10. On the same maps v12 won 65 of 90 against v11. All three won all 90 against the example bot. To play your own maps, add `--map-dir` with their folder.

The most bytecode a v12 rat used in one turn is 8,018. The 2026 limit is 17,500 per turn for a rat and 20,000 for a king. When a plan does not fit in one turn, the rat goes on with it next turn. Until it is done, the rat follows its last plan, or walks straight and follows walls if it has none. With a planning budget of 0, v12 still won all 12 test games against the example bot on 6 maps.

v1 to v9 were called `mybot_old` and `mybot_v2` to `mybot_v9` before.

## Commands

On Windows use `.\gradlew.bat`, on Mac and Linux `./gradlew`.

```
./gradlew build            compile everything and run the tests
./gradlew run              play one game with the settings in gradle.properties
./gradlew update           get the newest engine version
./gradlew zipForSubmit     make the file to submit
```

One game with other settings:

```
./gradlew run -PteamA=rcCanWin_v12 -PteamB=rcCanWin_v11 -Pmaps=DefaultSmall
```

Every map from both sides, and a summary of one replay (Python 3.9 or newer, after one `build`):

```
python tools/run_all.py rcCanWin_v12 examplefuncsplayer
python tools/replay_report.py matches/some-replay.bc26 A
```

Keep the computer awake while games run. Sleep causes fake timeout losses.

If Gradle cannot find Java, change `org.gradle.java.home` in `gradle.properties` to your own JDK 21, but do not commit that change. If it says "Unable to delete directory", delete the `build` folder and try again.

## How we work

- Work on your own branch and open a pull request.
- One change at a time, with the reason written down before the code.
- A new version is saved only if it wins every game against the example bot and is not worse than the last version over all maps and both sides.
- Do not commit replays or result files. They are large, and anyone can make them again. Put the wins in the table above.
