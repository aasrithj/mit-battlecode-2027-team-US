package skeleton.skeleton_02;

import battlecode.common.*;

/**
 * What every robot has, whatever its type. Unlike the skeleton, robots do not look at everything around them
 * each turn: every scan costs bytecode, so each role decides when it needs one.
 */
public abstract class Robot {
    protected final RobotController rc;
    protected final MapMemory map;
    protected final Navigation nav;
    protected final Combat combat;
    protected final Comms comms;

    public Robot(RobotController rc) {
        this.rc = rc;
        map = new MapMemory(rc.getMapHeight());
        nav = new Navigation(rc, map);
        combat = new Combat(rc, nav);
        comms = new Comms(rc);
    }

    /** Everything this robot does in one turn. */
    public abstract void act() throws GameActionException;
}
