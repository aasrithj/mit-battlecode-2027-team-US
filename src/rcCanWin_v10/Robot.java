package rcCanWin_v10;

import battlecode.common.*;

/**
 * What every robot has, whatever its type. Unlike the skeleton, robots do not look at everything around them
 * each turn: every scan costs bytecode, so each role decides when it needs one.
 */
abstract class Robot {
    final RobotController rc;
    final MapMemory map;
    final Navigation nav;
    final Combat combat;
    final Comms comms;

    Robot(RobotController rc) {
        this.rc = rc;
        map = new MapMemory(rc.getMapHeight());
        nav = new Navigation(rc, map);
        combat = new Combat(rc, nav);
        comms = new Comms(rc);
    }

    /** Everything this robot does in one turn. */
    abstract void act() throws GameActionException;
}
