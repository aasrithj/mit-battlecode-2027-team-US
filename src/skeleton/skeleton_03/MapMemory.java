package skeleton.skeleton_03;

import battlecode.common.*;

/**
 * What this robot has seen, one bit per tile, and where it has been. It also keeps from which side it first
 * got to each tile. Following those steps back always ends where it started, because a tile keeps its first
 * entry and so the way back cannot form a circle.
 */
public class MapMemory {
    private final Direction[][] trail; // a row is only created when the robot visits it
    private MapLocation last;

    /**
     * The tiles that we know we cannot stand on. Tile (x, y) is bit x + 1 of row y + 1. The bits left and
     * right of the map are closed too, so nobody has to check for those edges.
     */
    public final long[] closed;
    private final long[] seen;
    private final long[] walls;
    private final int width;
    private final int height;
    /** True for the map symmetries that do not fit what we saw: 0 is rotated, 1 left to right, 2 top to bottom. */
    public final boolean[] ruledOut = new boolean[3];
    public int version; // goes up when closed changes

    public MapMemory(int width, int height) {
        trail = new Direction[height][];
        this.width = width;
        this.height = height;
        seen = new long[height + 2];
        walls = new long[height + 2];
        closed = new long[height + 2];
        long border = ~((1L << width) - 1 << 1);
        for (int y = height + 2; --y >= 0;) {
            closed[y] = border;
        }
    }

    /** Remembers what we see. Dirt counts as closed if we do not want to dig. */
    public void update(MapInfo[] tiles, boolean canDig) {
        for (int i = tiles.length; --i >= 0;) {
            MapInfo tile = tiles[i];
            MapLocation loc = tile.getMapLocation();
            int y = loc.y + 1;
            long bit = 1L << (loc.x + 1);
            if ((seen[y] & bit) == 0) {
                seen[y] |= bit;
                if (tile.isWall()) {
                    walls[y] |= bit;
                }
                compare(loc.x + 1, y);
            }
            if (tile.isPassable() || (canDig && tile.isDirt())) {
                if ((closed[y] & bit) != 0) {
                    closed[y] ^= bit;
                    version++;
                }
            } else if ((closed[y] & bit) == 0) {
                closed[y] |= bit;
                version++;
            }
        }
    }

    /** Both halves of a map have the same walls, so one difference is enough to rule out a symmetry. */
    private void compare(int x, int y) {
        long wall = walls[y] >>> x & 1;
        int x2 = width + 1 - x;
        int y2 = height + 1 - y;
        if ((seen[y2] >>> x2 & 1) != 0 && (walls[y2] >>> x2 & 1) != wall) {
            ruledOut[0] = true;
        }
        if ((seen[y] >>> x2 & 1) != 0 && (walls[y] >>> x2 & 1) != wall) {
            ruledOut[1] = true;
        }
        if ((seen[y2] >>> x & 1) != 0 && (walls[y2] >>> x & 1) != wall) {
            ruledOut[2] = true;
        }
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
