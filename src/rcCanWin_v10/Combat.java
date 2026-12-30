package rcCanWin_v10;

import battlecode.common.*;

/** Who is around us, who we bite, and who we stay away from. */
class Combat {
    /** Rats only see what is in front of them, so remember what we saw for this many rounds. */
    static final int MEMORY = 3;
    /** Loaded rats try to stay this many tiles away from enemy rats, the enemy king and cats. */
    static final int ENEMY_RAT_SPACE = 4;
    static final int ENEMY_KING_SPACE = 6;
    static final int CAT_SPACE = 5; // a cat kills any rat it lands on, however healthy
    /** A trap or bite is possible at this distance from a cat. */
    static final int CAT_REACH_SQUARED = 8;

    // The closest ones we saw this turn, or null
    RobotInfo enemy;
    MapLocation enemyKing;
    MapLocation cat; // lower left corner
    int enemyDist;
    int catDist;
    private RobotInfo[] robots;
    private int catCount;

    // What loaded rats stay away from
    private MapLocation lastEnemy;
    private int lastEnemySpace;
    private int lastEnemyRound;
    private MapLocation lastCat;
    private int lastCatRound;
    private int alertUntil;
    private boolean enemyClose;
    private boolean catClose;

    private final RobotController rc;
    private final Navigation nav;

    Combat(RobotController rc, Navigation nav) {
        this.rc = rc;
        this.nav = nav;
        alertUntil = rc.getRoundNum();
    }

    /** Finds the closest enemy, enemy king and cat. */
    void look() throws GameActionException {
        lookAway();
        MapLocation me = rc.getLocation();
        Team ally = rc.getTeam();
        int kingDist = Integer.MAX_VALUE;
        robots = rc.senseNearbyRobots();
        for (int i = robots.length; --i >= 0;) {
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
                continue;
            }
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
        if (seesSomeone()) {
            alertUntil = rc.getRoundNum() + MEMORY;
        }
        if (cat != null) {
            lastCat = cat;
            lastCatRound = rc.getRoundNum();
        }
    }

    /** Forgets what we saw last turn, for turns when a scan is not worth its bytecode. */
    void lookAway() {
        enemy = null;
        enemyKing = null;
        cat = null;
        enemyDist = Integer.MAX_VALUE;
        catDist = Integer.MAX_VALUE;
        catCount = 0;
    }

    boolean seesSomeone() {
        return enemy != null || cat != null;
    }

    /** True for a few rounds after we saw someone. */
    boolean onAlert() {
        return rc.getRoundNum() <= alertUntil;
    }

    /** Loaded rats call this, because only they go around enemies. */
    void rememberEnemy() {
        if (enemy != null) {
            lastEnemy = enemy.location;
            lastEnemySpace = enemy.type == UnitType.RAT_KING ? ENEMY_KING_SPACE : ENEMY_RAT_SPACE;
            lastEnemyRound = rc.getRoundNum();
        }
    }

    /** True if a remembered danger is so close that the next step matters. */
    boolean inDanger(MapLocation me) {
        if (!onAlert()) {
            return false;
        }
        int round = rc.getRoundNum();
        catClose = lastCat != null && round - lastCatRound <= MEMORY
                && catDistance(me, lastCat) <= (CAT_SPACE + 1) * (CAT_SPACE + 1);
        enemyClose = lastEnemy != null && round - lastEnemyRound <= MEMORY
                && me.distanceSquaredTo(lastEnemy) <= (lastEnemySpace + 1) * (lastEnemySpace + 1);
        return enemyClose || catClose;
    }

    /** How many extra tiles of walking a step to loc counts as, because of the enemy. Call inDanger first. */
    double enemyPenalty(MapLocation loc) {
        return enemyClose ? 3 * Math.max(0, lastEnemySpace - Math.sqrt(loc.distanceSquaredTo(lastEnemy))) : 0;
    }

    /** The same because of cats. */
    double catPenalty(MapLocation loc) {
        if (!catClose) {
            return 0;
        }
        int dist = catDistance(loc, lastCat);
        if (catCount > 1) {
            for (RobotInfo robot : robots) {
                if (robot.type == UnitType.CAT) {
                    dist = Math.min(dist, catDistance(loc, robot.location));
                }
            }
        }
        return 4 * Math.max(0, CAT_SPACE - Math.sqrt(dist));
    }

