package mybot_v10;

import battlecode.common.*;

public class RobotPlayer {
    static final int CAT_ALERT = 1;
    static final int FED = 2;
    static final int RALLY = 4;
    static final int TUNNEL = 8;
    static final int PINNED = 16;
    static final int HUNGRY = 32;
    static final int DIG_RESERVE = 850;
    static final int REINFORCE_HEALTH = UnitType.RAT_KING.health - 3 * GameConstants.CAT_SCRATCH_DAMAGE;
    static MapLocation publishedHome;
    static MapLocation[] body;
    static int publishedFlags;
    // Reserve food for the king after the first wave. A single delivery cannot fund an upgrade.
    static final int OPENING_ROUNDS = 20;
    static final int RAID_LENGTH = 190;
    static final int OPENING_RESERVE = 1800;
    static final int CHEESE_RESERVE = 2300;
    static final int FED_CHEESE_RESERVE = 1500;
    static final int FED_CHECK_ROUND = 500;
    static final int MAX_RAT_COST = 120;
    // Extra cargo slows every action. Stop collecting on subsequent turns after a large pickup.
    static final int RETURN_LOAD = 14 * GameConstants.CHEESE_SPAWN_AMOUNT;
    static final int RECENT_ROUNDS = 200;
    // Rolling sum of positive changes in the global stock, net of any spending that turn.
    static int[] broughtHome;
    static int recentlyBroughtHome = 0; // the sum of broughtHome
    static int lastCheese = Integer.MAX_VALUE;
    // Below that reserve, still replace rats that cats kill until we have this many (multiple of 4).
    // With no rats no cheese comes in, so the pool never recovers and the Rat King starves.
    static final int MIN_RATS = 8;
    static final int MIN_RAT_COST = GameConstants.BUILD_ROBOT_BASE_COST
            + GameConstants.BUILD_ROBOT_COST_INCREASE * MIN_RATS / GameConstants.NUM_ROBOTS_FOR_COST_INCREASE;
    static final int KING_VISION = 5;
    static final int CAT_FLEE_RADIUS_SQUARED = KING_VISION * KING_VISION;

    /** How close to a cat a trap must be for the cat's next step to be able to set it off. */
    static final int TRAP_RADIUS_SQUARED = 2;
    /** Cats farther away than this are out of reach: we place at most sqrt(8) away, plus sqrt(2). */
    static final int TRAP_REACH_SQUARED = 18;
    static int lastTrapRound = Integer.MAX_VALUE;
    static MapLocation[] sites;
    static int watchUntil;
    static int randomState;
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
    static MapLocation lastCat = null; // lower left corner
    static int lastCatRound = 0;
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

    // Divide the opening wave between the three possible map symmetries.
    // Leave one round in four for couriers. After the opening, reverse that ratio.
    static MapLocation spawn, goal, sighting;
    static int route, searchUntil, sightingUntil, raidUntil;
    static int wallHeading = -1, wallStart, traceSteps, hand;
    static final int KING_SIGNAL = 0x4B1000;

    static void initRaid(RobotController rc) throws GameActionException {
        hand = (rc.getID() & 1) == 0 ? -1 : 1;
        trail = new Direction[rc.getMapHeight()][];
        int first = rc.getRoundNum();
        alertUntil = first;
        if ((rc.readSharedArray(2) & PINNED) != 0) return;
        if (first <= OPENING_ROUNDS ? (first & 3) == 0
                : first < 150 || first > 1620 || (first & 3) != 1 || rc.getGlobalCheese() < 1200) {
            return;
        }
        spawn = new MapLocation(rc.readSharedArray(3), rc.readSharedArray(4));
        route = (first >> 2) + (first & 3) - 1;
        raidUntil = first + RAID_LENGTH;
        nextGoal(rc, first);
    }

    static void nextGoal(RobotController rc, int now) {
        int x = rc.getMapWidth() - 1 - spawn.x, y = rc.getMapHeight() - 1 - spawn.y;
        int axis = route++ % 3;
        if (axis == 1 && Math.abs(x - spawn.x) >= 4) {
            y = spawn.y;
        } else if (axis == 2 && Math.abs(y - spawn.y) >= 4) {
            x = spawn.x;
        }
        goal = new MapLocation(x, y);
        MapLocation here = rc.getLocation();
        searchUntil = now + Math.max(Math.abs(here.x - x), Math.abs(here.y - y)) + 32;
        wallHeading = -1;
    }

    // Store the predecessor only on first entry. Following these edges cannot form a cycle.
    // Allocate a row only when this rat visits it.
    static Direction[][] trail;
    static MapLocation previous;
    static boolean retrace;

    static void remember(MapLocation me) {
        Direction[] row = trail[me.y];
        if (row == null) row = trail[me.y] = new Direction[GameConstants.MAP_MAX_WIDTH];
        if (row[me.x] == null) {
            row[me.x] = previous != null && me.isAdjacentTo(previous) ? me.directionTo(previous) : Direction.CENTER;
        }
        previous = me;
    }

