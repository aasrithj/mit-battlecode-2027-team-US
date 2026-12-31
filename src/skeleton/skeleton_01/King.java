package skeleton.skeleton_01;

import battlecode.common.*;

/** Our base: builds rats, tells them where he is, and stays alive. */
public class King extends Robot {
    /** Only build with more cheese than this. The king eats from the same pile. */
    public static final int RESERVE = 2300;
    /** Below the reserve, still build while a rat costs no more than this: with no rats, no cheese comes in. */
    public static final int CHEAP_RAT = 20;

    public King(RobotController rc) {
        super(rc);
    }

    @Override
    public void act() throws GameActionException {
        combat.attack(combat.enemy);
        combat.attack(combat.cat);
        build();
        if (combat.cat != null) {
            flee(Combat.closestTile(rc.getLocation(), combat.cat));
        }
        comms.shareHome(rc.getLocation(), combat.cat != null);
    }

    private void build() throws GameActionException {
        int cost = rc.getCurrentRatCost();
        if (cost > CHEAP_RAT && rc.getGlobalCheese() - cost < RESERVE) {
            return;
        }
        MapLocation dirt = null;
        for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(),
                GameConstants.BUILD_ROBOT_RADIUS_SQUARED)) {
            if (rc.canBuildRat(loc)) {
                rc.buildRat(loc);
                return;
            }
            if (rc.canRemoveDirt(loc)) {
                dirt = loc;
            }
        }
        // Some maps shut the king in with dirt
        if (dirt != null) {
            rc.removeDirt(dirt);
        }
    }

    /** One step away from the danger, but never into a dead end. */
    private void flee(MapLocation danger) throws GameActionException {
        MapLocation me = rc.getLocation();
        Direction best = null;
        int bestDist = me.distanceSquaredTo(danger);
        for (Direction dir : Navigation.DIRECTIONS) {
            MapLocation next = me.add(dir);
            int dist = next.distanceSquaredTo(danger);
            if (dist > bestDist && rc.canMove(dir) && !map.isDeadEnd(me, next, 1)) {
                best = dir;
                bestDist = dist;
            }
        }
        if (best != null) {
            nav.step(best);
        }
    }
}
