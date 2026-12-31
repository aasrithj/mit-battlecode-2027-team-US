package skeleton.skeleton_02;

import battlecode.common.*;

/** Moving around: straight at a target and along whatever blocks it, home with cheese, exploring, digging. */
public class Navigation {
    public static final Direction[] DIRECTIONS = {
        Direction.NORTH, Direction.NORTHEAST, Direction.EAST, Direction.SOUTHEAST,
        Direction.SOUTH, Direction.SOUTHWEST, Direction.WEST, Direction.NORTHWEST,
    };
    /** Below this much cheese, a rat only digs with cheese it carries itself. */
    public static final int DIG_RESERVE = 850;
    /** Then give up on this side of the wall and try the other one. */
    public static final int WALL_MOVE_LIMIT = 56;

    private final RobotController rc;
    private final MapMemory map;

    public int wallHeading = -1; // the direction we try first along the wall, or -1 if we are not following one
    public boolean retrace; // walking back the way we came
    private int wallStart; // how far the target was when we met the wall
    private int wallMoves;
    private int hand; // which side the wall is on: 1 or -1
    private int exploreSteps; // moves left along the edge we are exploring
    private int randomState;

    public Navigation(RobotController rc, MapMemory map) {
        this.rc = rc;
        this.map = map;
        randomState = rc.getID();
        hand = (rc.getID() & 1) == 0 ? -1 : 1;
    }

    /** Call this when the robot starts going somewhere else. */
    public void reset() {
        wallHeading = -1;
        wallMoves = 0;
        retrace = false;
    }

    public void forgetWall() {
        wallHeading = -1;
    }

    /**
     * One step closer to the target. Follows a blocked edge until we can beat the distance we started at. The
     * border of the map is a reason to turn around, not to walk along all four sides.
     */
    public void goTo(MapLocation target) throws GameActionException {
        if (!rc.isMovementReady()) {
            return;
        }
        MapLocation me = rc.getLocation();
        if (wallHeading >= 0) {
            if (me.distanceSquaredTo(target) < wallStart) {
                wallHeading = -1;
            } else if (++wallMoves > WALL_MOVE_LIMIT) {
                wallHeading = -1;
                hand = -hand;
            }
        }
        int firstStep = 0;
        if (wallHeading < 0) {
            Direction direct = me.directionTo(target);
            boolean canStep = rc.canMove(direct);
            face(direct);
            if (canStep) {
                rc.move(direct);
                return;
            }
            MapLocation block = me.add(direct);
            if (rc.canSenseLocation(block)) {
                MapInfo tile = rc.senseMapInfo(block);
                if (tile.isDirt() && canFundDig()) {
                    if (rc.canRemoveDirt(block)) {
                        rc.removeDirt(block);
                        if (rc.canMove(direct)) {
                            rc.move(direct);
                        }
                    }
                    return;
                }
                // We just saw that this step is blocked, so the wall starts at the next one
                firstStep = 1;
                // Another robot may move next turn, so try to slip past it first
                if (tile.isPassable() && (move(direct.rotateLeft()) || move(direct.rotateRight()))) {
                    return;
                }
            }
            wallHeading = direct.ordinal();
            wallStart = me.distanceSquaredTo(target);
            wallMoves = 0;
        }
        followWall(me, firstStep);
    }

    private void followWall(MapLocation me, int firstStep) throws GameActionException {
        boolean reversed = false;
        for (int n = firstStep; n < 8; n++) {
            int heading = (wallHeading + n * hand) & 7;
            Direction step = DIRECTIONS[heading];
            if (!rc.canMove(step)) {
                MapLocation next = me.add(step);
                if (!reversed && !rc.onTheMap(next)) {
                    reversed = true;
                    hand = -hand;
                    wallHeading = heading;
                    n = 0;
                    continue;
                }
                if (!rc.canRemoveDirt(next) || !canFundDig()) {
                    continue;
                }
                rc.removeDirt(next);
                if (!rc.canMove(step)) {
                    return;
                }
            }
            wallHeading = (heading - 2 * hand) & 7;
            faceAndMove(step);
            return;
        }
    }

    /** One step home: around dangers first, then straight, then back the way we came, then along the wall. */
    public void goHome(MapLocation home, Combat combat) throws GameActionException {
        if (!rc.isMovementReady()) {
            return;
        }
        if (goAround(home, combat)) {
            reset();
            return;
        }
        MapLocation me = rc.getLocation();
        Direction back = map.wayBack(me);
        if (back != Direction.CENTER && me.distanceSquaredTo(home) > 18) {
            Direction direct = me.directionTo(home);
            if (!retrace && rc.canMove(direct)) {
                // Keep following a wall if we already are
                if (wallHeading < 0) {
                    faceAndMove(direct);
                    return;
                }
            } else if (rc.canMove(back)) {
                retrace = true;
                faceAndMove(back);
                return;
            }
        }
        retrace = false;
        goTo(home);
    }

    /**
     * One step closer to the target, but around the dangers. Every tile a danger is too close counts like a
     * few extra tiles of walking. Returns false if there is no danger near.
     */
    private boolean goAround(MapLocation target, Combat combat) throws GameActionException {
        MapLocation me = rc.getLocation();
        if (!combat.inDanger(me)) {
            return false;
        }
        Direction best = null;
        double bestCost = Double.MAX_VALUE;
        for (Direction dir : DIRECTIONS) {
            if (!rc.canMove(dir)) {
                continue;
            }
            MapLocation next = me.add(dir);
            double cost = Math.sqrt(next.distanceSquaredTo(target));
            cost += combat.enemyPenalty(next);
            cost += combat.catPenalty(next);
            if (cost < bestCost) {
                best = dir;
                bestCost = cost;
            }
        }
        if (best == null) {
            return false;
        }
        faceAndMove(best);
        return true;
    }