    // Scouts skip map scans. A short-lived squeak helps nearby attackers
    // keep contact with a king that walked out of their 90 degree vision cone.
    static void raid(RobotController rc, int round) throws GameActionException {
        MapLocation me = rc.getLocation();
        if (me != previous) remember(me);
        RobotInfo[] enemies = rc.senseNearbyRobots();
        Team ally = rc.getTeam();
        MapLocation cat = null;
        MapLocation victim = null;
        for (RobotInfo enemy : enemies) {
            if (enemy.team == ally) continue;
            if (enemy.type == UnitType.CAT) {
                cat = enemy.location;
                continue;
            }
            if (enemy.type == UnitType.RAT_KING) {
                sighting = enemy.location;
                sightingUntil = round + 6;
                rc.squeak(KING_SIGNAL | sighting.x << 6 | sighting.y);
                // The first wave can commit to a detour together. Later scouts
                // keep the direct line open for foragers crossing the same bottleneck.
                boolean flank = raidUntil <= OPENING_ROUNDS + RAID_LENGTH
                        && enemy.health <= UnitType.RAT_KING.health / 3;
                pursueKing(rc, me, sighting, flank);
                return;
            }
            if (me.isAdjacentTo(enemy.location)) {
                victim = enemy.location;
            }
        }
        if (cat != null && rc.isActionReady()) {
            counterCat(rc, me, cat);
        }
        if (victim != null && rc.canAttack(victim)) {
            rc.attack(victim);
        }
        if (round > sightingUntil) {
            Message[] calls = rc.readSqueaks(-1);
            for (int i = calls.length - 1; i >= 0; i--) {
                int bits = calls[i].getBytes();
                if ((bits & ~4095) == KING_SIGNAL) {
                    sighting = new MapLocation((bits >> 6) & 63, bits & 63);
                    sightingUntil = calls[i].getRound() + 6;
                    break;
                }
            }
        }
        if (round <= sightingUntil) {
            wallHeading = -1;
            if (me.distanceSquaredTo(sighting) <= 8) {
                face(rc, me.directionTo(sighting));
                return;
            }
            advance(rc, me, sighting);
            return;
        }
        if (round >= searchUntil || me.distanceSquaredTo(goal) <= 4) {
            nextGoal(rc, round);
        }
        advance(rc, me, goal);
    }

    // A cat covers four squares. Try a trap in the direction of the cat
    // before it can pounce, otherwise bite an exposed part.
    static void counterCat(RobotController rc, MapLocation me, MapLocation cat) throws GameActionException {
        int d = catDistance(me, cat);
        if (d <= 8 && (rc.isCooperation() || rc.getBackstabbingTeam() != rc.getTeam())
                && rc.getGlobalCheese() > 400 && rc.getNumberCatTraps() < TrapType.CAT_TRAP.maxCount) {
            Direction dir = me.directionTo(cat);
            MapLocation site = me.add(dir);
            if (!rc.canPlaceCatTrap(site)) {
                site = me.add(dir.rotateLeft());
                if (!rc.canPlaceCatTrap(site)) {
                    site = me.add(dir.rotateRight());
                    if (!rc.canPlaceCatTrap(site)) {
                        if (d <= GameConstants.ATTACK_DISTANCE_SQUARED) bitePart(rc, UnitType.CAT, cat);
                        return;
                    }
                }
            }
            rc.placeCatTrap(site);
            return;
        }
        if (d <= GameConstants.ATTACK_DISTANCE_SQUARED) bitePart(rc, UnitType.CAT, cat);
    }

    // Both scouts and couriers follow a blocked edge until they can beat the original distance.
    // A border is a reason to reverse, not to trace all four sides of the map.
    static void advance(RobotController rc, MapLocation me, MapLocation target) throws GameActionException {
        if (!rc.isMovementReady()) return;
        Direction direct = me.directionTo(target);
        int dist = me.distanceSquaredTo(target);
        if (wallHeading >= 0) {
            if (dist < wallStart) wallHeading = -1;
            else if (++traceSteps > 56) {
                wallHeading = -1;
                hand = -hand;
            }
        }
        if (wallHeading < 0) {
            if (rc.canMove(direct)) {
                face(rc, direct);
                rc.move(direct);
                return;
            }
            face(rc, direct);
            MapLocation block = me.add(direct);
            if (rc.canSenseLocation(block)) {
                MapInfo tile = rc.senseMapInfo(block);
                if (tile.isDirt() && canFundDig(rc)) {
                    if (rc.canRemoveDirt(block)) {
                        rc.removeDirt(block);
                        if (rc.canMove(direct)) rc.move(direct);
                    }
                    return;
                }
                if (tile.isPassable()) {
                    // Another robot may move next turn. Try to slip past it first.
                    Direction left = direct.rotateLeft(), right = direct.rotateRight();
                    if (rc.canMove(left)) { rc.move(left); return; }
                    if (rc.canMove(right)) { rc.move(right); return; }
                }
            }
            wallHeading = direct.ordinal();
            wallStart = dist;
            traceSteps = 0;
        }
        boolean reversed = false;
        for (int n = 0; n < 8; n++) {
            int heading = (wallHeading + n * hand) & 7;
            Direction step = directions[heading];
            if (!rc.canMove(step)) {
                MapLocation next = me.add(step);
                if (!reversed && !rc.onTheMap(next)) {
                    reversed = true;
                    hand = -hand;
                    wallHeading = heading;
                    n = 0;
                    continue;
                }
                if (!rc.canRemoveDirt(next) || !canFundDig(rc)) continue;
                rc.removeDirt(next);
                if (!rc.canMove(step)) return;
            }
            wallHeading = (heading - 2 * hand) & 7;
            face(rc, step);
            rc.move(step);
            return;
        }
    }

