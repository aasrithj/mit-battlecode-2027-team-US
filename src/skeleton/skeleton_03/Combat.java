package skeleton.skeleton_03;

import battlecode.common.*;

/** Who is around us, who we bite, and who we stay away from. */
public class Combat {
    /** Rats only see what is in front of them, so remember what we saw for this many rounds. */
    public static final int MEMORY = 3;
    /** Loaded rats try to stay this many tiles away from enemy rats, the enemy king and cats. */
    public static final int ENEMY_RAT_SPACE = 4;
    public static final int ENEMY_KING_SPACE = 6;
    public static final int CAT_SPACE = 5; // a cat kills any rat it lands on, however healthy
    /** A trap or bite is possible at this distance from a cat. */
    public static final int CAT_REACH_SQUARED = 8;

    // The closest ones we saw this turn, or null
    public RobotInfo enemy;
    public MapLocation enemyKing;
    public MapLocation cat; // lower left corner
    public int enemyDist;
    public int catDist;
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

    public Combat(RobotController rc, Navigation nav) {
        this.rc = rc;
        this.nav = nav;
        alertUntil = rc.getRoundNum();
    }

    /** Finds the closest enemy, enemy king and cat. */
    public void look() throws GameActionException {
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
    public void lookAway() {
        enemy = null;
        enemyKing = null;
        cat = null;
        enemyDist = Integer.MAX_VALUE;
        catDist = Integer.MAX_VALUE;
        catCount = 0;
    }

    public boolean seesSomeone() {
        return enemy != null || cat != null;
    }

    /** True for a few rounds after we saw someone. */
    public boolean onAlert() {
        return rc.getRoundNum() <= alertUntil;
    }

    /** Loaded rats call this, because only they go around enemies. */
    public void rememberEnemy() {
        if (enemy != null) {
            lastEnemy = enemy.location;
            lastEnemySpace = enemy.type == UnitType.RAT_KING ? ENEMY_KING_SPACE : ENEMY_RAT_SPACE;
            lastEnemyRound = rc.getRoundNum();
        }
    }

    /** True if a remembered danger is so close that the next step matters. */
    public boolean inDanger(MapLocation me) {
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
    public double enemyPenalty(MapLocation loc) {
        return enemyClose ? 3 * Math.max(0, lastEnemySpace - Math.sqrt(loc.distanceSquaredTo(lastEnemy))) : 0;
    }

    /** The same because of cats. */
    public double catPenalty(MapLocation loc) {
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
    public void fightBack() throws GameActionException {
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
    public void counterCat(MapLocation cat) throws GameActionException {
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
    public boolean bitePart(UnitType type, MapLocation center) throws GameActionException {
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
     * @param biteCheese spend this much cheese on a stronger bite, or 0 for a normal one
     */
    public void chaseKing(MapLocation center, boolean flank, int biteCheese) throws GameActionException {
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
                step = stepNextTo(me, center);
            }
            if (step == null) {
                if (flank) {
                    nav.travel(center);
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
        } else if (biteCheese > 0) {
            rc.attack(edge, biteCheese);
        } else {
            rc.attack(edge);
        }
    }

    /** A step to any tile next to the king, or null. */
    private Direction stepNextTo(MapLocation me, MapLocation center) throws GameActionException {
        for (Direction dir : Navigation.DIRECTIONS) {
            MapLocation loc = me.add(dir);
            if (loc.isAdjacentTo(nearestKingTile(loc, center)) && rc.canMove(dir)) {
                return dir;
            }
        }
        return null;
    }

    /**
     * The tile of a 3x3 king that is closest to us. It can be in reach even when his center is too far to
     * bite, to bring cheese to, or to see.
     */
    public static MapLocation nearestKingTile(MapLocation me, MapLocation center) {
        int x = Math.max(center.x - 1, Math.min(me.x, center.x + 1));
        int y = Math.max(center.y - 1, Math.min(me.y, center.y + 1));
        return new MapLocation(x, y);
    }

    /** A cat covers 2x2 tiles and its location is the lower left one. Squared distance to the closest. */
    public static int catDistance(MapLocation loc, MapLocation cat) {
        int dx = loc.x - cat.x;
        int dy = loc.y - cat.y;
        if (dx > 0) dx--;
        if (dy > 0) dy--;
        return dx * dx + dy * dy;
    }

    public static int closestCatDistance(RobotInfo[] cats, MapLocation loc) {
        int closest = catDistance(loc, cats[0].location);
        for (int i = cats.length - 1; i > 0; i--) {
            closest = Math.min(closest, catDistance(loc, cats[i].location));
        }
        return closest;
    }
}
