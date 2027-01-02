package skeleton.skeleton_03;

import battlecode.common.*;

/** Our base: builds rats, tells them what the team needs, and stays alive. */
public class King extends Robot {
    // Keep at least this much cheese when building. The king eats from the same pile.
    public static final int OPENING_RESERVE = 1500;
    /** While enemies are in sight in the first rounds. Most games are decided by which king dies first. */
    public static final int DEFENSE_RESERVE = 800;
    public static final int RACE_ROUNDS = 300;
    public static final int CHEESE_RESERVE = 2300;
    public static final int FED_CHEESE_RESERVE = 1500;
    public static final int MAX_RAT_COST = 120;
    /**
     * Below the reserve, still replace rats that cats kill until we have this many (multiple of 4). With no
     * rats no cheese comes in, so the pool never recovers and the king starves.
     */
    public static final int MIN_RATS = 8;
    static final int MIN_RAT_COST = GameConstants.BUILD_ROBOT_BASE_COST
            + GameConstants.BUILD_ROBOT_COST_INCREASE * MIN_RATS / GameConstants.NUM_ROBOTS_FOR_COST_INCREASE;
    /** Below this health a cat has us pinned: rats should bite it, and later we dig ourselves out. */
    public static final int REINFORCE_HEALTH = UnitType.RAT_KING.health - 3 * GameConstants.CAT_SCRATCH_DAMAGE;
    public static final int ESCAPE_HEALTH = UnitType.RAT_KING.health - 6 * GameConstants.CAT_SCRATCH_DAMAGE;
    public static final int CAT_FLEE_RADIUS_SQUARED = 25;
    /** How close to a cat a trap must be for the cat's next step to be able to set it off. */
    public static final int TRAP_RADIUS_SQUARED = 2;
    /** Cats farther away than this are out of reach: we place at most sqrt(8) away, plus sqrt(2). */
    public static final int TRAP_REACH_SQUARED = 18;
    // In a long match, seven rats turn into a second king
    public static final int RALLY_ROUND = 510;
    public static final int RALLY_RESERVE = 2250;
    public static final int ENDGAME = GameConstants.GAME_MAX_NUMBER_OF_ROUNDS - 90;

    protected final Supply supply;
    private MapLocation[] body; // the tiles we stand on, or null after a step
    protected MapLocation[] sites; // where we can build, or null after a step
    private int watchUntil; // look for enemies and cats every round until then
    private int lastTrapRound = Integer.MAX_VALUE;
    protected MapLocation rally; // where the second king should be formed, or null
    private int rallyStart;
    private int rallyAttempt;
    protected boolean hasSecondKing;

    public King(RobotController rc) throws GameActionException {
        super(rc);
        MapLocation me = rc.getLocation();
        supply = new Supply(rc, Scout.hasDistantFlank(Math.abs(rc.getMapWidth() - 1 - 2 * me.x),
                Math.abs(rc.getMapHeight() - 1 - 2 * me.y)));
        // Scouts need this even if we move on our first turn
        comms.shareSpawn(me);
    }

    @Override
    public void act() throws GameActionException {
        MapLocation me = rc.getLocation();
        int round = rc.getRoundNum();
        pickUpCheese(round);
        int cheese = rc.getGlobalCheese();
        if (round >= RALLY_ROUND && !hasSecondKing
                && (rally != null || cheese >= RALLY_RESERVE || round >= ENDGAME)) {
            planRally(me, round, cheese);
        }
        // The rules turn cat traps off some time after a team betrays the other
        if (lastTrapRound == Integer.MAX_VALUE && !rc.isCooperation()) {
            lastTrapRound = rc.getBackstabbingTeam() == rc.getTeam()
                    ? 0 : round + GameConstants.CAT_TRAP_ROUNDS_AFTER_BACKSTAB;
        }
        supply.update(round, cheese);
        RobotInfo[] cats = lookForCats(round);
        int flags = supply.flags(round, cheese) | catFlags(me, cats) | (rally != null ? Comms.RALLY : 0);

        if (rc.isActionReady()) {
            boolean pinned = (flags & Comms.PINNED) != 0;
            if (!pinned || !breakPin(me, cats[0].location, round, cheese)) {
                fightOrBuild(me, cats, reserve(round, flags), round, cheese);
            }
        }
        if (rc.isMovementReady() && rally == null) {
            if (cats != null) {
                flee(me, cats);
            } else if (cheese < 1550 && supply.recentlyBroughtHome < Supply.UPKEEP) {
                wander((flags & Comms.HUNGRY) != 0);
            }
        }

        MapLocation after = rc.getLocation();
        if (!after.equals(me)) {
            body = null;
            sites = null;
        }
        comms.shareHome(after);
        comms.shareFlags(flags);
    }