    /** Bites the closest enemy if it is in reach, otherwise deals with a cat close by. */
    void fightBack() throws GameActionException {
        if (!rc.isActionReady()) {
            return;
        }
        if (enemyDist <= GameConstants.ATTACK_DISTANCE_SQUARED && rc.canAttack(enemy.location)) {
            rc.attack(enemy.location);
        } else if (catDist <= CAT_REACH_SQUARED) {
            counterCat(cat);
        }
    }

    /** Tries a trap in the direction of the cat before it can pounce, otherwise bites an exposed part. */
    void counterCat(MapLocation cat) throws GameActionException {
        MapLocation me = rc.getLocation();
        int dist = catDistance(me, cat);
        if (dist <= CAT_REACH_SQUARED && (rc.isCooperation() || rc.getBackstabbingTeam() != rc.getTeam())
                && rc.getGlobalCheese() > 400 && rc.getNumberCatTraps() < TrapType.CAT_TRAP.maxCount) {
            Direction dir = me.directionTo(cat);
            if (placeTrap(me.add(dir)) || placeTrap(me.add(dir.rotateLeft()))
                    || placeTrap(me.add(dir.rotateRight()))) {
                return;
            }
        }
        if (dist <= GameConstants.ATTACK_DISTANCE_SQUARED) {
            bitePart(UnitType.CAT, cat);
        }
    }

    private boolean placeTrap(MapLocation loc) throws GameActionException {
        if (!rc.canPlaceCatTrap(loc)) {
            return false;
        }
        rc.placeCatTrap(loc);
        return true;
    }

    /** Bites whichever tile of a big robot is in reach. */
    boolean bitePart(UnitType type, MapLocation center) throws GameActionException {
        for (MapLocation part : type.getAllTypeLocations(center)) {
            if (rc.canAttack(part)) {
                rc.attack(part);
                return true;
            }
        }
        return false;
    }

    /**
     * Stays in contact with the enemy king and bites him as often as possible.
     *
     * @param flank walk around whatever is in the way instead of waiting behind it
     * @param strongBite spend cheese on a stronger bite when we have enough
     */
    void chaseKing(MapLocation center, boolean flank, boolean strongBite) throws GameActionException {
        MapLocation me = rc.getLocation();
        MapLocation edge = nearestKingTile(me, center);
        Direction toward = me.directionTo(edge);
        if (!me.isAdjacentTo(edge) && rc.isMovementReady()) {
            Direction step = toward;
            if (!rc.canMove(step)) {
                step = toward.rotateLeft();
            }
            if (!rc.canMove(step)) {
                step = toward.rotateRight();
            }
            if (!rc.canMove(step)) {
                if (flank) {
                    nav.pickSide(toward, center);
                    nav.goTo(edge);
                } else {
                    // Hold the approach, or dig for the next attacker
                    nav.face(toward);
                    nav.digAhead();
                }
                return;
            }
            nav.faceAndMove(step);
            me = rc.getLocation();
            edge = nearestKingTile(me, center);
        } else {
            nav.face(toward);
        }
        if (!me.isAdjacentTo(edge) || !rc.isActionReady()) {
            return;
        }
        if (!rc.canAttack(edge)) {
            // Turning can be on cooldown while a different part is already visible
            bitePart(UnitType.RAT_KING, center);
        } else if (strongBite && rc.getGlobalCheese() > 500) {
            rc.attack(edge, 10);
        } else {
            rc.attack(edge);
        }
    }

    /**
     * The tile of a 3x3 king that is closest to us. It can be in reach even when his center is too far to
     * bite, to bring cheese to, or to see.
     */
    static MapLocation nearestKingTile(MapLocation me, MapLocation center) {
        int x = Math.max(center.x - 1, Math.min(me.x, center.x + 1));
        int y = Math.max(center.y - 1, Math.min(me.y, center.y + 1));
        return new MapLocation(x, y);
    }

    /** A cat covers 2x2 tiles and its location is the lower left one. Squared distance to the closest. */
    static int catDistance(MapLocation loc, MapLocation cat) {
        int dx = loc.x - cat.x;
        int dy = loc.y - cat.y;
        if (dx > 0) dx--;
        if (dy > 0) dy--;
        return dx * dx + dy * dy;
    }

    static int closestCatDistance(RobotInfo[] cats, MapLocation loc) {
        int closest = catDistance(loc, cats[0].location);
        for (int i = cats.length - 1; i > 0; i--) {
            closest = Math.min(closest, catDistance(loc, cats[i].location));
        }
        return closest;
    }
}
