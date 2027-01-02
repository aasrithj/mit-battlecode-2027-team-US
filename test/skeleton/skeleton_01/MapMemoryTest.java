package skeleton.skeleton_01;

import static org.junit.Assert.*;

import battlecode.common.MapLocation;
import org.junit.Test;

public class MapMemoryTest {
    /** Reads a drawing with north at the top. '#' is a wall, anything else is open. */
    private static MapMemory draw(String... rows) {
        MapMemory map = new MapMemory(rows[0].length(), rows.length);
        for (int i = 0; i < rows.length; i++) {
            for (int x = 0; x < rows[i].length(); x++) {
                boolean wall = rows[i].charAt(x) == '#';
                map.set(x, rows.length - 1 - i, !wall, wall);
            }
        }
        return map;
    }

    @Test
    public void remembersWallsUpToTheEdge() {
        MapMemory map = draw("#..", "...", "..#");
        assertTrue(map.isWall(new MapLocation(0, 2)));
        assertTrue(map.isWall(new MapLocation(2, 0)));
        assertFalse(map.isWall(new MapLocation(1, 1)));
    }

    @Test
    public void pocketIsADeadEndAndOpenGroundIsNot() {
        MapMemory map = draw(
                ".........",
                ".........",
                ".........",
                ".........",
                "####.####",
                "####.####",
                "#########");
        MapLocation mouth = new MapLocation(4, 3);
        assertTrue(map.isDeadEnd(mouth, new MapLocation(4, 2), 0));
        assertFalse(map.isDeadEnd(mouth, new MapLocation(4, 4), 0));
        assertFalse(map.isDeadEnd(mouth, new MapLocation(5, 3), 0));
        // Already inside: deeper is wrong, back out is right
        MapLocation inside = new MapLocation(4, 2);
        assertTrue(map.isDeadEnd(inside, new MapLocation(4, 1), 0));
        assertFalse(map.isDeadEnd(inside, mouth, 0));
    }

    @Test
    public void bigRobotsNeedMoreRoom() {
        // One tile wide on the right: fine for a small robot, too narrow for a 3x3 one
        MapMemory map = draw(
                "........#########",
                ".................",
                "........#########");
        MapLocation here = new MapLocation(5, 1);
        MapLocation next = new MapLocation(6, 1);
        assertFalse(map.isDeadEnd(here, next, 0));
        assertTrue(map.isDeadEnd(here, next, 1));
    }
}
