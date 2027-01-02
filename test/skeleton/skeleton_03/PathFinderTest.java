package skeleton.skeleton_03;

import battlecode.common.*;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

import static org.junit.Assert.*;

public class PathFinderTest {
    private int width;
    private int height;
    private boolean[][] wall;
    private MapLocation me;

    private final RobotController rc = (RobotController) Proxy.newProxyInstance(
            RobotController.class.getClassLoader(), new Class<?>[] {RobotController.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getLocation" -> me;
                case "getMapHeight" -> height;
                case "canMove" -> isOpen(me.add((Direction) args[0]));
                default -> throw new AssertionError(method.getName());
            });

    private boolean isOpen(MapLocation loc) {
        return loc.x >= 0 && loc.y >= 0 && loc.x < width && loc.y < height && !wall[loc.x][loc.y];
    }

    /** A simple search that is surely right, to compare with. */
    private int[][] distances(MapLocation target) {
        int[][] dist = new int[width][height];
        for (int[] column : dist) {
            Arrays.fill(column, -1);
        }
        dist[target.x][target.y] = 0;
        ArrayDeque<MapLocation> queue = new ArrayDeque<>();
        queue.add(target);
        while (!queue.isEmpty()) {
            MapLocation loc = queue.poll();
            for (Direction dir : Navigation.DIRECTIONS) {
                MapLocation next = loc.add(dir);
                if (isOpen(next) && dist[next.x][next.y] < 0) {
                    dist[next.x][next.y] = dist[loc.x][loc.y] + 1;
                    queue.add(next);
                }
            }
        }
        return dist;
    }

    private MapMemory fullMap() {
        MapMemory map = new MapMemory(width, height);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                if (wall[x][y]) {
                    map.closed[y + 1] |= 1L << (x + 1);
                }
            }
        }
        return map;
    }

    @Test
    public void everyStepIsOnAShortestWay() {
        Random random = new Random(12);
        int walked = 0;
        for (int game = 0; game < 300; game++) {
            width = 20 + random.nextInt(41);
            height = 20 + random.nextInt(41);
            wall = new boolean[width][height];
            for (boolean[] column : wall) {
                for (int y = 0; y < height; y++) {
                    column[y] = random.nextInt(100) < game % 45;
                }
            }
            me = new MapLocation(random.nextInt(width), random.nextInt(height));
            MapLocation target = new MapLocation(random.nextInt(width), random.nextInt(height));
            wall[me.x][me.y] = wall[target.x][target.y] = false;
            int[][] dist = distances(target);
            PathFinder path = new PathFinder(rc, fullMap());
            path.setTarget(target);
            path.think();
            if (dist[me.x][me.y] < 0) {
                assertNull(path.nextStep());
                continue;
            }
            for (int left = dist[me.x][me.y]; left > 0; left--) {
                assertEquals(left, dist[me.x][me.y]);
                me = me.add(path.nextStep());
                walked++;
            }
            assertEquals(target, me);
        }
        assertTrue(walked > 3000);
    }

    @Test
    public void plansAgainAfterSeeingAWall() {
        width = height = 20;
        wall = new boolean[width][height];
        me = new MapLocation(5, 10);
        MapMemory map = new MapMemory(width, height);
        PathFinder path = new PathFinder(rc, map);
        path.setTarget(new MapLocation(15, 10));
        path.think();
        assertEquals(Direction.EAST, path.nextStep());

        // A wall from the bottom up to y = 14, so the only way is over the top
        for (int y = 0; y < 15; y++) {
            wall[7][y] = true;
            map.closed[y + 1] |= 1L << 8;
        }
        map.version++;
        path.think();
        assertEquals(Direction.NORTHEAST, path.nextStep());
    }
}
