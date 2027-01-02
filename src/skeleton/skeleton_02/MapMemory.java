package skeleton.skeleton_02;

import battlecode.common.*;

/**
 * Where this robot has been, and from which side it first got there. Following those steps back always ends
 * where it started, because a tile keeps its first entry and so the way back cannot form a circle.
 */
public class MapMemory {
    private final Direction[][] trail; // a row is only created when the robot visits it
    private MapLocation last;

    public MapMemory(int height) {
        trail = new Direction[height][];
    }

    public void remember(MapLocation me) {
        if (me == last) {
            return;
        }
        Direction[] row = trail[me.y];
        if (row == null) {
            row = trail[me.y] = new Direction[GameConstants.MAP_MAX_WIDTH];
        }
        if (row[me.x] == null) {
            row[me.x] = last != null && me.isAdjacentTo(last) ? me.directionTo(last) : Direction.CENTER;
        }
        last = me;
    }

    public boolean visited(MapLocation loc) {
        return trail[loc.y] != null && trail[loc.y][loc.x] != null;
    }

    /** One step back the way we came, or CENTER where the trail starts. Only for tiles we have visited. */
    public Direction wayBack(MapLocation loc) {
        return trail[loc.y][loc.x];
    }
}
