package skeleton.skeleton_01;

import battlecode.common.*;

/**
 * The tiles this robot has seen. One long per row and one bit per tile, because whole rows at a time cost
 * far less bytecode than single tiles. Tile (x, y) is bit x + 1 of row y + 1, so there is always an empty
 * border and nobody has to check for the edge of the map.
 */
public class MapMemory {
    /** Fewer places to go than this is a dead end. */
    public static final int MIN_ROOM = 8;
    /** How many steps ahead isDeadEnd looks. */
    public static final int LOOK_AHEAD = 8;

    public final int width;
    public final int height;
    public final long[] open; // seen, and a robot can stand there
    public final long[] walls; // seen, and nobody ever can

    public MapMemory(int width, int height) {
        this.width = width;
        this.height = height;
        open = new long[height + 2];
        walls = new long[height + 2];
    }

    public void update(MapInfo[] tiles) {
        for (MapInfo tile : tiles) {
            MapLocation loc = tile.getMapLocation();
            set(loc.x, loc.y, tile.isPassable(), tile.isWall());
        }
    }

    public void set(int x, int y, boolean isOpen, boolean isWall) {
        long bit = 1L << (x + 1);
        if (isOpen) {
            open[y + 1] |= bit;
        } else {
            open[y + 1] &= ~bit;
        }
        if (isWall) {
            walls[y + 1] |= bit;
        }
    }

    /** True if we have seen a wall there. */
    public boolean isWall(MapLocation loc) {
        return (walls[loc.y + 1] >> (loc.x + 1) & 1) != 0;
    }

    /**
     * True if a step from here to next leads to a place with no way out except back past here. An enemy that
     * follows us in has then trapped us. Everything next to here counts as closed, so a pocket is noticed from
     * outside, before the first step into it. Tiles we have not seen count as closed too.
     *
     * @param radius 0 for a robot of one tile, 1 for a robot of 3x3 tiles
     */
    public boolean isDeadEnd(MapLocation here, MapLocation next, int radius) {
        int from = Math.max(1, here.y + 1 - LOOK_AHEAD);
        int to = Math.min(height, here.y + 1 + LOOK_AHEAD);
        long[] fits = new long[height + 2]; // where the middle of this robot can be
        for (int y = from; y <= to; y++) {
            fits[y] = radius == 0 ? open[y] : narrow(open[y - 1]) & narrow(open[y]) & narrow(open[y + 1]);
        }
        for (int y = here.y; y <= here.y + 2; y++) {
            fits[y] &= ~(7L << here.x);
        }

        // Spread out from next, one step at a time, until there is room enough or nothing new
        long[] now = new long[height + 2];
        now[next.y + 1] = 1L << (next.x + 1);
        int places = 1;
        for (int step = 1; step <= LOOK_AHEAD; step++) {
            long[] before = now;
            now = new long[height + 2];
            int count = 0;
            int top = Math.min(to, next.y + 1 + step);
            for (int y = Math.max(from, next.y + 1 - step); y <= top; y++) {
                long row = before[y - 1] | before[y] | before[y + 1];
                now[y] = before[y] | ((row | (row << 1) | (row >> 1)) & fits[y]);
                count += Long.bitCount(now[y]);
            }
            if (count >= MIN_ROOM) {
                return false;
            }
            if (count == places) {
                return true;
            }
            places = count;
        }
        return true;
    }

    /** Keeps only the tiles with an open tile on both sides. */
    private static long narrow(long row) {
        return row & (row << 1) & (row >> 1);
    }
}
