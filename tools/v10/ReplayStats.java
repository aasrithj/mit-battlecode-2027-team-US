import battlecode.common.UnitType;
import battlecode.schema.*;
import battlecode.world.MapSymmetry;
import com.google.flatbuffers.Table;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Read the engine's bytecodesUsed, including the turn on which a rat becomes a king. */
public final class ReplayStats {
    private static final class Usage {
        final int[] counts = new int[65536];
        long total;
        int turns, peak, limitHits;

        void add(int cost, int limit) {
            counts[cost]++;
            total += cost;
            turns++;
            peak = Math.max(peak, cost);
            if (cost >= limit) limitHits++;
        }

        int percentile(int p) {
            long rank = (turns * (long)p + 99) / 100;
            for (int i = 0; i <= peak; i++) if ((rank -= counts[i]) <= 0) return i;
            throw new AssertionError();
        }

        String csv() {
            return String.format(Locale.ROOT, "%d,%d,%.2f,%d,%d,%d,%d", turns, total,
                    (double)total / Math.max(turns, 1), percentile(50), percentile(95), peak, limitHits);
        }
    }

    // Turn.actions accepts a Table, while SpawnAction and DieAction are FlatBuffers structs.
    private static final class ActionRef extends Table {
        // Structs have no vtable. Just capture the raw union position for __assign.
        @Override protected void __reset(int position, ByteBuffer buffer) { bb_pos = position; }
        int offset(Turn turn, int i) {
            turn.actions(this, i);
            return bb_pos;
        }
    }

    private static final Map<String, Usage[]> totals = new TreeMap<>();
    private static Usage[] pair() { return new Usage[]{new Usage(), new Usage()}; }

    private static void read(String file, BufferedWriter rounds) throws IOException {
        GameWrapper game;
        try (var in = new GZIPInputStream(Files.newInputStream(Path.of(file)))) {
            game = GameWrapper.getRootAsGameWrapper(ByteBuffer.wrap(in.readAllBytes()));
        }
        var names = new String[3];
        var actors = new HashMap<Integer, Integer>();
        var stats = new Usage[][]{null, pair(), pair()};
        var turn = new Turn();
        var round = new Round();
        var spawn = new SpawnAction();
        var death = new DieAction();
        var action = new ActionRef();
        GameMap map = null;
        int completed = 0;
        int upgraded = 0;
        for (int i = 0; i < game.eventsLength(); i++) {
            var event = game.events(i);
            switch (event.eType()) {
                case Event.GameHeader -> {
                    var header = (GameHeader)event.e(new GameHeader());
                    for (int j = 0; j < header.teamsLength(); j++) {
                        var t = header.teams(j);
                        names[t.teamId()] = t.packageName();
                        totals.computeIfAbsent(t.packageName(), key -> pair());
                    }
                }
                case Event.MatchHeader -> {
                    if (map != null) throw new IOException("Missing match footer in " + file);
                    actors.clear();
                    upgraded = 0;
                    map = ((MatchHeader)event.e(new MatchHeader())).map();
                    var start = map.initialBodies();
                    for (int j = 0; j < start.spawnActionsLength(); j++) {
                        start.spawnActions(spawn, j);
                        actors.put(spawn.id(), spawn.robotType() == RobotType.CAT ? 0 : -spawn.team());
                    }
                }
                case Event.Round -> {
                    event.e(round);
                    int v = names[1].equals("rcCanWin_v10") ? 1 : 2;
                    int baby = 0, king = 0, units = 0;
                    for (int j = 0; j < round.turnsLength(); j++) {
                        round.turns(turn, j);
                        int actor = actors.get(turn.robotId()); // negative for kings
                        int team = Math.abs(actor), kind = actor < 0 ? 1 : 0;
                        if (actor != 0) {
                            int limit = (kind == 0 ? UnitType.BABY_RAT : UnitType.RAT_KING).bytecodeLimit;
                            if (team == v) {
                                if (kind == 0) baby += turn.bytecodesUsed();
                                else king += turn.bytecodesUsed();
                                units++;
                            }
                            stats[team][kind].add(turn.bytecodesUsed(), limit);
                            totals.get(names[team])[kind].add(turn.bytecodesUsed(), limit);
                        }
                        for (int k = 0; k < turn.actionsTypeLength(); k++) {
                            switch (turn.actionsType(k)) {
                                case Action.SpawnAction -> {
                                    spawn.__assign(action.offset(turn, k), turn.getByteBuffer());
                                    actors.put(spawn.id(), (int)spawn.team());
                                }
                                case Action.UpgradeToRatKing -> {
                                    actors.put(turn.robotId(), -team);
                                    upgraded = round.roundId();
                                }
                                case Action.DieAction -> {
                                    death.__assign(action.offset(turn, k), turn.getByteBuffer());
                                    if (death.dieType() == DieType.EXCEPTION)
                                        throw new IOException("Exception death " + file + " round " + round.roundId());
                                }
                            }
                        }
                    }
                    if (rounds != null) {
                        rounds.write(map.name() + "," + names[3-v] + "," + (v == 1 ? "A" : "B") + ","
                                + round.roundId() + "," + units + "," + baby + "," + king + "," + (baby + king));
                        rounds.newLine();
                    }
                }
                case Event.MatchFooter -> {
                    report(file, map, (MatchFooter)event.e(new MatchFooter()), names, stats, round, upgraded);
                    completed++;
                    map = null;
                    stats = new Usage[][]{null, pair(), pair()};
                }
            }
        }
        if (completed == 0 || map != null) throw new IOException("Incomplete replay " + file);
    }

