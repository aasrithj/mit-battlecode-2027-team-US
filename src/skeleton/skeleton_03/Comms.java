package skeleton.skeleton_03;

import battlecode.common.*;

/**
 * What our team tells each other through the shared array and with squeaks. This is the only class that knows
 * which slot holds what. Only a king may write to the shared array.
 */
public class Comms {
    private static final int HOME_X = 0;
    private static final int HOME_Y = 1;
    private static final int FLAGS = 2;
    private static final int SPAWN_X = 3;
    private static final int SPAWN_Y = 4;
    private static final int RALLY_X = 5; // 0 while there is no rally
    private static final int RALLY_Y = 6;
    private static final int SECOND_KING = 7;
    private static final int CAT_X = 8;
    private static final int CAT_Y = 9;
    // Next free slot: 10

    // The flags our king publishes. Each one is a bit, so several can be on together.
    public static final int CAT_ALERT = 1; // a cat is close to him
    public static final int FED = 2; // enough cheese comes in
    public static final int RALLY = 4; // come and form a second king
    public static final int TUNNEL = 8; // dig toward midfield
    public static final int PINNED = 16; // a cat is biting him, bite it back
    public static final int HUNGRY = 32; // search more widely for cheese

    /** Marks a squeak that reports the enemy king. The place is in the 12 bits below. */
    public static final int KING_SIGNAL = 0x4B1000;

    private final RobotController rc;
    // What we wrote last. Most turns nothing changes, and then we write nothing.
    private MapLocation sharedHome;
    private MapLocation sharedCat;
    private int sharedFlags;

    public Comms(RobotController rc) {
        this.rc = rc;
    }

    private void write(int slotX, int slotY, MapLocation loc) throws GameActionException {
        rc.writeSharedArray(slotX, loc.x);
        rc.writeSharedArray(slotY, loc.y);
    }

    private MapLocation read(int slotX, int slotY) throws GameActionException {
        return new MapLocation(rc.readSharedArray(slotX), rc.readSharedArray(slotY));
    }

    /** Where our king started. Scouts work out from this where the enemy king can be. */
    public void shareSpawn(MapLocation spawn) throws GameActionException {
        write(SPAWN_X, SPAWN_Y, spawn);
    }

    public MapLocation spawn() throws GameActionException {
        return read(SPAWN_X, SPAWN_Y);
    }

    public void shareHome(MapLocation home) throws GameActionException {
        if (!home.equals(sharedHome)) {
            write(HOME_X, HOME_Y, home);
            sharedHome = home;
        }
    }

    public MapLocation home() throws GameActionException {
        return read(HOME_X, HOME_Y);
    }

    public void shareFlags(int flags) throws GameActionException {
        if (flags != sharedFlags) {
            rc.writeSharedArray(FLAGS, flags);
            sharedFlags = flags;
        }
    }

    public int flags() throws GameActionException {
        return rc.readSharedArray(FLAGS);
    }

    /** The cat that is biting our king. Only up to date while PINNED is on. */
    public void sharePinningCat(MapLocation cat) throws GameActionException {
        if (!cat.equals(sharedCat)) {
            write(CAT_X, CAT_Y, cat);
            sharedCat = cat;
        }
    }

    public MapLocation pinningCat() throws GameActionException {
        return read(CAT_X, CAT_Y);
    }

    public void startRally(MapLocation center) throws GameActionException {
        write(RALLY_X, RALLY_Y, center);
    }

    public void endRally() throws GameActionException {
        rc.writeSharedArray(RALLY_X, 0);
    }

    /** Where the second king should be formed, or null. */
    public MapLocation rally() throws GameActionException {
        int x = rc.readSharedArray(RALLY_X);
        return x == 0 ? null : new MapLocation(x, rc.readSharedArray(RALLY_Y));
    }

    /** Only the new king himself says this, so our first king knows that it worked. */
    public void reportSecondKing() throws GameActionException {
        endRally();
        rc.writeSharedArray(SECOND_KING, 1);
    }

    public boolean hasSecondKing() throws GameActionException {
        return rc.readSharedArray(SECOND_KING) != 0;
    }

    /** Tells every rat that can hear us where the enemy king is. */
    public void callOutKing(MapLocation king) throws GameActionException {
        rc.squeak(KING_SIGNAL | king.x << 6 | king.y);
    }

    /** The newest squeak about the enemy king, or null. */
    public Message newestKingCall() throws GameActionException {
        Message[] calls = rc.readSqueaks(-1);
        for (int i = calls.length; --i >= 0;) {
            if ((calls[i].getBytes() & ~4095) == KING_SIGNAL) {
                return calls[i];
            }
        }
        return null;
    }

    public static MapLocation placeIn(Message kingCall) {
        int bits = kingCall.getBytes();
        return new MapLocation((bits >> 6) & 63, bits & 63);
    }
}