    /** Checks all our tiles after a step, and one tile per round while we stand still. */
    private void pickUpCheese(int round) throws GameActionException {
        if (body != null) {
            pickUp(body[round % 9]);
            return;
        }
        body = rc.getAllPartLocations();
        for (MapLocation tile : body) {
            pickUp(tile);
        }
    }

    private void pickUp(MapLocation tile) throws GameActionException {
        if (rc.canPickUpCheese(tile)) {
            rc.pickUpCheese(tile);
        }
    }

    /** Returns null if there are none, or if we did not look because nobody was here lately. */
    private RobotInfo[] lookForCats(int round) throws GameActionException {
        if (round > watchUntil && (round & 3) != 1) {
            return null;
        }
        RobotInfo[] cats = rc.senseNearbyRobots(CAT_FLEE_RADIUS_SQUARED, Team.NEUTRAL);
        if (cats.length == 0) {
            return null;
        }
        watchUntil = round + 4;
        return cats;
    }

    private int catFlags(MapLocation me, RobotInfo[] cats) throws GameActionException {
        if (cats == null) {
            return 0;
        }
        MapLocation cat = cats[0].location;
        if (rc.getHealth() > REINFORCE_HEALTH || Combat.catDistance(me, cat) > Combat.CAT_REACH_SQUARED) {
            return Comms.CAT_ALERT;
        }
        comms.sharePinningCat(cat);
        return Comms.CAT_ALERT | Comms.PINNED;
    }

    /** How much cheese to keep when we build rats. */
    protected int reserve(int round, int flags) throws GameActionException {
        if (rally != null) {
            return round < ENDGAME ? 2100 : upgradeReserve(round);
        }
        if (round < RACE_ROUNDS && rc.senseNearbyRobots(-1, rc.getTeam().opponent()).length > 0) {
            return DEFENSE_RESERVE;
        }
        if (round <= Scout.OPENING_ROUNDS) {
            return OPENING_RESERVE;
        }
        return (flags & Comms.FED) != 0 ? FED_CHEESE_RESERVE : CHEESE_RESERVE;
    }

    void fightOrBuild(MapLocation me, RobotInfo[] cats, int reserve, int round, int cheese)
            throws GameActionException {
        if (round <= watchUntil || (round & 3) == 3) {
            RobotInfo[] enemies = rc.senseNearbyRobots(GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED,
                    rc.getTeam().opponent());
            if (enemies.length != 0) {
                watchUntil = round + 4;
                if (defend(enemies)) {
                    return;
                }
            }
        }
        if (cats != null) {
            if (round <= lastTrapRound && trapNearestCat(me, cats)) {
                return;
            }
            for (RobotInfo cat : cats) {
                if (Combat.catDistance(me, cat.location) <= GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED
                        && combat.bitePart(UnitType.CAT, cat.location)) {
                    return;
                }
            }
        }
        int cost = rc.getCurrentRatCost();
        if (cheese < cost || (cost >= MIN_RAT_COST && cheese - cost < reserve)
                || cost >= MAX_RAT_COST || (hasSecondKing && round >= ENDGAME)) {
            return;
        }
        build(me);
    }

