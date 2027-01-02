package rcCanWin_v9;

import battlecode.common.*;
import java.util.Random;

public class RobotPlayer {
    static int turnCount = 0;
    // Only build rats with cheese above this. We start with 2500 and the Rat King eats 2 per round,
    // so a low reserve spends its food on rats and it starves on maps with little cheese.
    static final int CHEESE_RESERVE = 2300;
    // While our rats bring home at least as much as the Rat King eats, it does not need to live off
    // that reserve, so more of the cheese can go into rats and hunting. Only the last RECENT_ROUNDS
    // count: if deliveries dry up, the king has to start saving again. It cannot save much by then,
    // so this has to be enough to live on: with 1000 it still starved near the end of the game.
    static final int FED_CHEESE_RESERVE = 1500;
    // Too early on, a lucky start looks like a good income, and spending the reserve starves the king
    static final int FED_CHECK_ROUND = 500;
    static final int RECENT_ROUNDS = 200;
    // Only the Rat King keeps track of these three
    static final int[] broughtHome = new int[RECENT_ROUNDS]; // per round, reusing the oldest slot
    static int recentlyBroughtHome = 0; // the sum of broughtHome
    static int lastCheese = Integer.MAX_VALUE;
    // Below that reserve, still replace rats that cats kill until we have this many (multiple of 4).
    // With no rats no cheese comes in, so the pool never recovers and the Rat King starves.
    static final int MIN_RATS = 8;
    // The Rat King backs away from cats within this squared distance (25 is as far as it can see)
    static final int CAT_FLEE_RADIUS_SQUARED = 25;

    /** How close to a cat a trap must be for the cat's next step to be able to set it off. */
    static final int TRAP_RADIUS_SQUARED = 2;
    /** Cats farther away than this are out of reach: we place at most sqrt(8) away, plus sqrt(2). */
    static final int TRAP_REACH_SQUARED = 18;
    // How many steps ahead the Rat King plans its escape
    static final int ESCAPE_STEPS = 8;
    // Fewer places to go than this is a dead end. If only our own rats block the other ways, the Rat King
    // waits up to this many rounds for them to move instead of stepping into it: a cat can shut him in.
    static final int MIN_ROOM = 8;
    static final int MAX_WAIT = 8;
    static int waited = 0;
    // Walkable tiles the Rat King has seen so far. Tile (x, y) is bit x + 1 of open[y + 1], so there is
    // always an empty border around the map. Whole rows at a time are much cheaper than single tiles.
    static final long[] open = new long[GameConstants.MAP_MAX_HEIGHT + 2];
    static int detourTurns = 0; // turns left walking around an obstacle on the way to the Rat King
    static final int DETOUR_LENGTH = 5;
    // Loaded rats try to stay this many tiles away from enemy rats and the enemy Rat King
    static final int ENEMY_RAT_SPACE = 4;
    static final int ENEMY_KING_SPACE = 6;
    // Rats only see what is in front of them, so remember the closest enemy for this many rounds
    static final int ENEMY_MEMORY = 3;
    static MapLocation lastEnemy = null;
    static int lastEnemySpace = 0;
    static int lastEnemyRound = 0;
    // Loaded rats also stay this far from cats: a cat kills any rat it lands on, however healthy
    static final int CAT_SPACE = 5;
    static MapLocation lastCat = null; // the closest of the four tiles it covers
    static int lastCatRound = 0;
    // Walls this rat has seen, stored like open above
    static final long[] walls = new long[GameConstants.MAP_MAX_HEIGHT + 2];
    // A loaded rat that has not come closer to the Rat King for this many moves follows the wall instead
    static final int STUCK_MOVES = 8;
    // It gives up after this many moves, or it could circle a free-standing block forever
    static final int WALL_MOVE_LIMIT = 60;
    // Where it was closest to home since it picked up its cheese. This is a place and not a distance,
    // because the Rat King moves.
    static MapLocation closestAt = null;
    // The way that looks shorter can be the wrong one, so it turns around after this many moves
    static final int FIRST_WAY_MOVES = 10;
    static int stuckMoves = 0;
    static MapLocation followed = null; // the wall tile it is keeping beside it, or null if not following
    static int wallMoves = 0;
    static int blockedMoves = 0; // how long another robot has been in the way
    static boolean turnLeft = true; // which way around it goes
    static boolean turnedBack = false; // it is already trying the second way
    static boolean otherWay = false; // the last way it tried did not work out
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
                // 1. Pick up any adjacent cheese. The Rat King also remembers which tiles are walkable.
                boolean isKing = rc.getType() == UnitType.RAT_KING;
                for (MapInfo tile : rc.senseNearbyMapInfos()) {
                    if (isKing) {
                        MapLocation loc = tile.getMapLocation();
                        if (tile.isPassable()) {
                            open[loc.y + 1] |= 1L << (loc.x + 1);
                        } else {
                            open[loc.y + 1] &= ~(1L << (loc.x + 1));
                        }
                    } else if (tile.isWall()) {
                        MapLocation loc = tile.getMapLocation();
                        walls[loc.y + 1] |= 1L << (loc.x + 1);
                    }
                    if (tile.getCheeseAmount() > 0 && rc.canPickUpCheese(tile.getMapLocation())) {
                        rc.pickUpCheese(tile.getMapLocation());
                    }
                }

