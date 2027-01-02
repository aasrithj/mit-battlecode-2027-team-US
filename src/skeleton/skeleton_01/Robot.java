package skeleton.skeleton_01;

import battlecode.common.*;

/** What every robot has, whatever its type. */
public abstract class Robot {
    protected final RobotController rc;
    protected final MapMemory map;
    protected final Navigation nav;
    protected final Combat combat;
    protected final Comms comms;

    public Robot(RobotController rc) {
        this.rc = rc;
        map = new MapMemory(rc.getMapWidth(), rc.getMapHeight());
        nav = new Navigation(rc, map);
        combat = new Combat(rc);
        comms = new Comms(rc);
    }

    /** Look first, then act, so every decision uses this turn's information. */
    public final void takeTurn() throws GameActionException {
        map.update(rc.senseNearbyMapInfos());
        combat.update();
        act();
    }

    public abstract void act() throws GameActionException;
}
