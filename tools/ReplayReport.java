import battlecode.schema.*;
import com.google.flatbuffers.Table;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Prints what happened in a replay: both teams every 100 rounds, and how our rats died. Easiest to run with
 * python tools/replay_report.py replay-file A
 *
 * 2027: this reads the replay format of the 2026 game, so the robot types and actions will change.
 */
public class ReplayReport {
    static final int RAT = 1;
    static final int KING = 2;
    static final int CAT = 3;

    /** Finds where an action is stored, because the replay library does not say. */
    static class Place extends Table {
        static Place of(Turn turn, int action) {
            Place place = new Place();
            turn.actions(place, action);
            return place;
        }

        // Actions are plain structs without a table header, so only keep the position
        @Override
        protected void __reset(int position, ByteBuffer buffer) {
            bb_pos = position;
            bb = buffer;
        }

        int position() {
            return bb_pos;
        }
    }

    static class Unit {
        int type;
        int team;
        int x;
        int y;
        int health;
        int cheese;
        int round;
        String lastHit = "unknown";
        int hitRound = -10;
    }

    static final Map<Integer, Unit> units = new TreeMap<>();

    static void spawn(SpawnAction s, int round) {
        Unit u = new Unit();
        u.type = s.robotType();
        u.team = s.team();
        u.x = s.x();
        u.y = s.y();
        u.round = round;
        units.put(s.id(), u);
    }

    static void hit(int id, String by, int round) {
        Unit u = units.get(id);
        if (u != null) {
            u.lastHit = by;
            u.hitRound = round;
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Usage: ReplayReport replay-file A|B");
            return;
        }
        int us = args[1].equalsIgnoreCase("A") ? 1 : 2;
        byte[] bytes;
        try (GZIPInputStream in = new GZIPInputStream(new FileInputStream(args[0]))) {
            bytes = in.readAllBytes();
        }
        GameWrapper game = GameWrapper.getRootAsGameWrapper(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN));
        Map<String, Integer> deaths = new TreeMap<>();
        Set<Integer> dead = new HashSet<>();
        int width = 0;
        String line = "";

        System.out.println("Every number is team A - team B");
        for (int i = 0; i < game.eventsLength(); i++) {
            EventWrapper event = game.events(i);
            if (event.eType() == Event.MatchHeader) {
                GameMap map = ((MatchHeader) event.e(new MatchHeader())).map();
                width = map.size().x();
                InitialBodyTable bodies = map.initialBodies();
                for (int k = 0; k < bodies.spawnActionsLength(); k++) {
                    spawn(bodies.spawnActions(k), 0);
                }
            }
            if (event.eType() != Event.Round) {
                continue;
            }
            Round round = (Round) event.e(new Round());
            int now = round.roundId();
            for (int k = 0; k < round.turnsLength(); k++) {
                Turn turn = round.turns(k);
                Unit actor = units.get(turn.robotId());
                for (int q = 0; q < turn.actionsLength(); q++) {
                    Place p = Place.of(turn, q);
                    switch (turn.actionsType(q)) {
                        case Action.SpawnAction ->
                            spawn(new SpawnAction().__assign(p.position(), p.getByteBuffer()), now);
                        case Action.RatAttack ->
                            hit(new RatAttack().__assign(p.position(), p.getByteBuffer()).id(),
                                    actor != null && actor.type == KING ? "enemy king" : "enemy rat", now);
                        case Action.CatScratch -> {
                            int loc = new CatScratch().__assign(p.position(), p.getByteBuffer()).loc();
                            for (Unit u : units.values()) {
                                if (u.type == RAT && u.round >= now - 1 && u.y * width + u.x == loc) {
                                    u.lastHit = "cat";
                                    u.hitRound = now;
                                }
                            }
                        }
                        case Action.DieAction -> {
                            // A cat that lands on a rat kills it at once, with no attack in the replay
                            if (actor != null && actor.type == CAT) {
                                hit(new DieAction().__assign(p.position(), p.getByteBuffer()).id(), "cat", now);
                            }
                        }
                        default -> { }
                    }
                }
                if (actor != null) {
                    actor.x = turn.x();
                    actor.y = turn.y();
                    actor.health = turn.health();
                    actor.cheese = turn.cheese();
                    actor.round = now;
                }
            }
            for (Map.Entry<Integer, Unit> entry : units.entrySet()) {
                Unit u = entry.getValue();
                if (u.type == RAT && u.round < now - 3 && dead.add(entry.getKey()) && u.team == us) {
                    String by = u.hitRound >= u.round - 3 ? u.lastHit : "unknown";
                    deaths.merge(by + (u.cheese > 0 ? ", carrying cheese" : ", empty"), 1, Integer::sum);
                }
            }
            int[] kingHealth = new int[3];
            for (Unit u : units.values()) {
                if (u.type == KING && u.round >= now - 1) {
                    kingHealth[u.team] = Math.max(kingHealth[u.team], u.health);
                }
            }
            line = String.format("r%-5d rats %3d - %-3d  cheese delivered %6d - %-6d  cat damage %5d - %-5d"
                            + "  king health %3d - %d", now, round.teamAliveBabyRats(0), round.teamAliveBabyRats(1),
                    round.teamCheeseTransferred(0), round.teamCheeseTransferred(1),
                    round.teamCatDamage(0), round.teamCatDamage(1), kingHealth[1], kingHealth[2]);
            if (now % 100 == 0) {
                System.out.println(line);
            }
        }
        System.out.println(line + "  (end)");
        System.out.println("\nHow the rats of team " + args[1].toUpperCase() + " died:");
        deaths.forEach((how, count) -> System.out.println("  " + count + "  " + how));
    }
}
