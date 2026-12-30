import battlecode.common.*;
import battlecode.world.*;
import java.io.File;
import java.util.*;

/** Independent, reproducible stress maps. No map or opponent data is compiled into the player. */
public final class RandomMaps {
    private final Random random;
    private final int w, h, style, seed;
    private final MapSymmetry symmetry;
    private final boolean[] wall, dirt, mine;
    private final List<RobotInfo> robots = new ArrayList<>();
    private final List<MapLocation> mines = new ArrayList<>();
    private final ArrayList<Integer> catIds = new ArrayList<>();
    private final ArrayList<int[]> paths = new ArrayList<>();

    RandomMaps(int seed) {
        this.seed = seed;
        random = new Random(seed * 0x9e3779b97f4a7c15L);
        w = random.nextInt(GameConstants.MAP_MIN_WIDTH, GameConstants.MAP_MAX_WIDTH + 1);
        h = random.nextInt(GameConstants.MAP_MIN_HEIGHT, GameConstants.MAP_MAX_HEIGHT + 1);
        symmetry = MapSymmetry.values()[Math.floorMod(seed, 3)];
        style = Math.floorMod(seed, 5);
        wall = new boolean[w*h];
        dirt = new boolean[w*h];
        mine = new boolean[w*h];
    }

    private MapLocation mirror(MapLocation p, int size) {
        // Kings and single squares use their center. Cats use the bottom left tile.
        return new MapLocation(symmetry == MapSymmetry.HORIZONTAL ? p.x : w - size - p.x,
                symmetry == MapSymmetry.VERTICAL ? p.y : h - size - p.y);
    }

    private int index(MapLocation p) { return p.x + p.y*w; }

    private MapLocation point(int margin) {
        return new MapLocation(random.nextInt(margin, w - margin), random.nextInt(margin, h - margin));
    }

    private void add(Team team, UnitType type, MapLocation p, int chirality) {
        robots.add(new RobotInfo(robots.size()+1, team, type, type.health, p, Direction.CENTER,
                chirality, GameConstants.INITIAL_TEAM_CHEESE, null));
    }

    private boolean nearBody(MapLocation p, int radius) {
        for (RobotInfo body : robots)
            if (p.distanceSquaredTo(body.location) < radius * radius) return true;
        return false;
    }

    private void populate() {
        MapLocation a, b;
        do {
            a = point(1);
            b = mirror(a, 1);
        } while (a.distanceSquaredTo(b) < 36);
        add(Team.A, UnitType.RAT_KING, a, 0);
        add(Team.B, UnitType.RAT_KING, b, 1);
        int pairs = random.nextInt(1, 2 + w*h/1300);
        for (int i = 0; i < pairs; i++) {
            do {
                a = point(2);
                b = mirror(a, 2);
            } while (a.distanceSquaredTo(b) < 16 || nearBody(a, 5) || nearBody(b, 5));
            add(Team.NEUTRAL, UnitType.CAT, a, 0);
            add(Team.NEUTRAL, UnitType.CAT, b, 1);
            int[] first = new int[random.nextInt(2, 7)], second = new int[first.length];
            for (int j = 0; j < first.length; j++) {
                MapLocation p = point(2);
                first[j] = index(p);
                second[j] = index(mirror(p, 1));
            }
            catIds.add(robots.size()-1);
            catIds.add(robots.size());
            paths.add(first);
            paths.add(second);
        }
        int wanted = 2 * random.nextInt(1, 3 + w*h/450);
        for (int i = 0; i < 500 && mines.size() < wanted; i++) {
            MapLocation p = point(2), q = mirror(p, 1);
            if (nearBody(p, 3) || nearBody(q, 3) || p.distanceSquaredTo(q) < 25) continue;
            if (mines.stream().anyMatch(m -> m.distanceSquaredTo(p) < 25 || m.distanceSquaredTo(q) < 25)) continue;
            mines.add(p);
            mines.add(q);
            mine[index(p)] = mine[index(q)] = true;
        }
    }