    /** Follows an edge for a limited distance to find narrow passages, then crosses open ground again. */
    public void explore(int flags) throws GameActionException {
        if (!rc.isMovementReady()) {
            return;
        }
        boolean hungry = (flags & Comms.HUNGRY) != 0;
        // When a lot of digging still has not led to contact, look for passages toward midfield. Use half the
        // explorers during a shortage and a quarter otherwise.
        if ((flags & Comms.TUNNEL) != 0 && (rc.getID() & (hungry ? 1 : 3)) == 0 && tunnel()) {
            return;
        }
        if (exploreSteps == 0) {
            if (rc.canMoveForward()) {
                rc.moveForward();
                return;
            }
            if (digAhead()) {
                return;
            }
            exploreSteps = 12 + (rc.getID() & 31);
        }
        Direction dir = alongEdge();
        if (dir == null) {
            return;
        }
        faceAndMove(dir);
        if (--exploreSteps == 0) {
            hand = -hand;
            if (hungry) {
                turnRandomly();
            }
        }
    }

    /** The first free direction from the side the edge is on, or null if we dig or are shut in. */
    private Direction alongEdge() throws GameActionException {
        int front = rc.getDirection().ordinal();
        for (int turn = -2; turn <= 5; turn++) {
            Direction dir = DIRECTIONS[(front + turn * hand) & 7];
            if (rc.canMove(dir)) {
                return dir;
            }
            if (turn == 0 && digAhead()) {
                return null;
            }
        }
        return null;
    }

    /** One step to a tile we have not visited, as much toward midfield as possible, digging if needed. */
    private boolean tunnel() throws GameActionException {
        MapLocation me = rc.getLocation();
        int dir = me.directionTo(new MapLocation(rc.getMapWidth() / 2, rc.getMapHeight() / 2)).ordinal();
        for (int i = 0; i < 8; i++) {
            int side = (i & 1) == 0 ? i / 2 : -(i + 1) / 2;
            Direction step = DIRECTIONS[(dir + hand * side) & 7];
            MapLocation to = me.add(step);
            if (!rc.onTheMap(to) || map.visited(to)) {
                continue;
            }
            if (!rc.canMove(step)) {
                if (!rc.canSenseLocation(to) || !rc.senseMapInfo(to).isDirt()) {
                    continue;
                }
                face(step);
                if (!rc.canRemoveDirt(to)) {
                    return true;
                }
                rc.removeDirt(to);
                if (!rc.canMove(step)) {
                    return true;
                }
            }
            faceAndMove(step);
            return true;
        }
        Direction back = map.wayBack(me);
        if (back == Direction.CENTER || !rc.canMove(back)) {
            return false;
        }
        faceAndMove(back);
        return true;
    }

    /** Steps away from a place, sideways if there is no other way. */
    public void makeWay(MapLocation from) throws GameActionException {
        if (!rc.isMovementReady()) {
            return;
        }
        Direction away = from.directionTo(rc.getLocation());
        face(away);
        Direction left = away.rotateLeft();
        Direction right = away.rotateRight();
        if (!move(away) && !move(left) && !move(right) && !move(left.rotateLeft())) {
            move(right.rotateRight());
        }
    }

    /** Walks straight at something close by, and looks around when it is blocked. */
    public void approach(MapLocation target) throws GameActionException {
        face(rc.getLocation().directionTo(target));
        if (rc.canMoveForward()) {
            rc.moveForward();
        } else {
            turnRandomly();
        }
    }

    /** Turns if we can. */
    public void face(Direction dir) throws GameActionException {
        if (dir != rc.getDirection() && rc.canTurn(dir)) {
            rc.turn(dir);
        }
    }

    /** Only for a direction that canMove allows. */
    public void faceAndMove(Direction dir) throws GameActionException {
        face(dir);
        rc.move(dir);
    }

    /** Moves without turning, if we can. */
    public boolean move(Direction dir) throws GameActionException {
        if (!rc.canMove(dir)) {
            return false;
        }
        rc.move(dir);
        return true;
    }

    /** Every robot has its own row of random numbers, so a group does not keep making the same turn. */
    public void turnRandomly() throws GameActionException {
        randomState = randomState * 1664525 + 1013904223;
        Direction dir = DIRECTIONS[randomState >>> 29];
        if (rc.canTurn(dir)) {
            rc.turn(dir);
        }
    }

    public boolean canFundDig() {
        return rc.getGlobalCheese() > DIG_RESERVE || rc.getRawCheese() >= GameConstants.DIG_DIRT_CHEESE_COST;
    }

    /**
     * If the tile in front is dirt, digs it out, or waits if digging is on cooldown. Some maps seal our king
     * in with dirt, so without this no rat ever reaches any cheese. Returns false if there is no dirt ahead or
     * we cannot afford to dig.
     */
    public boolean digAhead() throws GameActionException {
        if (!canFundDig()) {
            return false;
        }
        MapLocation ahead = rc.adjacentLocation(rc.getDirection());
        if (rc.canRemoveDirt(ahead)) {
            rc.removeDirt(ahead);
            if (rc.canMoveForward()) {
                rc.moveForward();
            }
            return true;
        }
        return !rc.isActionReady() && rc.canSenseLocation(ahead) && rc.senseMapInfo(ahead).isDirt();
    }

    /** Which way around a king is shorter, seen from the direction we wanted to go. */
    public void pickSide(Direction toward, MapLocation center) {
        MapLocation me = rc.getLocation();
        int side = toward.dx * (center.y - me.y) - toward.dy * (center.x - me.x);
        if (wallHeading < 0 && side != 0) {
            hand = side > 0 ? -1 : 1;
        }
    }
}
