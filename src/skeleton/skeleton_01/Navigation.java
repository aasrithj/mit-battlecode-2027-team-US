package skeleton.skeleton_01;

import battlecode.common.*;
import java.util.Random;

/**
 * Moving around. goTo walks straight at the target and follows the wall when that stops working. This is
 * the wall following of rcCanWin_v9, with the three mistakes we found there already fixed.
 */
public class Navigation {
    public static final Direction[] DIRECTIONS = {
        Direction.NORTH, Direction.NORTHEAST, Direction.EAST, Direction.SOUTHEAST,
        Direction.SOUTH, Direction.SOUTHWEST, Direction.WEST, Direction.NORTHWEST,
    };
    /** Moves without getting closer before we follow the wall. */
    public static final int STUCK_MOVES = 8;
    /** The way that looks shorter can be the wrong one, so turn around after this many moves. */
    public static final int FIRST_WAY_MOVES = 10;
    /** Then give up, or we could circle a free-standing block forever. */
    public static final int WALL_MOVE_LIMIT = 60;

    private final RobotController rc;
    private final MapMemory map;
    private final Random random;

    // Where we got closest to the target. A place and not a distance, because targets can move.
    private MapLocation closestAt;
    private int stuckMoves;
    private MapLocation followed; // the wall tile beside us, or null if we are not following one
    private int wallMoves;
    private int blockedMoves;
    private boolean turnLeft;
    private boolean turnedBack;
    private boolean otherWay;

    public Navigation(RobotController rc, MapMemory map) {
        this.rc = rc;
        this.map = map;
        random = new Random(rc.getID()); // the same game every time we run it, but robots differ
    }

    /** Call this when the robot starts going somewhere else, or it remembers being stuck. */
    public void reset() {
        closestAt = null;
        stuckMoves = 0;
        followed = null;
        otherWay = false;
    }

    /** One step closer to the target. */
    public void goTo(MapLocation target) throws GameActionException {
        MapLocation me = rc.getLocation();
        if (!rc.isMovementReady() || me.equals(target)) {
            return;
        }
        if (closestAt == null || me.distanceSquaredTo(target) < closestAt.distanceSquaredTo(target)) {
            closestAt = me;
            stuckMoves = 0;
            followed = null;
        } else {
            stuckMoves++;
            if (followWall(me, target)) {
                return;
            }
        }
        Direction dir = me.directionTo(target);
        if (!step(dir) && !step(dir.rotateLeft()) && !step(dir.rotateRight())) {
            step(DIRECTIONS[random.nextInt(8)]);
        }
    }

    /**
     * One step closer to the target, but around the dangers. Every tile a danger is too close counts like
     * three extra tiles of walking. Returns false if there is no danger near, so use goTo.
     */
    public boolean goAround(MapLocation target, Combat.Danger... dangers) throws GameActionException {
        MapLocation me = rc.getLocation();
        boolean close = false;
        for (Combat.Danger danger : dangers) {
            close |= danger.tooClose(me, rc.getRoundNum()) > -1;
        }
        if (!close) {
            return false;
        }
        if (!rc.isMovementReady()) {
            return true;
        }
        Direction best = null;
        double bestCost = Double.MAX_VALUE;
        for (Direction dir : DIRECTIONS) {
            if (rc.canMove(dir)) {
                MapLocation next = me.add(dir);
                double cost = Math.sqrt(next.distanceSquaredTo(target));
                for (Combat.Danger danger : dangers) {
                    cost += 3 * Math.max(0, danger.tooClose(next, rc.getRoundNum()));
                }
                if (cost < bestCost) {
                    best = dir;
                    bestCost = cost;
                }
            }
        }
        return best != null && step(best);
    }

    /** Walks straight on, and turns some other way when something is in front. */
    public void explore() throws GameActionException {
        if (rc.isMovementReady() && !step(rc.getDirection())) {
            face(DIRECTIONS[random.nextInt(8)]);
        }
    }