    /** Builds a rat. If only dirt is in the way, digs. */
    private void build(MapLocation me) throws GameActionException {
        for (MapLocation site : sites(me)) {
            if (rc.canBuildRat(site)) {
                rc.buildRat(site);
                return;
            }
        }
        MapLocation dirt = null;
        for (MapLocation site : sites) {
            if (me.distanceSquaredTo(site) > 2) {
                if (rc.sensePassability(site)) {
                    return; // only a robot is in the way
                }
                if (dirt == null && rc.canRemoveDirt(site)) {
                    dirt = site;
                }
            }
        }
        if (dirt != null) {
            rc.removeDirt(dirt);
            return;
        }
        // Stop trying if there are only walls. Everything else can change.
        for (MapLocation site : sites) {
            if (me.distanceSquaredTo(site) > 2 && !rc.senseMapInfo(site).isWall()) {
                return;
            }
        }
        sites = new MapLocation[0];
    }

    /** Where we can build rats and place traps: both have the same reach. */
    private MapLocation[] sites(MapLocation me) throws GameActionException {
        if (sites == null) {
            sites = rc.getAllLocationsWithinRadiusSquared(me, GameConstants.BUILD_ROBOT_RADIUS_SQUARED);
        }
        return sites;
    }

    /** Bites an enemy king if we can, otherwise the weakest rat in reach. */
    private boolean defend(RobotInfo[] enemies) throws GameActionException {
        MapLocation victim = null;
        int lowestHealth = Integer.MAX_VALUE;
        for (RobotInfo enemy : enemies) {
            if (enemy.type == UnitType.RAT_KING) {
                if (combat.bitePart(UnitType.RAT_KING, enemy.location)) {
                    return true;
                }
            } else if (enemy.health < lowestHealth && rc.canAttack(enemy.location)) {
                victim = enemy.location;
                lowestHealth = enemy.health;
            }
        }
        if (victim == null) {
            return false;
        }
        int cheese = biteCheese();
        if (cheese > 0) {
            rc.attack(victim, cheese);
        } else {
            rc.attack(victim);
        }
        return true;
    }

    /** How much cheese to spend on biting a rat. 26 does 16 damage instead of 10, so 7 bites instead of 10. */
    protected int biteCheese() {
        return rc.getGlobalCheese() > 600 ? 26 : 0;
    }

