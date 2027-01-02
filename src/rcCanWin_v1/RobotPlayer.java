package rcCanWin_v1;

import battlecode.common.*;
import java.util.Random;

public class RobotPlayer {
    static int turnCount = 0;
    // Only build rats with cheese above this. We start with 2500 and the Rat King eats 2 per round,
    // so a low reserve spends its food on rats and it starves on maps with little cheese.
    static final int CHEESE_RESERVE = 2300;
    // Below that reserve, still replace rats that cats kill until we have this many (multiple of 4).
    // With no rats no cheese comes in, so the pool never recovers and the Rat King starves.
    static final int MIN_RATS = 8;
    // The Rat King backs away from cats within this squared distance (25 is as far as it can see)
    static final int CAT_FLEE_RADIUS_SQUARED = 25;

    /** How close to a cat a trap must be for the cat's next step to be able to set it off. */
    static final int TRAP_RADIUS_SQUARED = 2;
    static final int VIEW = 5; // the Rat King sees 5 tiles in every direction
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

                // Rat King drops a cat trap if a cat is close. This uses the same action as building,
                // so it comes first.
                if (rc.getType() == UnitType.RAT_KING) {
                    trapNearestCat(rc);
                }

                // 3. Rat King builds baby rats whenever paying for one still leaves the reserve,
                // or whenever we have fewer than MIN_RATS.
                // A rat costs 10 cheese, plus 10 more for every 4 baby rats we have alive, so the
                // current cost also tells us roughly how many are alive.
                int ratCost = rc.getCurrentRatCost();
                boolean fewRats = ratCost < GameConstants.BUILD_ROBOT_BASE_COST
                        + GameConstants.BUILD_ROBOT_COST_INCREASE * MIN_RATS / GameConstants.NUM_ROBOTS_FOR_COST_INCREASE;
                if (rc.getType() == UnitType.RAT_KING
                        && (fewRats || rc.getGlobalCheese() - ratCost >= CHEESE_RESERVE)) {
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
     * If a cat is within the flee radius, takes one step along the best escape route the Rat King can
     * see. Returns false if there is no cat nearby.
     */
    static boolean fleeFromCats(RobotController rc) throws GameActionException {
        RobotInfo[] nearby = rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL);
        int catDist = closestCatDistance(nearby, rc.getLocation());
        if (catDist == Integer.MAX_VALUE) {
            return false;
        }
        if (!rc.isMovementReady()) {
            return true;
        }

        // First look for a route that never gets closer to the cat. If there is none we are
        // cornered, and standing still means being scratched to death, so slip past the cat instead.
        boolean[][] open = openTilesAround(rc, nearby);
        Direction step = firstStepOfEscape(rc, nearby, open, catDist);
        if (step == null) {
            step = firstStepOfEscape(rc, nearby, open, 0);
        }
        // Check again: a long search can run into the next turn, when a rat may be in the way
        if (step != null && rc.canMove(step)) {
            // Turn first, so that once the cat is gone the king keeps walking away from it
            if (step != rc.getDirection() && rc.canTurn(step)) {
                rc.turn(step);
            }
            rc.move(step);
        }
        return true;
    }

    /**
     * Puts a cat trap (10 cheese, 100 damage, delays the cat's next step) right beside a chasing cat,
     * on the closest tile the Rat King can reach. We can only have 10 traps down at once, so it does
     * not spend them on cats that are still too far away to set one off.
     */
    static void trapNearestCat(RobotController rc) throws GameActionException {
        if (!rc.isActionReady()) {
            return;
        }
        RobotInfo[] nearby = rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL);
        if (closestCatDistance(nearby, rc.getLocation()) == Integer.MAX_VALUE) {
            return;
        }
        MapLocation best = null;
        int bestDist = TRAP_RADIUS_SQUARED + 1;
        for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(),
                GameConstants.RAT_KING_BUILD_DISTANCE_SQUARED)) {
            int dist = closestCatDistance(nearby, loc);
            if (dist < bestDist && rc.canPlaceCatTrap(loc)) {
                best = loc;
                bestDist = dist;
            }
        }
        if (best != null) {
            rc.placeCatTrap(best);
        }
    }

    /** Which tiles around the Rat King can be walked on. The king is at [VIEW][VIEW]. */
    static boolean[][] openTilesAround(RobotController rc, RobotInfo[] nearby) throws GameActionException {
        MapLocation me = rc.getLocation();
        boolean[][] open = new boolean[2 * VIEW + 1][2 * VIEW + 1];
        for (MapInfo tile : rc.senseNearbyMapInfos()) {
            MapLocation loc = tile.getMapLocation();
            open[loc.x - me.x + VIEW][loc.y - me.y + VIEW] = tile.isPassable();
        }
        for (RobotInfo robot : nearby) {
            for (MapLocation loc : robot.getType().getAllTypeLocations(robot.getLocation())) {
                int x = loc.x - me.x + VIEW;
                int y = loc.y - me.y + VIEW;
                if (x >= 0 && y >= 0 && x <= 2 * VIEW && y <= 2 * VIEW) {
                    open[x][y] = false;
                }
            }
        }
        return open;
    }

    /**
     * Breadth-first search over the places the 3x3 Rat King fits, using only places at least minDist
     * (squared) from every cat. Returns the first step toward the place farthest from the closest
     * cat, or null if nowhere we can reach is farther than where we are.
     */
    static Direction firstStepOfEscape(RobotController rc, RobotInfo[] cats, boolean[][] open, int minDist) {
        MapLocation me = rc.getLocation();
        int size = 2 * VIEW + 1;
        boolean[][] seen = new boolean[size][size];
        int[] queueX = new int[size * size];
        int[] queueY = new int[size * size];
        Direction[] firstStep = new Direction[size * size];
        int head = 0;
        int tail = 1;
        queueX[0] = VIEW;
        queueY[0] = VIEW;
        seen[VIEW][VIEW] = true;

        Direction best = null;
        int bestDist = closestCatDistance(cats, me);
        while (head < tail) {
            for (Direction dir : directions) {
                int x = queueX[head] + dir.dx;
                int y = queueY[head] + dir.dy;
                // The king covers one tile on every side, so stay one tile inside what we can see
                if (x < 1 || y < 1 || x >= size - 1 || y >= size - 1 || seen[x][y]) {
                    continue;
                }
                if (head == 0 && !rc.canMove(dir)) {
                    continue;
                }
                seen[x][y] = true;
                if (!(open[x][y] && open[x - 1][y] && open[x + 1][y] && open[x][y - 1] && open[x][y + 1]
                        && open[x - 1][y - 1] && open[x + 1][y - 1] && open[x - 1][y + 1] && open[x + 1][y + 1])) {
                    continue;
                }
                int dist = closestCatDistance(cats, me.translate(x - VIEW, y - VIEW));
                if (dist < minDist) {
                    continue;
                }
                firstStep[tail] = head == 0 ? dir : firstStep[head];
                queueX[tail] = x;
                queueY[tail] = y;
                if (dist > bestDist) {
                    best = firstStep[tail];
                    bestDist = dist;
                }
                tail++;
            }
            head++;
        }
        return best;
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
