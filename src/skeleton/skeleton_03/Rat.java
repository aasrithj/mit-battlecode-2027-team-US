package skeleton.skeleton_03;

import battlecode.common.*;

/** Our worker: finds cheese and brings it home. A state machine: pick a state, then do what it says. */
public class Rat extends Robot {
    public enum State { DELIVER, MAKE_WAY, HUNT_KING, FIGHT, COLLECT, EXPLORE, SECOND_KING }

    /** Extra cargo slows every action, so stop collecting after a large pickup. */
    public static final int RETURN_LOAD = 14 * GameConstants.CHEESE_SPAWN_AMOUNT;
    /** The king needs these tiles free to take a step. */
    public static final int KING_RING_SQUARED = 8;
    /** With at least this much cheese, rats with nothing better to do go after a cat they see. */
    public static final int CAT_HUNT_CHEESE = 1150;

    protected State state = State.EXPLORE;
    private MapLocation home; // only read when we need it, otherwise null
    private MapLocation food; // the closest cheese that is not in reach, or null

    public Rat(RobotController rc) {
        super(rc);
    }

    @Override
    public void act() throws GameActionException {
        if (state == State.SECOND_KING) {
            guard();
        } else {
            forage();
        }
    }

    private void forage() throws GameActionException {
        MapLocation me = rc.getLocation();
        map.remember(me);
        int flags = comms.flags();
        if ((flags & (Comms.PINNED | Comms.RALLY)) != 0 && rc.getRawCheese() == 0 && helpKing(flags)) {
            return;
        }

        int now = rc.getRoundNum();
        food = collectCheese(now, flags);
        boolean loaded = rc.getRawCheese() != 0;
        home = loaded || (flags & Comms.CAT_ALERT) != 0 ? comms.home() : null;
        if (loaded && deliver()) {
            nav.reset();
            nav.makeWay(home);
            return;
        }

        // Quiet turns only look around once in four rounds
        if (home != null || food != null || (now & 3) == 1 || combat.onAlert()) {
            combat.look();
        } else {
            combat.lookAway();
        }
        if (!loaded && (home != null || food != null || combat.seesSomeone())) {
            nav.forgetWall();
            if (combat.enemyKing == null) {
                combat.fightBack();
            }
        }

        state = pickState(loaded, flags);
        switch (state) {
            case DELIVER -> goHome();
            case HUNT_KING -> combat.chaseKing(combat.enemyKing, false, 0);
            case MAKE_WAY -> nav.makeWay(home);
            case COLLECT -> nav.approach(food);
            case FIGHT -> nav.approach(combat.enemy != null ? combat.enemy.location : combat.cat);
            default -> nav.explore(flags);
        }
    }

    /** The most important reason comes first. */
    private State pickState(boolean loaded, int flags) {
        if (loaded) {
            return State.DELIVER;
        }
        if (combat.enemyKing != null) {
            return State.HUNT_KING;
        }
        MapLocation me = rc.getLocation();
        if ((flags & Comms.CAT_ALERT) != 0 && me.distanceSquaredTo(home) <= KING_RING_SQUARED) {
            return State.MAKE_WAY;
        }
        if (combat.enemy != null && (food == null || combat.enemyDist < me.distanceSquaredTo(food))) {
            return State.FIGHT;
        }
        if (food != null) {
            return State.COLLECT;
        }
        if (combat.cat != null && rc.getGlobalCheese() >= CAT_HUNT_CHEESE) {
            return State.FIGHT;
        }
        return State.EXPLORE;
    }

    /** Bites the cat that holds our king, or joins the group that forms a second king. */
    private boolean helpKing(int flags) throws GameActionException {
        MapLocation me = rc.getLocation();
        if ((flags & Comms.PINNED) != 0) {
            MapLocation cat = comms.pinningCat();
            if (Combat.catDistance(me, cat) <= GameConstants.ATTACK_DISTANCE_SQUARED) {
                nav.face(me.directionTo(cat));
                if (rc.isActionReady()) {
                    combat.bitePart(UnitType.CAT, cat);
                }
                return true;
            }
        }
        return (flags & Comms.RALLY) != 0 && joinRally();
    }

