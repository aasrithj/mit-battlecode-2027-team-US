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
| `src/skeleton` | Start the 2027 bot from a copy of this |
| `src/rcCanWin_v10` | Our best 2026 bot |
| `src/rcCanWin` | The working copy, the same as v10 for now |
| `src/mybot_old`, `src/mybot_v2` to `src/mybot_v9` | Older versions to test against. Do not change them, or old results no longer compare |
| `src/examplefuncsplayer` | The example bot from the organizers |
| `test` | Unit tests |
| `tools` | Scripts to run many games and read replays |

## The skeleton

Each part is its own file, so we can work on different parts at the same time.

| File | What it does | What changes for 2027 |
| --- | --- | --- |
| `RobotPlayer` | Starts the right class for each robot and survives exceptions | The robot types |
| `Robot` | What every robot has: map, navigation, combat, messages | Little |
| `MapMemory` | Remembers tiles, finds dead ends | Little |
| `Navigation` | Walks to a target, follows walls, goes around dangers | Turning and digging |
| `Combat` | Finds enemies, attacks, remembers dangers | Enemy types and distances |
| `Comms` | The only place that knows which shared array slot means what | The limits and who may write |
| `King`, `Rat` | What each robot decides. `Rat` is a state machine | Nearly everything |

`rcCanWin_v10` uses the same files and is a full example of how to fill them in. It also has `Scout` (looks for the enemy king and attacks him) and `Supply` (how much cheese comes in and what to do about it).

Search for `2027:` to find the places that depend on the game.

To start a bot, copy `src/skeleton` to `src/<bot name>` and change the `package` line at the top of every file to the new name.

## Results of v10

All 43 maps from both sides, played with `tools/run_all.py` on December 30, 2026.

| Opponent | Wins as A | Wins as B |
| --- | --- | --- |
| `examplefuncsplayer` | 43 of 43 | 43 of 43 |
| `mybot_v9` | 43 of 43 | 43 of 43 |
| `mybot_v8` | 43 of 43 | 43 of 43 |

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
./gradlew run -PteamA=rcCanWin_v10 -PteamB=mybot_v9 -Pmaps=DefaultSmall
```

Every map from both sides, and a summary of one replay (Python 3.9 or newer, after one `build`):

```
python tools/run_all.py rcCanWin_v10 examplefuncsplayer
python tools/replay_report.py matches/some-replay.bc26 A
```

Keep the computer awake while games run. Sleep causes fake timeout losses.

If Gradle cannot find Java, change `org.gradle.java.home` in `gradle.properties` to your own JDK 21, but do not commit that change. If it says "Unable to delete directory", delete the `build` folder and try again.

## How we work

- Work on your own branch and open a pull request.
- One change at a time, with the reason written down before the code.
- A new version is saved only if it wins every game against the example bot and is not worse than the last version over all maps and both sides.
- Do not commit replays or result files. They are large, and anyone can make them again. Put the wins in the table above.
