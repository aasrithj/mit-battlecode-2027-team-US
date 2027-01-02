package skeleton.skeleton_01;

import battlecode.common.*;

/** Our worker: finds cheese and brings it home. A state machine: pick a state, then do what it says. */
public class Rat extends Robot {
    public enum State { MAKE_WAY, DELIVER, FIGHT, COLLECT, EXPLORE }

    /** The king needs these tiles free to take a step. */
    public static final int KING_RING_SQUARED = 8;

    private State state = State.EXPLORE;
    private MapLocation home;
    private MapLocation cheese; // the closest cheese we see, or null

    public Rat(RobotController rc) {
        super(rc);
    }

    @Override
    public void act() throws GameActionException {
        home = comms.home();
        lookForCheese();
        combat.attack(combat.enemy);
        combat.attack(combat.cat);

        State next = pickState();
        if (next != state) {
            state = next;
            nav.reset();
        }
        rc.setIndicatorString(state.toString()); // shows in the client when you click the robot

        switch (state) {
            case MAKE_WAY -> makeWay();
            case DELIVER -> deliver();
            case FIGHT -> nav.goTo(combat.enemy.getLocation());
            case COLLECT -> nav.goTo(cheese);
            case EXPLORE -> nav.explore();
        }
    }

    /** The most important reason comes first. 2027: this order is most of our strategy. */
    private State pickState() throws GameActionException {
        if (rc.getRawCheese() > 0) {
            return State.DELIVER;
        }
        if (comms.homeInDanger() && rc.getLocation().distanceSquaredTo(home) <= KING_RING_SQUARED) {
            return State.MAKE_WAY;
        }
        if (cheese != null) {
            return State.COLLECT;
        }
        if (combat.enemy != null) {
            return State.FIGHT;
        }
        return State.EXPLORE;
    }

    private void makeWay() throws GameActionException {
        Direction away = home.directionTo(rc.getLocation());
        if (rc.isMovementReady() && !nav.step(away) && !nav.step(away.rotateLeft())) {
            nav.step(away.rotateRight());
        }
    }

    private void deliver() throws GameActionException {
        MapLocation me = rc.getLocation();
        if (me.distanceSquaredTo(home) <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) {
            nav.face(me.directionTo(home));
            if (rc.canTransferCheese(home, rc.getRawCheese())) {
                rc.transferCheese(home, rc.getRawCheese());
            }
            return;
        }
        if (!nav.goAround(home, combat.enemyDanger, combat.catDanger)) {
            nav.goTo(home);
        }
    }

    /** Picks up what is in reach and remembers the closest that is not. */
    private void lookForCheese() throws GameActionException {
        MapLocation me = rc.getLocation();
        cheese = null;
        for (MapInfo tile : rc.senseNearbyMapInfos()) {
            MapLocation loc = tile.getMapLocation();
            if (tile.getCheeseAmount() == 0) {
                continue;
            }
            if (rc.canPickUpCheese(loc)) {
                rc.pickUpCheese(loc);
            } else if (!loc.equals(me)
                    && (cheese == null || me.distanceSquaredTo(loc) < me.distanceSquaredTo(cheese))) {
                cheese = loc;
            }
        }
    }
}