    private boolean trapNearestCat(MapLocation me, RobotInfo[] cats) throws GameActionException {
        if (rc.getNumberCatTraps() >= TrapType.CAT_TRAP.maxCount
                || Combat.closestCatDistance(cats, me) > TRAP_REACH_SQUARED) {
            return false;
        }
        MapLocation best = null;
        int bestDist = TRAP_RADIUS_SQUARED + 1;
        for (MapLocation loc : sites(me)) {
            if (me.distanceSquaredTo(loc) <= 2) {
                continue;
            }
            int dist = Combat.closestCatDistance(cats, loc);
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

    /** A cat is biting us: dig a way out, or build rats next to it that bite back. */
    private boolean breakPin(MapLocation me, MapLocation cat, int round, int cheese) throws GameActionException {
        if (cheese > Supply.CRITICAL && rc.getHealth() <= ESCAPE_HEALTH && clearEscape(me, cat)) {
            return true;
        }
        return (round & 3) == 0 && cheese >= 500 && rc.getCurrentRatCost() < MAX_RAT_COST && reinforce(me, cat);
    }

    /**
     * Digs one tile toward a step we cannot take yet. A straight step of a 3x3 king needs three new tiles, so
     * prefer a direction with fewer digs and more distance to the cat, and never dig toward a wall.
     */
    protected boolean clearEscape(MapLocation me, MapLocation cat) throws GameActionException {
        int best = Integer.MIN_VALUE;
        int current = Combat.catDistance(me, cat);
        MapLocation dig = null;
        for (int i = 0; i < 8; i += 2) {
            Direction dir = Navigation.DIRECTIONS[i];
            MapLocation next = me.add(dir);
            int score = Combat.catDistance(next, cat);
            if (score < current) {
                continue;
            }
            MapLocation edge = next.add(dir);
            MapLocation dirt = null;
            for (int j = -1; j <= 1; j++) {
                MapLocation tile = edge.translate(dir.dy * j, dir.dx * j);
                if (!rc.onTheMap(tile)) {
                    dirt = null;
                    break;
                }
                if (!rc.sensePassability(tile)) {
                    if (!rc.canRemoveDirt(tile)) {
                        dirt = null;
                        break;
                    }
                    dirt = tile;
                    score -= 3;
                }
            }
            if (dirt != null && score > best) {
                dig = dirt;
                best = score;
            }
        }
        if (dig == null) {
            return false;
        }
        rc.removeDirt(dig);
        return true;
    }

    /** A cat that stands still does not set off new traps, so build a rat that can bite it. */
    private boolean reinforce(MapLocation me, MapLocation cat) throws GameActionException {
        for (MapLocation site : sites(me)) {
            if (Combat.catDistance(site, cat) <= GameConstants.ATTACK_DISTANCE_SQUARED && rc.canBuildRat(site)) {
                rc.buildRat(site);
                return true;
            }
        }
        return false;
    }

    /** One step to where the closest cat is farther away. If we are cornered, a step sideways is fine too. */
    private void flee(MapLocation me, RobotInfo[] cats) throws GameActionException {
        int best = Combat.closestCatDistance(cats, me);
        if (best <= Combat.CAT_REACH_SQUARED) {
            best--;
        }
        Direction step = null;
        for (Direction dir : Navigation.DIRECTIONS) {
            if (rc.canMove(dir)) {
                int dist = Combat.closestCatDistance(cats, me.add(dir));
                if (dist > best) {
                    best = dist;
                    step = dir;
                }
            }
        }
        if (step != null) {
            nav.faceAndMove(step);
        }
    }

    /** Little cheese comes in, so try our luck somewhere else. */
    private void wander(boolean hungry) throws GameActionException {
        if (rc.canMoveForward()) {
            rc.moveForward();
        } else if (hungry) {
            Direction right = rc.getDirection().rotateRight().rotateRight();
            nav.face(rc.canMove(right) ? right : right.opposite());
        } else {
            nav.turnRandomly();
        }
    }

    /** What two kings eat until the end, and the price of the second one. */
    public static int upgradeReserve(int round) {
        return 2 * GameConstants.RAT_KING_CHEESE_CONSUMPTION * (GameConstants.GAME_MAX_NUMBER_OF_ROUNDS - round)
                + GameConstants.RAT_KING_UPGRADE_CHEESE_COST;
    }

    /** Calls rats together for a second king when we can afford one. Cheese still comes to us. */
    protected void planRally(MapLocation me, int round, int cheese) throws GameActionException {
        if (rally != null) {
            if (comms.hasSecondKing()) {
                hasSecondKing = true;
                rally = null;
            } else if (round - rallyStart >= 30) {
                comms.endRally();
                rally = null;
            }
            return;
        }
        if (round - rallyStart < 50) {
            return;
        }
        if (round >= ENDGAME) {
            if (cheese < upgradeReserve(round)) {
                return;
            }
        } else if (cheese < RALLY_RESERVE || supply.recentlyBroughtHome < 6 * Supply.RECENT_ROUNDS
                || rc.getCurrentRatCost() < 60 || round > 1160) {
            return; // an early upgrade needs more than what two kings eat
        }
        // Try one place per turn, three tiles away on any side. We can see all of its 3x3 tiles.
        int index = rallyAttempt++ % 20;
        int axis = index & 3;
        int offset = index / 4;
        offset = (offset & 1) == 0 ? offset / 2 : -(offset + 1) / 2;
        int dist = axis < 2 ? 3 : -3;
        MapLocation site = (axis & 1) == 0 ? me.translate(dist, offset) : me.translate(offset, dist);
        for (MapLocation loc : UnitType.RAT_KING.getAllTypeLocations(site)) {
            if (!rc.onTheMap(loc) || !rc.sensePassability(loc)) {
                return;
            }
        }
        rallyStart = round;
        rally = site;
        comms.startRally(site);
    }
}
