package skeleton;

import battlecode.common.*;

/** What every robot has, whatever its type. */
abstract class Robot {
    final RobotController rc;
    final MapMemory map;
    final Navigation nav;
    final Combat combat;
    final Comms comms;

    Robot(RobotController rc) {
        this.rc = rc;
        map = new MapMemory(rc.getMapWidth(), rc.getMapHeight());
        nav = new Navigation(rc, map);
        combat = new Combat(rc);
        comms = new Comms(rc);
    }

    /** Look first, then act, so every decision uses this turn's information. */
    final void takeTurn() throws GameActionException {
        map.update(rc.senseNearbyMapInfos());
        combat.update();
        act();
    }

    abstract void act() throws GameActionException;
}