    private void terrain() {
        int density = switch (style) {
            case 0 -> random.nextInt(0, 6);
            case 1 -> random.nextInt(25, 47);
            default -> random.nextInt(4, 25);
        };
        for (int i = 0; i < wall.length; i++) {
            MapLocation p = new MapLocation(i%w, i/w);
            int j = index(mirror(p, 1));
            if (j < i) continue;
            wall[i] = wall[j] = random.nextInt(100) < (style == 2 ? 18 : 3);
            dirt[i] = dirt[j] = random.nextInt(100) < density;
        }
        if (style >= 3) {
            // Long barriers with off-center gaps, or short perpendicular partitions.
            boolean vertical = random.nextBoolean();
            for (int i = 0; i < (style == 3 ? 2 : 1 + w*h/230); i++) {
                if (style == 4) vertical = random.nextBoolean();
                int n = vertical ? h : w, line = random.nextInt(3, (vertical ? w : h)-3);
                int gap = random.nextInt(n), length = style == 3 ? n-2 : random.nextInt(4, 12);
                for (int k = 0; k < length; k++) {
                    int v = (gap+1+k)%n;
                    MapLocation p = vertical ? new MapLocation(line,v) : new MapLocation(v,line);
                    wall[index(p)] = wall[index(mirror(p,1))] = true;
                }
            }
        }
        for (int i = 0; i < wall.length; i++) {
            MapLocation p = new MapLocation(i%w, i/w);
            if (mines.stream().anyMatch(m -> m.distanceSquaredTo(p) <= 8)) wall[i] = false;
            if (wall[i] || mine[i]) dirt[i] = false;
        }
        for (RobotInfo body : robots)
            for (MapLocation p : body.type.getAllTypeLocations(body.location))
                wall[index(p)] = dirt[index(p)] = false;
        for (int[] path : paths) for (int i : path) wall[i] = dirt[i] = false;
    }

    // Require a route to the other spawn and every mine after digging.
    private boolean connected() {
        boolean[] seen = wall.clone();
        var queue = new ArrayDeque<MapLocation>();
        queue.add(robots.getFirst().location);
        seen[index(queue.getFirst())] = true;
        while (!queue.isEmpty()) {
            MapLocation p = queue.remove();
            for (Direction d : Direction.values()) {
                MapLocation q = p.add(d);
                if (q.x < 0 || q.y < 0 || q.x >= w || q.y >= h || seen[index(q)]) continue;
                queue.add(q);
                seen[index(q)] = true;
            }
        }
        return seen[index(robots.get(1).location)] && mines.stream().allMatch(p -> seen[index(p)]);
    }

    private LiveMap build() throws Exception {
        populate();
        for (int n = 0; n < 100; n++) {
            terrain();
            int walls = 0, soil = 0;
            for (int i = 0; i < w*h; i++) {
                if (wall[i]) walls++;
                if (dirt[i]) soil++;
            }
            if (100*walls > GameConstants.MAX_WALL_PERCENTAGE*w*h
                    || 100*soil > GameConstants.MAX_DIRT_PERCENTAGE*w*h || !connected()) continue;
            LiveMap map = new LiveMap(w, h, new MapLocation(0,0), seed, GameConstants.GAME_MAX_NUMBER_OF_ROUNDS,
                    "Generated_" + seed, symmetry, wall, dirt, mine, new int[w*h],
                    catIds, paths, robots.toArray(RobotInfo[]::new));
            map.assertIsValid();
            return map;
        }
        throw new IllegalStateException("No valid terrain for seed " + seed);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        dir.mkdirs();
        int start = Integer.parseInt(args[1]), count = Integer.parseInt(args[2]);
        for (int i = 0; i < count; i++) {
            LiveMap map = new RandomMaps(start+i).build();
            GameMapIO.writeMap(map, dir);
            GameMapIO.loadMap(map.getMapName(), dir, false).assertIsValid();
            System.out.println(map.getMapName());
        }
    }
}