    private static void report(String file, GameMap map, MatchFooter end, String[] names,
                               Usage[][] stats, Round round, int upgraded) throws IOException {
        if (map == null || end == null || end.winner() < 1 || end.winner() > 2
                || end.totalRounds() != round.roundId()) throw new IOException("Bad replay " + file);
        int v = names[1].equals("rcCanWin_v10") ? 1 : 2, other = 3-v;
        if (!names[v].equals("rcCanWin_v10")) throw new IOException("Missing v10 in " + file);
        int i = round.teamIds(0) == v ? 0 : 1;
        System.out.println(String.join(",", map.name(), names[other], v == 1 ? "A" : "B",
                end.winner() == v ? "W" : "L", "" + end.totalRounds(), WinType.name(end.winType()),
                "" + map.size().x(), "" + map.size().y(), MapSymmetry.values()[map.symmetry()].name(),
                "" + map.randomSeed(), "" + map.cheeseMines().xsLength(), "" + map.catWaypointIdsLength(),
                "" + round.teamCheeseTransferred(i), "" + round.teamCheeseTransferred(1-i),
                "" + round.teamCatDamage(i), "" + round.teamCatDamage(1-i), "" + upgraded,
                stats[v][0].csv(), stats[v][1].csv(), stats[other][0].csv(), stats[other][1].csv(),
                Path.of(file).getFileName().toString()));
    }

    public static void main(String[] args) throws IOException {
        var header = new StringBuilder("map,opponent,v10_side,result,rounds,reason,width,height,symmetry,seed,"
                + "mines,cats,v10_delivered,opponent_delivered,v10_cat_damage,opponent_cat_damage,upgrade_round");
        for (String role : List.of("v10_baby", "v10_king", "opponent_baby", "opponent_king"))
            for (String value : List.of("turns","total","mean","p50","p95","peak","at_limit"))
                header.append(',').append(role).append('_').append(value);
        System.out.println(header + ",replay");
        String path = System.getProperty("v10.rounds");
        try (var rounds = path == null ? null : Files.newBufferedWriter(Path.of(path))) {
            if (rounds != null) {
                rounds.write("map,opponent,v10_side,round,units,baby_bytecodes,king_bytecodes,team_bytecodes");
                rounds.newLine();
            }
            for (String file : args) read(file, rounds);
        }
        totals.forEach((name, uses) -> System.err.println(name + "," + uses[0].csv() + "," + uses[1].csv()));
    }
}
