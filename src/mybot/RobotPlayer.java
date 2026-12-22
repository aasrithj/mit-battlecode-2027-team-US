package mybot;

import battlecode.common.*;
import java.util.Random;

public class RobotPlayer {
    static int turnCount = 0;
    static int ratsBuilt = 0;
    static final Random rng = new Random(6147);

    static final Direction[] directions = {
        Direction.NORTH,
        Direction.NORTHEAST,
        Direction.EAST,
        Direction.SOUTHEAST,
        Direction.SOUTH,
        Direction.SOUTHWEST,
        Direction.WEST,
        Direction.NORTHWEST,
    };

    @SuppressWarnings("unused")
    public static void run(RobotController rc) throws GameActionException {
        while (true) {
            turnCount += 1;
            try {
                // 1. Pick up any adjacent cheese
                for (MapInfo tile : rc.senseNearbyMapInfos()) {
                    if (tile.getCheeseAmount() > 0 && rc.canPickUpCheese(tile.getMapLocation())) {
                        rc.pickUpCheese(tile.getMapLocation());
                    }
                }

                // 2. Attack any nearby enemy rats or enemy Rat King
                for (RobotInfo robot : rc.senseNearbyRobots()) {
                    if (robot.getTeam() != rc.getTeam() && robot.getTeam() != Team.NEUTRAL) {
                        if (rc.canAttack(robot.getLocation())) {
                            rc.attack(robot.getLocation());
                            break;
                        }
                    }
                }

                // 3. Rat King builds up to 4 baby rats to gather cheese and fight
                if (rc.getType() == UnitType.RAT_KING && ratsBuilt < 4) {
                    for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), 8)) {
                        if (rc.canBuildRat(loc)) {
                            rc.buildRat(loc);
                            ratsBuilt++;
                            break;
                        }
                    }
                }

                // 4. Baby rats turn toward the closest cheese or enemy they can sense.
                // The Rat King keeps its exact original movement so it never gets cornered.
                MapLocation target = rc.getType() == UnitType.BABY_RAT ? findTarget(rc) : null;
                if (target != null) {
                    Direction toTarget = rc.getLocation().directionTo(target);
                    if (toTarget != rc.getDirection() && rc.canTurn(toTarget)) {
                        rc.turn(toTarget);
                    }
                }

                // Then step forward, or turn at random if something is in the way
                if (rc.canMoveForward()) {
                    rc.moveForward();
                } else {
                    Direction dir = directions[rng.nextInt(8)];
                    if (rc.canTurn(dir)) {
                        rc.turn(dir);
                    }
                }
            } catch (GameActionException e) {
                e.printStackTrace();
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    /** Returns the closest cheese or enemy rat this robot can sense, or null if there is none. */
    static MapLocation findTarget(RobotController rc) throws GameActionException {
        MapLocation me = rc.getLocation();
        MapLocation best = null;
        int bestDist = Integer.MAX_VALUE;

        for (MapInfo tile : rc.senseNearbyMapInfos()) {
            int dist = me.distanceSquaredTo(tile.getMapLocation());
            // dist > 0: there is no direction to turn toward a tile we are standing on
            if (tile.getCheeseAmount() > 0 && dist > 0 && dist < bestDist) {
                best = tile.getMapLocation();
                bestDist = dist;
            }
        }
        for (RobotInfo robot : rc.senseNearbyRobots(-1, rc.getTeam().opponent())) {
            int dist = me.distanceSquaredTo(robot.getLocation());
            if (dist < bestDist) {
                best = robot.getLocation();
                bestDist = dist;
            }
        }
        return best;
    }
}