                // The Rat King works out how much cheese to keep and shares it with the rats
                if (isKing) {
                    int gained = Math.max(0, rc.getGlobalCheese() - lastCheese);
                    lastCheese = rc.getGlobalCheese();
                    int slot = rc.getRoundNum() % RECENT_ROUNDS;
                    recentlyBroughtHome += gained - broughtHome[slot];
                    broughtHome[slot] = gained;
                    boolean fed = rc.getRoundNum() >= FED_CHECK_ROUND
                            && recentlyBroughtHome >= GameConstants.RAT_KING_CHEESE_CONSUMPTION * RECENT_ROUNDS;
                    rc.writeSharedArray(3, fed ? 1 : 0);
                }
                int reserve = rc.readSharedArray(3) == 1 ? FED_CHEESE_RESERVE : CHEESE_RESERVE;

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

                // Bite any cat we can reach. Damage to cats is worth more points than cheese, and unlike
                // biting enemy rats it does not break the cooperation between the teams.
                biteCat(rc);

                // A Rat King shut in by dirt has nowhere to build a rat, so he digs an opening first
                if (rc.getType() == UnitType.RAT_KING && isShutIn(rc)) {
                    digOut(rc);
                }

                // 3. Rat King builds baby rats whenever paying for one still leaves the reserve,
                // or whenever we have fewer than MIN_RATS.
                // A rat costs 10 cheese, plus 10 more for every 4 baby rats we have alive, so the
                // current cost also tells us roughly how many are alive.
                int ratCost = rc.getCurrentRatCost();
                boolean fewRats = ratCost < GameConstants.BUILD_ROBOT_BASE_COST
                        + GameConstants.BUILD_ROBOT_COST_INCREASE * MIN_RATS / GameConstants.NUM_ROBOTS_FOR_COST_INCREASE;
                if (rc.getType() == UnitType.RAT_KING
                        && (fewRats || rc.getGlobalCheese() - ratCost >= reserve)) {
                    for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), 8)) {
                        if (rc.canBuildRat(loc)) {
                            rc.buildRat(loc);
                            break;
                        }
                    }
                }

                // 4. Baby rats carrying cheese head for our Rat King and hand it over.
                // Otherwise they turn toward the closest cheese or enemy they can sense, or maybe a cat.
                // The Rat King wanders as before, unless a cat is close: then it backs away.
                boolean delivering = rc.getType() == UnitType.BABY_RAT && rc.getRawCheese() > 0;
                MapLocation target = null;
                MapLocation king = null;
                if (delivering) {
                    king = new MapLocation(rc.readSharedArray(0), rc.readSharedArray(1));
                    boolean inRange = rc.getLocation().distanceSquaredTo(king)
                            <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED;
                    if (inRange || detourTurns == 0) {
                        target = king;
                    } else {
                        detourTurns--;
                    }
                } else if (rc.getType() == UnitType.BABY_RAT) {
                    target = findTarget(rc, reserve);
                }

                // Loaded rats go around enemies and cats: dying costs us the rat and the cheese
                boolean avoiding = delivering && avoidEnemies(rc, target);

                // They also need a way around when a wall is between them and the king
                boolean following = false;
                if (!delivering) {
                    closestAt = null;
                    followed = null;
                    otherWay = false;
                } else if (!avoiding) {
                    following = followWall(rc, king);
                }

                if (target != null && !avoiding && !following) {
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
                if (avoiding || following) {
                    // Already moved, or waiting to move, around an enemy or along a wall
                } else if (rc.getType() == UnitType.BABY_RAT && makeWayForKing(rc)) {
                    // The Rat King needs the space around it to escape
                } else if (rc.getType() == UnitType.RAT_KING && fleeFromCats(rc)) {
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
                    RobotInfo[] nearby = rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL);
                    boolean catClose = closestCatDistance(nearby, rc.getLocation()) != Integer.MAX_VALUE;
                    rc.writeSharedArray(2, catClose ? 1 : 0);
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
     * If a cat is within the flee radius, takes one step along the best escape route through the tiles
     * the Rat King has seen. Returns false if there is no cat nearby.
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
        long[] fits = placesKingFits(nearby, rc.getLocation());
        Direction step = firstStepOfEscape(rc, nearby, fits, catDist);
        if (step == null) {
            step = firstStepOfEscape(rc, nearby, fits, 0);
        }
        if (step != null && waited < MAX_WAIT && isDeadEnd(fits, rc.getLocation(), step)
                && ratsBlockTheWay(rc, fits)) {
            waited++;
            return true;
        }
        waited = 0;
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
     * While a cat is close to the Rat King, rats standing right next to it step away, because it cannot
     * move through them. Returns false if we are not in the way.
     */
    static boolean makeWayForKing(RobotController rc) throws GameActionException {
        MapLocation king = new MapLocation(rc.readSharedArray(0), rc.readSharedArray(1));
        MapLocation me = rc.getLocation();
        if (rc.readSharedArray(2) == 0 || me.distanceSquaredTo(king) > 8) {
            return false;
        }
        Direction away = king.directionTo(me);
        for (Direction dir : new Direction[] {away, away.rotateLeft(), away.rotateRight()}) {
            if (rc.canMove(dir)) {
                rc.move(dir);
                break;
            }
        }
        return true;
    }

    /**
     * Steps toward home (the Rat King) while keeping away from enemies and cats. Every tile one of them is
     * too close counts like three extra tiles of walking. Returns false if none of them is near our way.
     */
    static boolean avoidEnemies(RobotController rc, MapLocation home) throws GameActionException {
        MapLocation me = rc.getLocation();
        RobotInfo[] enemies = rc.senseNearbyRobots(-1, rc.getTeam().opponent());
        int closest = Integer.MAX_VALUE;
        for (RobotInfo enemy : enemies) {
            int dist = me.distanceSquaredTo(enemy.getLocation());
            if (dist < closest) {
                closest = dist;
                lastEnemy = enemy.getLocation();
                lastEnemySpace = enemy.getType() == UnitType.RAT_KING ? ENEMY_KING_SPACE : ENEMY_RAT_SPACE;
                lastEnemyRound = rc.getRoundNum();
            }
        }
        closest = Integer.MAX_VALUE;
        for (RobotInfo robot : rc.senseNearbyRobots(-1, Team.NEUTRAL)) {
            if (robot.getType() == UnitType.CAT) {
                for (MapLocation loc : robot.getType().getAllTypeLocations(robot.getLocation())) {
                    int dist = me.distanceSquaredTo(loc);
                    if (dist < closest) {
                        closest = dist;
                        lastCat = loc;
                        lastCatRound = rc.getRoundNum();
                    }
                }
            }
        }
        if (home == null || me.distanceSquaredTo(home) <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) {
            return false;
        }
        boolean enemyClose = lastEnemy != null && rc.getRoundNum() - lastEnemyRound <= ENEMY_MEMORY
                && tooClose(me, lastEnemy, lastEnemySpace + 1) >= 0;
        boolean catClose = lastCat != null && rc.getRoundNum() - lastCatRound <= ENEMY_MEMORY
                && tooClose(me, lastCat, CAT_SPACE + 1) >= 0;
        if (!enemyClose && !catClose) {
            return false;
        }
        if (!rc.isMovementReady()) {
            return true;
        }
        Direction best = null;
        double bestCost = Double.MAX_VALUE;
        for (Direction dir : directions) {
            if (rc.canMove(dir)) {
                MapLocation next = me.add(dir);
                double cost = Math.sqrt(next.distanceSquaredTo(home));
                if (enemyClose) {
                    cost += 3 * Math.max(0, tooClose(next, lastEnemy, lastEnemySpace));
                }
                if (catClose) {
                    cost += 3 * Math.max(0, tooClose(next, lastCat, CAT_SPACE));
                }
                if (cost < bestCost) {
                    best = dir;
                    bestCost = cost;
                }
            }
        }
        if (best == null) {
            return false;
        }
        if (best != rc.getDirection() && rc.canTurn(best)) {
            rc.turn(best); // walking forward is faster than sideways
        }
        rc.move(best);
        return true;
    }

    /**
     * Follows the wall between a stuck loaded rat and home, until it is closer to home than the place where
     * it got stuck. Returns false if the rat should walk straight home as usual.
     */
    static boolean followWall(RobotController rc, MapLocation home) throws GameActionException {
        MapLocation me = rc.getLocation();
        int dist = me.distanceSquaredTo(home);
        if (closestAt == null || dist < closestAt.distanceSquaredTo(home)
                || dist <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) {
            closestAt = me;
            stuckMoves = 0;
            followed = null;
            return false;
        }
        if (rc.readSharedArray(2) == 1 && dist <= CAT_FLEE_RADIUS_SQUARED) {
            return false; // a cat is after the Rat King, so making way for him comes first
        }
        if (!rc.isMovementReady()) {
            return followed != null;
        }
        stuckMoves++;
        if (followed == null) {
            MapLocation ahead = me.add(me.directionTo(home));
            if (stuckMoves < STUCK_MOVES || !isWall(ahead)) {
                return false;
            }
            followed = ahead;
            wallMoves = 0;
            blockedMoves = 0;
            turnedBack = false;
            if (otherWay) {
                turnLeft = !turnLeft;
                otherWay = false;
            } else {
                // Start the way that leads closer to home
                Direction left = me.directionTo(ahead);
                Direction right = left;
                for (int i = 0; i < 7 && isWall(me.add(left)); i++) {
                    left = left.rotateLeft();
                }
                for (int i = 0; i < 7 && isWall(me.add(right)); i++) {
                    right = right.rotateRight();
                }
                turnLeft = me.add(left).distanceSquaredTo(home) <= me.add(right).distanceSquaredTo(home);
            }
        }
        if (me.distanceSquaredTo(followed) > 2 || me.equals(followed)) {
            // It had to step away from the wall, so walk back to it first. The tile it was following can
            // also have been another robot in the way, and then it may now be standing there itself.
            followed = null;
            return false;
        }
        wallMoves++;
        if (wallMoves > WALL_MOVE_LIMIT) {
            return giveUpWall();
        }
        if (wallMoves > FIRST_WAY_MOVES && !turnedBack) {
            turnedBack = true;
            turnLeft = !turnLeft;
        }

        // Starting from the wall, turn until a tile is free. Dirt counts as free because we can dig it.
        Direction dir = me.directionTo(followed);
        MapLocation wall = followed;
        for (int i = 0; i < 8; i++) {
            MapLocation next = me.add(dir);
            if (!rc.onTheMap(next)) {
                // Going around the whole map takes too long, so try the other way once
                if (turnedBack) {
                    return giveUpWall();
                }
                turnedBack = true;
                turnLeft = !turnLeft;
                return true;
            }
            boolean waitedLongEnough = blockedMoves >= 3 && rc.canSenseLocation(next)
                    && rc.senseRobotAtLocation(next) != null;
            if (!isWall(next) && !waitedLongEnough) {
                break;
            }
            wall = next;
            dir = turnLeft ? dir.rotateLeft() : dir.rotateRight();
        }
        if (dir != rc.getDirection() && rc.canTurn(dir)) {
            rc.turn(dir);
        }
        if (rc.canMove(dir)) {
            rc.move(dir);
            followed = wall;
            blockedMoves = 0;
        } else if (rc.getDirection() != dir || !digAhead(rc)) {
            blockedMoves++;
        }
        return true;
    }

    /** Stops following the wall. The rat walks the old way for a while, then tries the other way around. */
    static boolean giveUpWall() {
        followed = null;
        stuckMoves = -WALL_MOVE_LIMIT / 2;
        otherWay = true;
        return false;
    }

    /** True if this rat has seen a wall at loc. */
    static boolean isWall(MapLocation loc) {
        return (walls[loc.y + 1] >> (loc.x + 1) & 1) != 0;
    }

    /** How many tiles loc is inside the given space around a danger. Negative means it is outside. */
    static double tooClose(MapLocation loc, MapLocation danger, int space) {
        return space - Math.sqrt(loc.distanceSquaredTo(danger));
    }

    /** True if a step this way leads to a place with no way out except back through where we are now. */
    static boolean isDeadEnd(long[] fits, MapLocation me, Direction step) {
        int middle = me.y + 1;
        long here = 1L << (me.x + 1);
        long[] now = new long[fits.length];
        now[middle + step.dy] = 1L << (me.x + 1 + step.dx);
        int places = 1;
        for (int steps = 1; steps < ESCAPE_STEPS; steps++) {
            long[] before = now;
            now = new long[fits.length];
            int count = 0;
            int top = Math.min(fits.length - 2, middle + 1 + steps);
            for (int y = Math.max(1, middle - 1 - steps); y <= top; y++) {
                long row = before[y - 1] | before[y] | before[y + 1];
                row = (row | (row << 1) | (row >> 1)) & fits[y];
                now[y] = y == middle ? row & ~here : row;
                count += Long.bitCount(now[y]);
            }
            if (count >= MIN_ROOM) {
                return false;
            }
            if (count == places) {
                return true;
            }
            places = count;
        }
        return true;
    }

    /** True if the Rat King would fit somewhere next to him, but another robot is in the way. */
    static boolean ratsBlockTheWay(RobotController rc, long[] fits) {
        MapLocation me = rc.getLocation();
        for (Direction dir : directions) {
            if ((fits[me.y + 1 + dir.dy] >> (me.x + 1 + dir.dx) & 1) != 0 && !rc.canMove(dir)) {
                return true;
            }
        }
        return false;
    }

    /** Bites a cat if one is in reach. A cat covers four tiles and any of them will do. */
    static void biteCat(RobotController rc) throws GameActionException {
        if (!rc.isActionReady()) {
            return;
        }
        for (RobotInfo robot : rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL)) {
            if (robot.getType() == UnitType.CAT) {
                for (MapLocation loc : robot.getType().getAllTypeLocations(robot.getLocation())) {
                    if (rc.canAttack(loc)) {
                        rc.attack(loc);
                        return;
                    }
                }
            }
        }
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
        if (closestCatDistance(nearby, rc.getLocation()) > TRAP_REACH_SQUARED) {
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

    /** Centres where the 3x3 Rat King fits, near enough to matter, in the same layout as open. */
    static long[] placesKingFits(RobotInfo[] nearby, MapLocation me) {
        int from = Math.max(1, me.y + 1 - ESCAPE_STEPS);
        int to = Math.min(open.length - 2, me.y + 1 + ESCAPE_STEPS);
        long[] wide = new long[open.length]; // tiles with an open tile on both sides
        for (int y = from - 1; y <= to + 1; y++) {
            long row = open[y];
            for (RobotInfo robot : nearby) {
                // A cat covers its own tile and the ones to the right, above, and diagonally between
                int dy = y - 1 - robot.getLocation().y;
                if (robot.getType() == UnitType.CAT && (dy == 0 || dy == 1)) {
                    row &= ~(3L << (robot.getLocation().x + 1));
                }
            }
            wide[y] = row & (row << 1) & (row >> 1);
        }
        long[] fits = new long[open.length];
        for (int y = from; y <= to; y++) {
            fits[y] = wide[y - 1] & wide[y] & wide[y + 1];
        }
        return fits;
    }

    /** The part of one row that is at least minDist (squared) from every cat. */
    static long farFromCats(RobotInfo[] cats, int y, int minDist) {
        long far = -1L;
        for (RobotInfo robot : cats) {
            MapLocation cat = robot.getLocation();
            int dy = y - 1 - cat.y;
            int missing = minDist - dy * dy;
            if (missing > 0) {
                int dx = (int) Math.ceil(Math.sqrt(missing)); // closer than this is too close
                int low = Math.max(0, cat.x + 1 - dx + 1);
                int high = Math.min(63, cat.x + 1 + dx - 1);
                far &= ~((-1L << low) & (-1L >>> (63 - high)));
            }
        }
        return far;
    }

    /**
     * Finds the place farthest from the closest cat that the Rat King can walk to within ESCAPE_STEPS,
     * using only places at least minDist (squared) from every cat. Returns the first step toward it,
     * or null if nowhere we can reach is farther than where we are.
     */
    static Direction firstStepOfEscape(RobotController rc, RobotInfo[] cats, long[] fits, int minDist) {
        MapLocation me = rc.getLocation();
        int from = Math.max(1, me.y + 1 - ESCAPE_STEPS);
        int to = Math.min(open.length - 2, me.y + 1 + ESCAPE_STEPS);
        long[] allowed = new long[open.length];
        for (int y = from; y <= to; y++) {
            allowed[y] = minDist == 0 || fits[y] == 0 ? fits[y] : fits[y] & farFromCats(cats, y, minDist);
        }

        // reached[n] holds every place we can be after at most n steps
        long[][] reached = new long[ESCAPE_STEPS + 1][];
        long[] now = new long[open.length];
        for (Direction dir : directions) {
            if (rc.canMove(dir)) {
                now[me.y + 1 + dir.dy] |= 1L << (me.x + 1 + dir.dx);
            }
        }
        for (int y = me.y; y <= me.y + 2; y++) {
            now[y] &= allowed[y];
        }
        reached[1] = now;
        int steps = 1;
        while (steps < ESCAPE_STEPS) {
            long[] before = reached[steps];
            now = new long[open.length];
            boolean grew = false;
            int top = Math.min(to, me.y + 2 + steps);
            for (int y = Math.max(from, me.y - steps); y <= top; y++) {
                long row = before[y - 1] | before[y] | before[y + 1];
                now[y] = (row | (row << 1) | (row >> 1)) & allowed[y];
                grew |= now[y] != before[y];
            }
            if (!grew) {
                break;
            }
            steps++;
            reached[steps] = now;
        }

        // The farthest place in each row is nearly always one of its two ends, so only check those
        long[] all = reached[steps];
        int bestDist = closestCatDistance(cats, me);
        int x = 0;
        int y = 0;
        int bottom = Math.max(from, me.y + 1 - steps);
        for (int row = Math.min(to, me.y + 1 + steps); row >= bottom; row--) {
            if (all[row] != 0) {
                int left = Long.numberOfTrailingZeros(all[row]);
                int right = 63 - Long.numberOfLeadingZeros(all[row]);
                int dist = closestCatDistance(cats, new MapLocation(left - 1, row - 1));
                if (dist > bestDist) {
                    bestDist = dist;
                    x = left;
                    y = row;
                }
                dist = closestCatDistance(cats, new MapLocation(right - 1, row - 1));
                if (dist > bestDist) {
                    bestDist = dist;
                    x = right;
                    y = row;
                }
            }
        }
        if (x == 0) {
            return null;
        }

        // Walk back from that place to find out which first step leads there
        while (steps > 1) {
            steps--;
            long[] before = reached[steps];
            if ((before[y] >> x & 1) != 0) {
                continue; // we can already be here one step earlier
            }
            long around = 7L << (x - 1);
            int fromY = (before[y] & around) != 0 ? y : (before[y - 1] & around) != 0 ? y - 1 : y + 1;
            x = Long.numberOfTrailingZeros(before[fromY] & around);
            y = fromY;
        }
        return me.directionTo(new MapLocation(x - 1, y - 1));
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

    /** Squared distance from loc to the closest of these cats, or Integer.MAX_VALUE if there is none. */
    static int closestCatDistance(RobotInfo[] cats, MapLocation loc) {
        int closest = Integer.MAX_VALUE;
        for (RobotInfo robot : cats) {
            int dist = loc.distanceSquaredTo(robot.getLocation());
            if (dist < closest) {
                closest = dist;
            }
        }
        return closest;
    }

    /** Returns the closest cheese or enemy rat this robot can sense, else maybe a cat, else null. */
    static MapLocation findTarget(RobotController rc, int reserve) throws GameActionException {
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
        // With nothing better to do, go and bite a cat, but only while the king is at its reserve.
        // Hunters often die, and below the reserve the king needs every rat to bring cheese home.
        if (best == null && rc.getGlobalCheese() >= reserve) {
            for (RobotInfo robot : rc.senseNearbyRobots(-1, Team.NEUTRAL)) {
                if (robot.getType() == UnitType.CAT) {
                    best = robot.getLocation();
                }
            }
        }
        return best;
    }

    /**
     * True when every tile a Rat King could build on is a wall, dirt or off the map. Tiles that are only
     * taken by a rat or a cat count as open, because they free up again.
     */
    static boolean isShutIn(RobotController rc) throws GameActionException {
        MapLocation here = rc.getLocation();
        for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(here, GameConstants.BUILD_ROBOT_RADIUS_SQUARED)) {
            // The 9 tiles within distance squared 2 are the Rat King himself
            if (here.distanceSquaredTo(loc) > 2 && rc.sensePassability(loc)) {
                return false;
            }
        }
        return true;
    }

    /** Digs out one dirt tile next to the Rat King, which gives him a place to build. */
    static void digOut(RobotController rc) throws GameActionException {
        for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), GameConstants.BUILD_ROBOT_RADIUS_SQUARED)) {
            if (rc.canRemoveDirt(loc)) {
                rc.removeDirt(loc);
                return;
            }
        }
    }
}
