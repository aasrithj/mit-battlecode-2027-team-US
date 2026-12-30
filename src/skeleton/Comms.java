package skeleton;

import battlecode.common.*;

/**
 * What our team tells each other through the shared array. This is the only class that knows which slot
 * holds what, so two people can add messages without using the same slot by accident.
 *
 * 2027: check how big the array is, how large a number fits, and who is allowed to write.
 */
class Comms {
    private static final int HOME_X = 0;
    private static final int HOME_Y = 1;
    private static final int HOME_IN_DANGER = 2;
    // Next free slot: 3

    private final RobotController rc;

    Comms(RobotController rc) {
        this.rc = rc;
    }

    void shareHome(MapLocation home, boolean inDanger) throws GameActionException {
        rc.writeSharedArray(HOME_X, home.x);
        rc.writeSharedArray(HOME_Y, home.y);
        rc.writeSharedArray(HOME_IN_DANGER, inDanger ? 1 : 0);
    }

    MapLocation home() throws GameActionException {
        return new MapLocation(rc.readSharedArray(HOME_X), rc.readSharedArray(HOME_Y));
    }

    boolean homeInDanger() throws GameActionException {
        return rc.readSharedArray(HOME_IN_DANGER) == 1;
    }
}
