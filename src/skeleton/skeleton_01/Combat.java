package skeleton.skeleton_01;

import battlecode.common.*;

/** Who is around us, who we attack, and who we stay away from. */
public class Combat {
    /** Something to keep away from. Remembered for a few rounds, because robots only see ahead. */
    public static class Danger {
        static final int MEMORY = 3;
        final int space; // how many tiles we want to stay away
        private MapLocation place;
        private int round;

        public Danger(int space) {
            this.space = space;
        }

        void seen(MapLocation place, int round) {
            this.place = place;
            this.round = round;
        }

        /** How many tiles loc is inside the space we want to keep. Negative means it is outside. */
        double tooClose(MapLocation loc, int now) {
            if (place == null || now - round > MEMORY) {
                return Double.NEGATIVE_INFINITY;
            }
            return space - Math.sqrt(loc.distanceSquaredTo(place));
        }
    }

    // 2027: one danger for each kind of robot we should avoid
    public final Danger enemyDanger = new Danger(4);
    public final Danger catDanger = new Danger(5);

    /** The closest one this turn, or null. */
    public RobotInfo enemy;
    public RobotInfo cat;

    private final RobotController rc;

    public Combat(RobotController rc) {
        this.rc = rc;
    }

    public void update() {
        MapLocation me = rc.getLocation();
        enemy = null;
        cat = null;
        for (RobotInfo robot : rc.senseNearbyRobots()) {
            if (robot.getTeam() == rc.getTeam()) {
                continue;
            }
            if (robot.getType() == UnitType.CAT) {
                cat = closer(me, robot, cat);
            } else {
                enemy = closer(me, robot, enemy);
            }
        }
        if (enemy != null) {
            enemyDanger.seen(closestTile(me, enemy), rc.getRoundNum());
        }
        if (cat != null) {
            catDanger.seen(closestTile(me, cat), rc.getRoundNum());
        }
    }

    /** Attacks the robot if any of its tiles is in reach. */
    public boolean attack(RobotInfo robot) throws GameActionException {
        if (robot == null || !rc.isActionReady()) {
            return false;
        }
        for (MapLocation tile : robot.getType().getAllTypeLocations(robot.getLocation())) {
            if (rc.canAttack(tile)) {
                rc.attack(tile);
                return true;
            }
        }
        return false;
    }

    private static RobotInfo closer(MapLocation me, RobotInfo a, RobotInfo b) {
        return b == null || me.distanceSquaredTo(a.getLocation()) < me.distanceSquaredTo(b.getLocation()) ? a : b;
    }

    /** Big robots cover more than one tile, and the closest one is the one that matters. */
    public static MapLocation closestTile(MapLocation me, RobotInfo robot) {
        MapLocation best = robot.getLocation();
        for (MapLocation tile : robot.getType().getAllTypeLocations(robot.getLocation())) {
            if (me.distanceSquaredTo(tile) < me.distanceSquaredTo(best)) {
                best = tile;
            }
        }
        return best;
    }
}