    static boolean canFundDig(RobotController rc) {
        return rc.getRawCheese() >= GameConstants.DIG_DIRT_CHEESE_COST || rc.getGlobalCheese() > DIG_RESERVE;
    }

    // In a long match, turn a local group of seven rats into a second king.
    // The original king remains the delivery point. Only the new king acknowledges success.
    static final int RALLY_ROUND = 510;
    static final int ENDGAME = GameConstants.GAME_MAX_NUMBER_OF_ROUNDS - 90;
    static int rallyStart;
    static boolean hasGuard;
    static MapLocation rally;
    static int rallyAttempt;
    static boolean guard;

    static int upgradeReserve(int round) {
        return 2 * GameConstants.RAT_KING_CHEESE_CONSUMPTION * (GameConstants.GAME_MAX_NUMBER_OF_ROUNDS - round)
                + GameConstants.RAT_KING_UPGRADE_CHEESE_COST;
    }

    static void planRally(RobotController rc, MapLocation me, int round, int cheese) throws GameActionException {
        if (rally != null) {
            if (rc.readSharedArray(7) != 0) {
                hasGuard = true;
                rally = null;
            } else if (round - rallyStart >= 30) {
                rc.writeSharedArray(5, 0);
                rally = null;
            }
            return;
        }
        if (round - rallyStart < 50) return;
        if (round < ENDGAME) {
            // An early upgrade needs surplus beyond the two kings' upkeep.
            if (cheese < 2250 || recentlyBroughtHome < 6 * RECENT_ROUNDS
                    || rc.getCurrentRatCost() < 60 || round > 1160) return;
        } else if (cheese < upgradeReserve(round)) {
            return;
        }
        // Probe one site per turn. The outer corner of each 3x3 square is within vision.
        int index = rallyAttempt++ % 20;
        int axis = index & 3;
        int offset = index / 4;
        offset = (offset & 1) == 0 ? offset / 2 : -(offset + 1) / 2;
        int d = axis < 2 ? 3 : -3;
        MapLocation site = (axis & 1) == 0 ? me.translate(d, offset) : me.translate(offset, d);
        for (MapLocation loc : UnitType.RAT_KING.getAllTypeLocations(site)) {
            if (!rc.onTheMap(loc) || !rc.sensePassability(loc)) return;
        }
        rallyStart = round;
        rally = site;
        rc.writeSharedArray(5, site.x);
        rc.writeSharedArray(6, site.y);
    }

    static boolean joinRally(RobotController rc, MapLocation me) throws GameActionException {
        int x = rc.readSharedArray(5);
        if (x == 0) return false;
        MapLocation center = new MapLocation(x, rc.readSharedArray(6));
        if (me.equals(center)) {
            if (rc.canBecomeRatKing()) {
                rc.becomeRatKing();
                guard = true;
                rc.writeSharedArray(5, 0);
                rc.writeSharedArray(7, 1);
            }
            return true;
        }
        if (!rc.isMovementReady()) return true;
        Direction dir = me.directionTo(center);
        if (me.isAdjacentTo(center)) {
            if (rc.canMove(dir)) rc.move(dir);
            return true;
        }
        if (rc.canMove(dir)) {
            face(rc, dir);
            rc.move(dir);
        } else if (rc.canMove(dir.rotateLeft())) {
            rc.move(dir.rotateLeft());
        } else if (rc.canMove(dir.rotateRight())) {
            rc.move(dir.rotateRight());
        } else if (me.distanceSquaredTo(center) > 9) {
            return false;
        }
        return true;
    }

    static void guardHome(RobotController rc) throws GameActionException {
        if (!rc.isActionReady()) return;
        for (RobotInfo robot : rc.senseNearbyRobots(GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED)) {
            if (robot.team == rc.getTeam()) continue;
            if (robot.type == UnitType.BABY_RAT) {
                if (rc.canAttack(robot.location)) {
                    rc.attack(robot.location);
                    return;
                }
            } else if (bitePart(rc, robot.type, robot.location)) {
                return;
            }
        }
    }

