package skeleton.skeleton_03;

import battlecode.common.*;

/**
 * Plans the shortest way to a target around every wall we have seen. Tiles we have not seen count as open, so
 * a robot always has a way to try, and plans again when it sees more.
 *
 * The plan spreads out from the target one step at a time until it reaches us. It works on whole rows, one bit
 * per tile. Of each tile we only keep its number of steps modulo 4. That is enough to walk, because the numbers
 * of neighbors differ by at most 1. A long plan takes several turns, and until then we keep using the last one.
 */
public class PathFinder {
    /** Stop planning for this turn when we have used this much bytecode. One more step costs at most 3000. */
    public static final int BYTECODE_BUDGET = 3500;

    private final RobotController rc;
    private final MapMemory map;
    private final int height;

    private MapLocation target;
    private Plan plan; // the last finished one, or null
    private Plan next; // the one we are working on, or null
    private int plannedVersion; // what the map looked like when we started the newest plan

    private static class Plan {
        final long[] reached;
        final long[] low; // the number of steps modulo 4, in two bits
        final long[] high;
        long[] edge; // the tiles we reached in the last step
        int from;
        int to;
        int steps;

        Plan(int rows) {
            reached = new long[rows];
            low = new long[rows];
            high = new long[rows];
            edge = new long[rows];
        }
    }

    public PathFinder(RobotController rc, MapMemory map) {
        this.rc = rc;
        this.map = map;
        height = rc.getMapHeight();
    }

    /** Forgets the plan if it was for another place. */
    public void setTarget(MapLocation loc) {
        if (!loc.equals(target)) {
            target = loc;
            plan = null;
            next = null;
        }
    }

    /** Works on the plan until it is finished or this turn's bytecode is used up. */
    public void think() {
        if (next == null) {
            if (plan != null && plannedVersion == map.version) {
                return;
            }
            plannedVersion = map.version;
            next = new Plan(height + 2);
            int y = target.y + 1;
            next.edge[y] = next.reached[y] = 1L << (target.x + 1);
            next.from = next.to = y;
        }
        MapLocation me = rc.getLocation();
        int myRow = me.y + 1;
        long myBit = 1L << (me.x + 1);
        Plan p = next;
        long[] reached = p.reached;
        long[] edge = p.edge;
        long[] closed = map.closed;
        while ((reached[myRow] & myBit) == 0) {
            if (Clock.getBytecodeNum() > BYTECODE_BUDGET) {
                return;
            }
            p.steps++;
            long[] low = (p.steps & 1) != 0 ? p.low : null;
            long[] high = (p.steps & 2) != 0 ? p.high : null;
            int first = Math.max(1, p.from - 1);
            int last = Math.min(height, p.to + 1);
            p.from = height + 1;
            p.to = 0;
            long below = 0;
            long row = edge[first];
            if (first > 1) {
                below = edge[first - 1];
            }
            for (int y = first; y <= last; y++) {
                long above = edge[y + 1];
                long spread = below | row | above;
                below = row;
                row = above;
                if (spread == 0) {
                    continue;
                }
                spread = (spread | spread << 1 | spread >>> 1) & ~(closed[y] | reached[y]);
                edge[y] = spread;
                if (spread == 0) {
                    continue;
                }
                reached[y] |= spread;
                if (low != null) {
                    low[y] |= spread;
                }
                if (high != null) {
                    high[y] |= spread;
                }
                if (p.to == 0) {
                    p.from = y;
                }
                p.to = y;
            }
            if (p.to == 0) {
                break; // no way there
            }
        }
        plan = p;
        next = null;
    }

    /**
     * The next step of the plan, or null if there is none that we can take now. If a robot is in the way, a step
     * sideways that does not take us farther from the target is fine too.
     */
    public Direction nextStep() {
        if (plan == null) {
            return null;
        }
        MapLocation me = rc.getLocation();
        int mine = stepsModulo4(me.x + 1, me.y + 1);
        if (mine < 0) {
            return null;
        }
        int closer = (mine + 3) & 3;
        int direct = me.directionTo(target).ordinal();
        Direction sideways = null;
        for (int i = 0; i < 8; i++) {
            int turn = (i & 1) == 0 ? i / 2 : -(i + 1) / 2;
            Direction dir = Navigation.DIRECTIONS[(direct + turn) & 7];
            if (!rc.canMove(dir)) {
                continue;
            }
            int steps = stepsModulo4(me.x + 1 + dir.dx, me.y + 1 + dir.dy);
            if (steps == closer) {
                return dir;
            }
            if (steps == mine && sideways == null) {
                sideways = dir;
            }
        }
        return sideways;
    }

    private int stepsModulo4(int x, int y) {
        if ((plan.reached[y] >>> x & 1) == 0) {
            return -1;
        }
        return (int) (plan.low[y] >>> x & 1) | (int) (plan.high[y] >>> x & 1) << 1;
    }
}
