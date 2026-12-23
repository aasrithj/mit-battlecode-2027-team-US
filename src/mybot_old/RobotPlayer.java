package mybot_old;

import battlecode.common.*;
import java.util.Random;

public class RobotPlayer {
    static int turnCount = 0;
    // Only build rats with cheese above this. We start with 2500 and the Rat King eats 2 per round,
    // so a low reserve spends its food on rats and it starves on maps with little cheese.
    static final int CHEESE_RESERVE = 2300;
    // The Rat King backs away from cats within this squared distance (25 is as far as it can see)
    static final int CAT_FLEE_RADIUS_SQUARED = 25;
    static int detourTurns = 0; // turns left walking around an obstacle on the way to the Rat King
    static final int DETOUR_LENGTH = 5;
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

                // 3. Rat King builds baby rats whenever paying for one still leaves the reserve.
                // A rat costs 10 cheese, plus 10 more for every 4 baby rats we have alive.
                if (rc.getType() == UnitType.RAT_KING
                        && rc.getGlobalCheese() - rc.getCurrentRatCost() >= CHEESE_RESERVE) {
                    for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), 8)) {
                        if (rc.canBuildRat(loc)) {
                            rc.buildRat(loc);
                            break;
                        }
                    }
                }

                // 4. Baby rats carrying cheese head for our Rat King and hand it over.
                // Otherwise they turn toward the closest cheese or enemy they can sense.
                // The Rat King wanders as before, unless a cat is close: then it backs away.
                boolean delivering = rc.getType() == UnitType.BABY_RAT && rc.getRawCheese() > 0;
                MapLocation target = null;
                if (delivering) {
                    MapLocation king = new MapLocation(rc.readSharedArray(0), rc.readSharedArray(1));
                    boolean inRange = rc.getLocation().distanceSquaredTo(king)
                            <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED;
                    if (inRange || detourTurns == 0) {
                        target = king;
                    } else {
                        detourTurns--;
                    }
                } else if (rc.getType() == UnitType.BABY_RAT) {
                    target = findTarget(rc);
                }

                if (target != null) {
                    Direction toTarget = rc.getLocation().directionTo(target);
                    if (toTarget != rc.getDirection() && rc.canTurn(toTarget)) {
                        rc.turn(toTarget);
                    }
                    // We must face the Rat King to hand over cheese, so try this after turning
                    if (delivering && rc.canTransferCheese(target, rc.getRawCheese())) {
                        rc.transferCheese(target, rc.getRawCheese());
                    }
                }

                // Then step forward, or turn at random if something is in the way
                if (rc.getType() == UnitType.RAT_KING && fleeFromCats(rc)) {
                    // A cat is close, so the king has already done its movement for this turn
                } else if (rc.getType() == UnitType.BABY_RAT && (delivering || target == null)
                        && digAhead(rc)) {
                    // Dig while exploring or delivering, but not while chasing something we can see.
                    // Keep facing the dirt until it is gone instead of turning away.
                } else if (rc.canMoveForward()) {
                    rc.moveForward();
                } else if (!delivering || rc.isMovementReady()) {
                    // Cheese slows a rat down. While delivering, "can't move" often just means it is
                    // still on cooldown, so it waits and keeps facing the king instead of turning away.
                    Direction dir = directions[rng.nextInt(8)];
                    if (rc.canTurn(dir)) {
                        rc.turn(dir);
                        // Walk this way for a bit, or we would turn straight back into the obstacle
                        detourTurns = DETOUR_LENGTH;
                    }
                }

                // The Rat King shares its location every turn, after moving, so that baby rats
                // always head for where it is now
                if (rc.getType() == UnitType.RAT_KING) {
                    rc.writeSharedArray(0, rc.getLocation().x);
                    rc.writeSharedArray(1, rc.getLocation().y);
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

    /**
     * If a cat is within the flee radius, steps to the tile farthest from the closest cat, or stays
     * put if every open tile is closer. Returns false if there is no cat nearby.
     */
    static boolean fleeFromCats(RobotController rc) throws GameActionException {
        RobotInfo[] nearby = rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL);
        int bestDist = closestCatDistance(nearby, rc.getLocation());
        if (bestDist == Integer.MAX_VALUE) {
            return false;
        }

        Direction best = null;
        for (Direction dir : directions) {
            int dist = closestCatDistance(nearby, rc.getLocation().add(dir));
            if (dist > bestDist && rc.canMove(dir)) {
                best = dir;
                bestDist = dist;
            }
        }
        if (best != null) {
            // Turn first, so that once the cat is gone the king keeps walking away from it
            if (best != rc.getDirection() && rc.canTurn(best)) {
                rc.turn(best);
            }
            rc.move(best);
        }
        return true;
    }

    /**
     * If the tile in front is dirt, digs it out (5 cheese), or waits if digging is on cooldown.
     * Some maps seal our Rat King in with dirt, so without this no rat ever reaches any cheese.
     * Returns false if there is no dirt ahead or we cannot afford to dig.
     */
    static boolean digAhead(RobotController rc) throws GameActionException {
        MapLocation ahead = rc.adjacentLocation(rc.getDirection());
        if (!rc.canSenseLocation(ahead) || !rc.senseMapInfo(ahead).isDirt()
                || rc.getAllCheese() < GameConstants.DIG_DIRT_CHEESE_COST) {
            return false;
        }
        if (rc.canRemoveDirt(ahead)) {
            rc.removeDirt(ahead);
        }
        return true;
    }

    /** Squared distance from loc to the closest cat in robots, or Integer.MAX_VALUE if there is none. */
    static int closestCatDistance(RobotInfo[] robots, MapLocation loc) {
        int closest = Integer.MAX_VALUE;
        for (RobotInfo robot : robots) {
            if (robot.getType() == UnitType.CAT) {
                closest = Math.min(closest, loc.distanceSquaredTo(robot.getLocation()));
            }
        }
        return closest;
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