    /** Seven rats together can turn into a second king. Returns false if we cannot get there. */
    protected boolean joinRally() throws GameActionException {
        MapLocation center = comms.rally();
        if (center == null) {
            return false;
        }
        MapLocation me = rc.getLocation();
        if (me.equals(center)) {
            if (rc.canBecomeRatKing()) {
                rc.becomeRatKing();
                state = State.SECOND_KING;
                comms.reportSecondKing();
            }
            return true;
        }
        if (!rc.isMovementReady()) {
            return true;
        }
        Direction dir = me.directionTo(center);
        if (me.isAdjacentTo(center)) {
            nav.move(dir);
            return true;
        }
        if (rc.canMove(dir)) {
            nav.faceAndMove(dir);
            return true;
        }
        return nav.move(dir.rotateLeft()) || nav.move(dir.rotateRight()) || me.distanceSquaredTo(center) <= 9;
    }

    /** What we do as the second king: stay where we are and bite. Cheese still goes to the first king. */
    private void guard() throws GameActionException {
        if (!rc.isActionReady()) {
            return;
        }
        for (RobotInfo robot : rc.senseNearbyRobots(GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED)) {
            if (robot.team != rc.getTeam() && combat.bitePart(robot.type, robot.location)) {
                return;
            }
        }
    }

    /** Picks up what is in reach. Returns the closest cheese that is not, if we searched for it this turn. */
    protected MapLocation collectCheese(int now, int flags) throws GameActionException {
        int load = rc.getRawCheese();
        if (load >= RETURN_LOAD) {
            return null;
        }
        // Search everything we see every 16 turns, or every four when reserves run low
        int pause = (flags & Comms.HUNGRY) != 0 ? 3 : 15;
        if (load > 0 || (now & pause) != 1) {
            // The 90 degree cone covers at most four tiles that are in reach
            Direction front = rc.getDirection();
            pickUp(rc.getLocation());
            pickUp(rc.adjacentLocation(front));
            pickUp(rc.adjacentLocation(front.rotateLeft()));
            pickUp(rc.adjacentLocation(front.rotateRight()));
            return null;
        }
        MapLocation me = rc.getLocation();
        MapInfo[] tiles = rc.senseNearbyMapInfos();
        MapLocation best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = tiles.length; --i >= 0;) {
            if (tiles[i].getCheeseAmount() == 0) {
                continue;
            }
            MapLocation loc = tiles[i].getMapLocation();
            int dist = me.distanceSquaredTo(loc);
            if (dist <= GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED && pickUp(loc)) {
                continue;
            }
            if (dist > 0 && dist < bestDist) {
                best = loc;
                bestDist = dist;
            }
        }
        return best;
    }

    private boolean pickUp(MapLocation loc) throws GameActionException {
        if (!rc.canPickUpCheese(loc)) {
            return false;
        }
        rc.pickUpCheese(loc);
        return true;
    }

    private void goHome() throws GameActionException {
        combat.rememberEnemy();
        MapLocation me = rc.getLocation();
        nav.goHome(home, combat);
        MapLocation after = rc.getLocation();
        if (after != me && deliver()) {
            nav.reset();
        }
        // Looking for a part to bite costs bytecode, so only when he is close enough
        if (combat.enemyKing != null && rc.isActionReady() && after.distanceSquaredTo(combat.enemyKing) <= 8) {
            combat.bitePart(UnitType.RAT_KING, combat.enemyKing);
        }
    }

    /** Hands our cheese to the king if any of his tiles is in reach. */
    private boolean deliver() throws GameActionException {
        MapLocation me = rc.getLocation();
        // When he is three tiles away both ways, his nearest corner is still at (2, 2)
        if (me.distanceSquaredTo(home) > 18 || !rc.isActionReady()) {
            return false;
        }
        MapLocation edge = Combat.nearestKingTile(me, home);
        if (me.distanceSquaredTo(edge) > GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) {
            return false;
        }
        int amount = rc.getRawCheese();
        if (!rc.canTransferCheese(edge, amount)) {
            nav.face(me.directionTo(edge));
            if (!rc.canTransferCheese(edge, amount)) {
                return false;
            }
        }
        rc.transferCheese(edge, amount);
        return true;
    }
}