    public static void run(RobotController rc) {
        randomState = rc.getID();
        boolean isKing = rc.getType() == UnitType.RAT_KING;
        if (isKing) {
            broughtHome = new int[RECENT_ROUNDS];
        } else {
            try {
                initRaid(rc);
            } catch (GameActionException e) {
                raidUntil = 0;
            }
        }
        while (true) {
            try {
                if (isKing) {
                    runKing(rc);
                } else if (guard) {
                    guardHome(rc);
                } else if (raidUntil == 0) {
                    runBaby(rc);
                } else {
                    int now = rc.getRoundNum();
                    if (now <= raidUntil) {
                        raid(rc, now);
                    } else {
                        raidUntil = 0;
                        clearRoute();
                        runBaby(rc);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    // A short scan is enough to collect every reachable tile in the forward cone.
    static MapLocation collectCheese(RobotController rc, MapLocation me, int now, int flags) throws GameActionException {
        // Widen the sweep every 16 turns, or every four when reserves run low.
        int load = rc.getRawCheese();
        if (load >= RETURN_LOAD) return null;
        if (load > 0 || (now & 3) != 1 || ((now & 15) != 1 && (flags & HUNGRY) == 0)) {
            // The 90 degree cone intersects the pickup disk in at most four tiles.
            Direction front = rc.getDirection();
            if (rc.canPickUpCheese(me)) rc.pickUpCheese(me);
            MapLocation tile = me.add(front);
            if (rc.canPickUpCheese(tile)) rc.pickUpCheese(tile);
            tile = me.add(front.rotateLeft());
            if (rc.canPickUpCheese(tile)) rc.pickUpCheese(tile);
            tile = me.add(front.rotateRight());
            if (rc.canPickUpCheese(tile)) rc.pickUpCheese(tile);
            return null;
        }
        MapInfo[] tiles = rc.senseNearbyMapInfos();
        MapLocation best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = tiles.length - 1; i >= 0; i--) {
            MapInfo tile = tiles[i];
            if (tile.getCheeseAmount() > 0) {
                MapLocation loc = tile.getMapLocation();
                int dist = me.distanceSquaredTo(loc);
                if (dist <= GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED && rc.canPickUpCheese(loc)) {
                    rc.pickUpCheese(loc);
                } else if (dist > 0 && dist < bestDist) {
                    best = loc;
                    bestDist = dist;
                }
            }
        }
        return best;
    }

    static int alertUntil;

    static void runBaby(RobotController rc) throws GameActionException {
        MapLocation me = rc.getLocation();
        if (me != previous) remember(me);
        int flags = rc.readSharedArray(2);
        if ((flags & (PINNED | RALLY)) != 0 && rc.getRawCheese() == 0) {
            if ((flags & PINNED) != 0) {
                MapLocation cat = new MapLocation(rc.readSharedArray(8), rc.readSharedArray(9));
                if (catDistance(me, cat) <= GameConstants.ATTACK_DISTANCE_SQUARED) {
                    face(rc, me.directionTo(cat));
                    if (rc.isActionReady()) bitePart(rc, UnitType.CAT, cat);
                    return;
                }
            }
            if ((flags & RALLY) != 0 && joinRally(rc, me)) return;
        }
        int now = rc.getRoundNum();
        MapLocation target = collectCheese(rc, me, now, flags);
        boolean delivering = rc.getRawCheese() > 0;
        MapLocation home = null;
        if (delivering || (flags & CAT_ALERT) != 0) {
            home = new MapLocation(rc.readSharedArray(0), rc.readSharedArray(1));
        }
        if (delivering && deliver(rc, me, home)) {
            clearRoute();
            makeWayForKing(rc, me, home);
            return;
        }

        // Scout, courier and close-combat turns always scan. Spread quiet forager scans over time.
        if (!delivering && target == null && (flags & CAT_ALERT) == 0
                && (now & 3) != 1 && now > alertUntil) {
            explore(rc, me, flags);
            return;
        }
        RobotInfo[] robots = rc.senseNearbyRobots();
        Team ally = rc.getTeam();
        RobotInfo enemy = null;
        MapLocation enemyKing = null;
        MapLocation cat = null;
        int enemyDist = Integer.MAX_VALUE;
        int kingDist = Integer.MAX_VALUE;
        int catDist = Integer.MAX_VALUE;
        int catCount = 0;
        for (int i = robots.length - 1; i >= 0; i--) {
            RobotInfo robot = robots[i];
            if (robot.team == ally) {
                continue;
            }
            MapLocation loc = robot.location;
            if (robot.type == UnitType.CAT) {
                catCount++;
                int dist = catDistance(me, loc);
                if (dist < catDist) {
                    catDist = dist;
                    cat = loc;
                }
            } else {
                int dist = me.distanceSquaredTo(loc);
                if (dist < enemyDist) {
                    enemyDist = dist;
                    enemy = robot;
                }
                if (robot.type == UnitType.RAT_KING && dist < kingDist) {
                    kingDist = dist;
                    enemyKing = loc;
                }
            }
        }

        if (enemy != null || cat != null) alertUntil = now + 3;
        if (cat != null) {
            lastCat = cat;
            lastCatRound = now;
        }
        if (delivering) {
            if (enemy != null) {
                lastEnemy = enemy.location;
                lastEnemySpace = enemy.type == UnitType.RAT_KING ? ENEMY_KING_SPACE : ENEMY_RAT_SPACE;
                lastEnemyRound = now;
            }
            goHome(rc, me, home, catCount > 1 ? robots : null);
            // Only inspect the nine body tiles if a bite is possible after the courier's move.
            if (enemyKing != null && rc.isActionReady() && rc.getLocation().distanceSquaredTo(enemyKing) <= 8) {
                bitePart(rc, UnitType.RAT_KING, enemyKing);
            }
            return;
        }

        wallHeading = -1;
        // An exposed king takes priority. Stay in contact and bite again as soon as possible.
        if (enemyKing != null) {
            pursueKing(rc, me, enemyKing, false);
            return;
        }
        if (rc.isActionReady()) {
            if (enemyDist <= GameConstants.ATTACK_DISTANCE_SQUARED && rc.canAttack(enemy.location)) {
                rc.attack(enemy.location);
            } else if (catDist <= 8) {
                counterCat(rc, me, cat);
            }
        }
        if ((flags & CAT_ALERT) != 0 && me.distanceSquaredTo(home) <= 8) {
            makeWayForKing(rc, me, home);
            return;
        }
        if (enemy != null && (target == null || enemyDist < me.distanceSquaredTo(target))) {
            target = enemy.location;
        }
        if (target == null && cat != null && rc.getGlobalCheese() >= 1150) {
            target = cat;
        }
        if (target == null) {
            explore(rc, me, flags);
        } else {
            face(rc, me.directionTo(target));
            if (rc.canMoveForward()) rc.moveForward();
            else turnRandomly(rc);
        }
    }

    // Trace a contour for a limited distance to visit narrow passages before crossing open ground.
    static int exploreSteps;

    static void explore(RobotController rc, MapLocation me, int flags) throws GameActionException {
        if (!rc.isMovementReady()) return;
        // When a lot of digging still has not led to contact, probe unseen passages toward midfield.
        if ((flags & TUNNEL) != 0 && (rc.getID() & 3) == 0 && tunnel(rc, me)) return;
        if (exploreSteps == 0) {
            if (rc.canMoveForward()) {
                rc.moveForward();
                return;
            }
            if (digAhead(rc)) return;
            exploreSteps = 12 + (rc.getID() & 31);
        }
        // The first three checks account for most steps along a wall.
        int front = rc.getDirection().ordinal();
        Direction d = directions[(front - 2 * hand) & 7];
        if (!rc.canMove(d)) {
            d = directions[(front - hand) & 7];
            if (!rc.canMove(d)) {
                d = directions[front & 7];
                if (!rc.canMove(d)) {
                    if (digAhead(rc)) return;
                    int offset = 1;
                    do {
                        if (offset > 5) return;
                        d = directions[(front + offset++ * hand) & 7];
                    } while (!rc.canMove(d));
                }
            }
        }
        face(rc, d);
        rc.move(d);
        if (--exploreSteps == 0) {
            hand = -hand;
            if ((flags & HUNGRY) != 0) turnRandomly(rc);
        }
    }

    static MapLocation midfield;

    static boolean tunnel(RobotController rc, MapLocation me) throws GameActionException {
        if (midfield == null) midfield = new MapLocation(rc.getMapWidth() / 2, rc.getMapHeight() / 2);
        int dir = me.directionTo(midfield).ordinal();
        for (int i = 0; i < 8; i++) {
            int side = (i & 1) == 0 ? i / 2 : -(i + 1) / 2;
            Direction step = directions[(dir + hand * side) & 7];
            MapLocation to = me.add(step);
            if (!rc.onTheMap(to) || (trail[to.y] != null && trail[to.y][to.x] != null)) continue;
            if (!rc.canMove(step)) {
                if (!rc.canSenseLocation(to) || !rc.senseMapInfo(to).isDirt()) continue;
                face(rc, step);
                if (!rc.canRemoveDirt(to)) return true;
                rc.removeDirt(to);
                if (!rc.canMove(step)) return true;
            }
            face(rc, step);
            rc.move(step);
            return true;
        }
        Direction back = trail[me.y][me.x];
        if (back == Direction.CENTER || !rc.canMove(back)) return false;
        face(rc, back);
        rc.move(back);
        return true;
    }

    // Clamp both coordinates to the 3x3 body. A location on its rim can be in range even
    // when its center is outside the attack radius, transfer radius or vision cone.
    static MapLocation nearestKingTile(MapLocation me, MapLocation center) {
        int x = Math.max(center.x - 1, Math.min(me.x, center.x + 1));
        int y = Math.max(center.y - 1, Math.min(me.y, center.y + 1));
        return new MapLocation(x, y);
    }

    static boolean bitePart(RobotController rc, UnitType type, MapLocation center) throws GameActionException {
        for (MapLocation part : type.getAllTypeLocations(center)) {
            if (rc.canAttack(part)) {
                rc.attack(part);
                return true;
            }
        }
        return false;
    }

    static void pursueKing(RobotController rc, MapLocation me, MapLocation center, boolean flank)
            throws GameActionException {
        MapLocation edge = nearestKingTile(me, center);
        Direction toward = me.directionTo(edge);
        if (!me.isAdjacentTo(edge) && rc.isMovementReady()) {
            Direction step = toward;
            if (!rc.canMove(step)) {
                if (rc.canMove(toward.rotateLeft())) {
                    step = toward.rotateLeft();
                } else if (rc.canMove(toward.rotateRight())) {
                    step = toward.rotateRight();
                } else {
                    // Hold the approach or dig for the next attacker. When a scout can
                    // finish a wounded king, continue around the obstacle instead.
                    if (!flank) {
                        face(rc, toward);
                        digAhead(rc);
                        return;
                    }
                    if (wallHeading < 0) {
                        int side = toward.dx * (center.y - me.y) - toward.dy * (center.x - me.x);
                        if (side != 0) hand = side > 0 ? -1 : 1;
                    }
                    advance(rc, me, edge);
                    return;
                }
            }
            face(rc, step);
            rc.move(step);
            me = rc.getLocation();
            edge = nearestKingTile(me, center);
        } else {
            face(rc, toward);
        }
        if (me.isAdjacentTo(edge) && rc.isActionReady()) {
            if (rc.canAttack(edge)) {
                if (raidUntil > 0 && rc.getGlobalCheese() > 500) {
                    rc.attack(edge, 10);
                } else {
                    rc.attack(edge);
                }
            } else {
                // A turn can be on cooldown while a different part is already visible.
                bitePart(rc, UnitType.RAT_KING, center);
            }
        }
    }

    static void face(RobotController rc, Direction dir) throws GameActionException {
        if (dir != rc.getDirection() && rc.canTurn(dir)) {
            rc.turn(dir);
        }
    }

    static void turnRandomly(RobotController rc) throws GameActionException {
        // Separate deterministic streams keep a wave from repeatedly making the same turn.
        randomState = randomState * 1664525 + 1013904223;
        Direction dir = directions[randomState >>> 29];
        if (rc.canTurn(dir)) rc.turn(dir);
    }

    static boolean deliver(RobotController rc, MapLocation me, MapLocation home) throws GameActionException {
        // A center three tiles away on each axis still puts the nearest corner at (2, 2).
        if (me.distanceSquaredTo(home) > 18 || !rc.isActionReady()) {
            return false;
        }
        MapLocation edge = nearestKingTile(me, home);
        if (me.distanceSquaredTo(edge) > GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) {
            return false;
        }
        int amount = rc.getRawCheese();
        if (!rc.canTransferCheese(edge, amount)) {
            face(rc, me.directionTo(edge));
            if (!rc.canTransferCheese(edge, amount)) {
                return false;
            }
        }
        rc.transferCheese(edge, amount);
        return true;
    }

    static void clearRoute() {
        wallHeading = -1;
        traceSteps = 0;
        retrace = false;
    }

    static void goHome(RobotController rc, MapLocation me, MapLocation home, RobotInfo[] multipleCats)
            throws GameActionException {
        if (!rc.isMovementReady()) return;
        if (avoidEnemies(rc, me, home, multipleCats)) {
            clearRoute();
        } else {
            Direction back = trail[me.y][me.x];
            if (back != Direction.CENTER && me.distanceSquaredTo(home) > 18
                    && (retrace || !rc.canMove(me.directionTo(home))) && rc.canMove(back)) {
                retrace = true;
                face(rc, back);
                rc.move(back);
            } else {
                retrace = false;
                advance(rc, me, home);
            }
        }
        MapLocation after = rc.getLocation();
        if (!me.equals(after) && deliver(rc, after, home)) clearRoute();
    }

    static void makeWayForKing(RobotController rc, MapLocation me, MapLocation home) throws GameActionException {
        if (!rc.isMovementReady()) {
            return;
        }
        Direction away = home.directionTo(me);
        face(rc, away);
        if (rc.canMove(away)) {
            rc.move(away);
        } else if (rc.canMove(away.rotateLeft())) {
            rc.move(away.rotateLeft());
        } else if (rc.canMove(away.rotateRight())) {
            rc.move(away.rotateRight());
        } else if (rc.canMove(away.rotateLeft().rotateLeft())) {
            rc.move(away.rotateLeft().rotateLeft());
        } else if (rc.canMove(away.rotateRight().rotateRight())) {
            rc.move(away.rotateRight().rotateRight());
        }
    }

    // The cat's reported position is the lower left corner of its 2x2 body.
    static int catDistance(MapLocation loc, MapLocation cat) {
        int dx = Math.max(cat.x - loc.x, loc.x - cat.x - 1);
        int dy = Math.max(cat.y - loc.y, loc.y - cat.y - 1);
        return dx * dx + dy * dy;
    }

    static boolean avoidEnemies(RobotController rc, MapLocation me, MapLocation home, RobotInfo[] multipleCats)
            throws GameActionException {
        int round = rc.getRoundNum();
        boolean catClose = lastCat != null && round - lastCatRound <= ENEMY_MEMORY
                && catDistance(me, lastCat) <= (CAT_SPACE + 1) * (CAT_SPACE + 1);
        boolean enemyClose = lastEnemy != null && round - lastEnemyRound <= ENEMY_MEMORY
                && me.distanceSquaredTo(lastEnemy) <= (lastEnemySpace + 1) * (lastEnemySpace + 1);
        if (!enemyClose && !catClose) {
            return false;
        }

        Direction best = null;
        double bestCost = Double.MAX_VALUE;
        for (Direction dir : directions) {
            if (!rc.canMove(dir)) {
                continue;
            }
            MapLocation next = me.add(dir);
            double cost = Math.sqrt(next.distanceSquaredTo(home));
            if (enemyClose) {
                cost += 3 * Math.max(0, lastEnemySpace - Math.sqrt(next.distanceSquaredTo(lastEnemy)));
            }
            if (catClose) {
                int dist = catDistance(next, lastCat);
                if (multipleCats != null) {
                    for (RobotInfo robot : multipleCats) {
                        if (robot.type == UnitType.CAT) {
                            dist = Math.min(dist, catDistance(next, robot.location));
                        }
                    }
                }
                cost += 4 * Math.max(0, CAT_SPACE - Math.sqrt(dist));
            }
            if (cost < bestCost) {
                best = dir;
                bestCost = cost;
            }
        }
        if (best == null) {
            return false;
        }
        face(rc, best);
        rc.move(best);
        return true;
    }

    static int reserve(int flags) {
        return (flags & FED) != 0 ? FED_CHEESE_RESERVE : CHEESE_RESERVE;
    }

    static void runKing(RobotController rc) throws GameActionException {
        MapLocation me = rc.getLocation();
        int round = rc.getRoundNum();
        // Sweep the whole body upon arrival, then revisit one tile per stationary turn.
        if (body == null) {
            body = rc.getAllPartLocations();
            for (MapLocation tile : body) {
                if (rc.canPickUpCheese(tile)) rc.pickUpCheese(tile);
            }
        } else {
            MapLocation tile = body[round % 9];
            if (rc.canPickUpCheese(tile)) rc.pickUpCheese(tile);
        }
        int cheese = rc.getGlobalCheese();
        if (round >= RALLY_ROUND && !hasGuard) {
            planRally(rc, me, round, cheese);
        }
        if (round == 1) {
            rc.writeSharedArray(3, me.x);
            rc.writeSharedArray(4, me.y);
        }
        // Stop searching for trap locations once the alliance rules disable them.
        if (lastTrapRound == Integer.MAX_VALUE && !rc.isCooperation()) {
            lastTrapRound = rc.getBackstabbingTeam() == rc.getTeam()
                    ? 0 : round + GameConstants.CAT_TRAP_ROUNDS_AFTER_BACKSTAB;
        }
        int gained = Math.max(0, cheese - lastCheese);
        lastCheese = cheese;
        int slot = round % RECENT_ROUNDS;
        recentlyBroughtHome += gained - broughtHome[slot];
        broughtHome[slot] = gained;
        int flags = round >= FED_CHECK_ROUND
                && recentlyBroughtHome >= GameConstants.RAT_KING_CHEESE_CONSUMPTION * RECENT_ROUNDS ? FED : 0;

        // Stagger the two team-filtered scans while safe. Once a threat is close, check every turn.
        boolean alert = round <= watchUntil;
        RobotInfo[] cats = alert || (round & 3) == 1
                ? rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL) : null;
        if (cats != null && cats.length != 0) {
            watchUntil = round + 4;
            flags |= CAT_ALERT;
            if (rc.getHealth() <= REINFORCE_HEALTH && catDistance(me, cats[0].location) <= 8) {
                flags |= PINNED;
                rc.writeSharedArray(8, cats[0].location.x);
                rc.writeSharedArray(9, cats[0].location.y);
            }
        }
        if (rally != null) flags |= RALLY;
        // On clear ground a wider sweep helps find new food. In tunnels, stick to known paths.
        if (cheese < DIG_RESERVE && (flags & FED) == 0 && rc.getDirt() == 0) flags |= HUNGRY;
        if ((flags & FED) != 0 && rc.isCooperation() && rc.getDirt() >= 80 && cheese > DIG_RESERVE)
            flags |= TUNNEL;
        if (rc.isActionReady()) {
            int budget = round <= OPENING_ROUNDS ? OPENING_RESERVE : reserve(flags);
            if (rally != null) {
                budget = round < ENDGAME ? 2100 : upgradeReserve(round);
            }
            if ((flags & PINNED) == 0 || (round & 3) != 0 || cheese < 500
                    || rc.getCurrentRatCost() >= MAX_RAT_COST || !reinforce(rc, me, cats[0].location)) {
                kingAction(rc, me, cats, budget, round, cheese);
            }
        }
        if (rc.isMovementReady() && rally == null) {
            if ((flags & CAT_ALERT) != 0) {
                fleeFromCats(rc, me, cats);
            } else if (cheese < 1550 && recentlyBroughtHome < 2 * RECENT_ROUNDS) {
                if (rc.canMoveForward()) rc.moveForward();
                else if ((flags & HUNGRY) != 0) {
                    Direction dir = rc.getDirection().rotateRight().rotateRight();
                    face(rc, rc.canMove(dir) ? dir : dir.opposite());
                } else turnRandomly(rc);
            }
        }
        // Only publish changes. Most turns require no shared-array writes.
        MapLocation after = rc.getLocation();
        if (after != publishedHome && !after.equals(publishedHome)) {
            if (publishedHome == null || after.x != publishedHome.x) rc.writeSharedArray(0, after.x);
            if (publishedHome == null || after.y != publishedHome.y) rc.writeSharedArray(1, after.y);
            if (!after.equals(me)) {
                body = null;
                sites = null;
            }
            publishedHome = after;
        }
        if (flags != publishedFlags) {
            rc.writeSharedArray(2, flags);
            publishedFlags = flags;
        }
    }

    // A stationary cat does not trigger new traps. Recruit adjacent defenders on its flanks.
    static boolean reinforce(RobotController rc, MapLocation me, MapLocation cat) throws GameActionException {
        if (sites == null) sites = rc.getAllLocationsWithinRadiusSquared(me, GameConstants.BUILD_ROBOT_RADIUS_SQUARED);
        for (MapLocation site : sites) {
            if (catDistance(site, cat) <= GameConstants.ATTACK_DISTANCE_SQUARED && rc.canBuildRat(site)) {
                rc.buildRat(site);
                return true;
            }
        }
        return false;
    }

    static void kingAction(RobotController rc, MapLocation me, RobotInfo[] cats, int reserve, int round, int cheese)
            throws GameActionException {
        if (round <= watchUntil || (round & 3) == 3) {
            RobotInfo[] enemies = rc.senseNearbyRobots(GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED,
                    rc.getTeam().opponent());
            if (enemies.length != 0) {
                watchUntil = round + 4;
                if (defend(rc, enemies)) return;
            }
        }
        if (cats != null && cats.length != 0) {
            if (round <= lastTrapRound && trapNearestCat(rc, me, cats)) return;
            for (RobotInfo cat : cats) {
                if (catDistance(me, cat.location) <= GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED
                        && bitePart(rc, UnitType.CAT, cat.location)) return;
            }
        }
        int ratCost = rc.getCurrentRatCost();
        int remaining = cheese - ratCost;
        if (remaining < 0 || (ratCost >= MIN_RAT_COST && remaining < reserve)
                || ratCost >= MAX_RAT_COST || (hasGuard && round >= ENDGAME)) return;
        if (sites == null) sites = rc.getAllLocationsWithinRadiusSquared(me, GameConstants.BUILD_ROBOT_RADIUS_SQUARED);
        for (MapLocation site : sites) {
            if (rc.canBuildRat(site)) {
                rc.buildRat(site);
                return;
            }
        }
        MapLocation dirt = null;
        for (MapLocation site : sites) {
            if (me.distanceSquaredTo(site) > 2) {
                if (rc.sensePassability(site)) return;
                if (dirt == null && rc.canRemoveDirt(site)) dirt = site;
            }
        }
        if (dirt != null) {
            rc.removeDirt(dirt);
        } else if (sites.length != 0) {
            // Only walls are permanent. Never cache temporary occupancy or diggable terrain.
            for (MapLocation site : sites) {
                if (me.distanceSquaredTo(site) > 2 && !rc.senseMapInfo(site).isWall()) return;
            }
            sites = new MapLocation[0];
        }
    }

    static boolean defend(RobotController rc, RobotInfo[] enemies) throws GameActionException {
        MapLocation victim = null;
        int lowestHealth = Integer.MAX_VALUE;
        for (RobotInfo enemy : enemies) {
            if (enemy.type == UnitType.RAT_KING) {
                if (bitePart(rc, UnitType.RAT_KING, enemy.location)) return true;
            } else if (enemy.health < lowestHealth && rc.canAttack(enemy.location)) {
                victim = enemy.location;
                lowestHealth = enemy.health;
            }
        }
        if (victim == null) return false;
        rc.attack(victim);
        return true;
    }

    static boolean trapNearestCat(RobotController rc, MapLocation me, RobotInfo[] cats) throws GameActionException {
        if (rc.getNumberCatTraps() >= TrapType.CAT_TRAP.maxCount
                || closestCatDistance(cats, me) > TRAP_REACH_SQUARED) {
            return false;
        }
        MapLocation best = null;
        int bestDist = TRAP_RADIUS_SQUARED + 1;
        // Trap and spawn radii coincide. Invalidate this list only on a king move.
        if (sites == null) sites = rc.getAllLocationsWithinRadiusSquared(me, GameConstants.RAT_KING_BUILD_DISTANCE_SQUARED);
        for (MapLocation loc : sites) {
            if (me.distanceSquaredTo(loc) <= 2) {
                continue;
            }
            int dist = closestCatDistance(cats, loc);
            if (dist < bestDist && rc.canPlaceCatTrap(loc)) {
                best = loc;
                bestDist = dist;
                if (dist == 1) {
                    break;
                }
            }
        }
        if (best == null) {
            return false;
        }
        rc.placeCatTrap(best);
        return true;
    }

    static int closestCatDistance(RobotInfo[] cats, MapLocation loc) {
        int closest = catDistance(loc, cats[0].location);
        for (int i = cats.length - 1; i > 0; i--) {
            closest = Math.min(closest, catDistance(loc, cats[i].location));
        }
        return closest;
    }

    // Prefer a larger clearance. If cornered, allow a sideways step.
    static void fleeFromCats(RobotController rc, MapLocation me, RobotInfo[] cats) throws GameActionException {
        int best = closestCatDistance(cats, me);
        if (best <= 8) best--; // slide along a wall if moving away is impossible
        Direction step = null;
        for (Direction dir : directions) {
            if (!rc.canMove(dir)) continue;
            int distance = closestCatDistance(cats, me.add(dir));
            if (distance > best) {
                best = distance;
                step = dir;
            }
        }
        if (step != null) {
            face(rc, step);
            rc.move(step);
        }
    }

    /**
     * If the tile in front is dirt, digs it out (5 cheese), or waits if digging is on cooldown.
     * Some maps seal our Rat King in with dirt, so without this no rat ever reaches any cheese.
     * Returns false if there is no dirt ahead or we cannot afford to dig.
     */
    static boolean digAhead(RobotController rc) throws GameActionException {
        MapLocation ahead = rc.adjacentLocation(rc.getDirection());
        if (!canFundDig(rc)) return false;
        if (rc.canRemoveDirt(ahead)) {
            rc.removeDirt(ahead);
            if (rc.canMoveForward()) rc.moveForward();
            return true;
        }
        return !rc.isActionReady() && rc.canSenseLocation(ahead) && rc.senseMapInfo(ahead).isDirt();
    }
}