    /** Turns if we can. 2027: drop this if robots do not face a direction. */
    public void face(Direction dir) throws GameActionException {
        if (dir != Direction.CENTER && dir != rc.getDirection() && rc.canTurn(dir)) {
            rc.turn(dir);
        }
    }

    /** Takes one step, or digs if dirt is in the way. Returns false if we can do neither. */
    public boolean step(Direction dir) throws GameActionException {
        if (dir == Direction.CENTER) {
            return false;
        }
        face(dir);
        if (rc.canMove(dir)) {
            rc.move(dir);
            return true;
        }
        return clear(rc.getLocation().add(dir));
    }

    /** 2027: whatever can be removed from the way. Returns true if it is gone or we are working on it. */
    private boolean clear(MapLocation loc) throws GameActionException {
        if (!rc.canSenseLocation(loc) || !rc.senseMapInfo(loc).isDirt()
                || rc.getAllCheese() < GameConstants.DIG_DIRT_CHEESE_COST) {
            return false;
        }
        if (rc.canRemoveDirt(loc)) {
            rc.removeDirt(loc);
        }
        return true;
    }

    private boolean followWall(MapLocation me, MapLocation target) throws GameActionException {
        if (followed == null) {
            MapLocation ahead = me.add(me.directionTo(target));
            if (stuckMoves < STUCK_MOVES || !map.isWall(ahead)) {
                return false;
            }
            startFollowing(me, ahead, target);
        }
        // We had to step away from the wall. It can also have been a robot, and then we may stand on it.
        if (me.distanceSquaredTo(followed) > 2 || me.equals(followed)) {
            followed = null;
            return false;
        }
        wallMoves++;
        if (wallMoves > WALL_MOVE_LIMIT) {
            return giveUp();
        }
        if (wallMoves > FIRST_WAY_MOVES && !turnedBack) {
            turnBack();
        }

        // Starting from the wall, turn until a tile is free
        Direction dir = me.directionTo(followed);
        MapLocation wall = followed;
        for (int i = 0; i < 8; i++) {
            MapLocation next = me.add(dir);
            if (!rc.onTheMap(next)) {
                // Going around the edge of the map takes too long
                if (turnedBack) {
                    return giveUp();
                }
                turnBack();
                return true;
            }
            boolean waitedLongEnough = blockedMoves >= 3 && rc.canSenseRobotAtLocation(next);
            if (!map.isWall(next) && !waitedLongEnough) {
                break;
            }
            wall = next;
            dir = turnLeft ? dir.rotateLeft() : dir.rotateRight();
        }
        if (!step(dir)) {
            blockedMoves++;
        } else if (!rc.getLocation().equals(me)) {
            followed = wall;
            blockedMoves = 0;
        }
        return true;
    }

    private void startFollowing(MapLocation me, MapLocation wall, MapLocation target) {
        followed = wall;
        wallMoves = 0;
        blockedMoves = 0;
        turnedBack = false;
        if (otherWay) {
            turnLeft = !turnLeft;
            otherWay = false;
            return;
        }
        // Start the way that leads closer to the target
        Direction left = me.directionTo(wall);
        Direction right = left;
        for (int i = 0; i < 7 && map.isWall(me.add(left)); i++) {
            left = left.rotateLeft();
        }
        for (int i = 0; i < 7 && map.isWall(me.add(right)); i++) {
            right = right.rotateRight();
        }
        turnLeft = me.add(left).distanceSquaredTo(target) <= me.add(right).distanceSquaredTo(target);
    }

    private void turnBack() {
        turnedBack = true;
        turnLeft = !turnLeft;
    }

    /** Walks the plain way for a while, then tries the wall again in the other direction. */
    private boolean giveUp() {
        followed = null;
        stuckMoves = -WALL_MOVE_LIMIT / 2;
        otherWay = true;
        return false;
    }
}
