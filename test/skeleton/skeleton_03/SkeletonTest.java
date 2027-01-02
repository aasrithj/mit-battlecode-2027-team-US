package skeleton.skeleton_03;

import battlecode.common.*;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class SkeletonTest {
    private MapLocation me = new MapLocation(20, 20);
    private MapLocation home = new MapLocation(35, 20);
    private int width = 45, height = 40;
    private Direction facing = Direction.EAST;
    private int round = 10;
    private boolean turnReady = true;
    private boolean moveReady = true;
    private RobotInfo[] visible = {};
    private MapLocation bitten;
    private int cheese;
    private int stock = 1800;
    private int health = UnitType.RAT_KING.health;
    private int dirt;
    private MapLocation diggable;
    private boolean cooperating = true;
    private int mapScans, robotScans, moveChecks;
    private int buildChecks;
    private final java.util.Set<MapLocation> blocked = new java.util.HashSet<>();
    private final int[] shared = new int[GameConstants.SHARED_ARRAY_SIZE];
    private int signal;
    private boolean enoughRats, upgraded;
    private Message[] calls = {};
    private MapLocation food;

    private Rat rat;

    @Before
    public void createRat() {
        shared[3] = 6;
        shared[4] = 4;
        rat = new Rat(rc);
    }

    private RobotInfo robot(UnitType type, MapLocation at) {
        Team team = type == UnitType.CAT ? Team.NEUTRAL : Team.B;
        return new RobotInfo(1, team, type, type.health, at, Direction.NORTH, 1, 0, null);
    }

    private boolean inReach(MapLocation tile, int radiusSquared) {
        return me.isWithinDistanceSquared(tile, radiusSquared, facing, UnitType.BABY_RAT.getVisionAngle(), false);
    }

    private boolean occupied(MapLocation tile, UnitType type) {
        return Arrays.stream(visible).anyMatch(r -> r.type == type
                && Arrays.asList(type.getAllTypeLocations(r.location)).contains(tile));
    }

    private boolean canMove(Direction direction) {
        MapLocation next = me.add(direction);
        return moveReady && !blocked.contains(next) && !occupied(next, UnitType.RAT_KING) && !occupied(next, UnitType.CAT)
                && next.distanceSquaredTo(home) > 2;
    }

    private boolean canBite(MapLocation tile) {
        return bitten == null && inReach(tile, GameConstants.ATTACK_DISTANCE_SQUARED)
                && (occupied(tile, UnitType.RAT_KING) || occupied(tile, UnitType.CAT));
    }

    private boolean canDeliver(MapLocation tile) {
        return cheese > 0 && inReach(tile, GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED)
                && Arrays.asList(UnitType.RAT_KING.getAllTypeLocations(home)).contains(tile);
    }

    // Open ground. The engine supplies the vision cone and body geometry.
    private final RobotController rc = (RobotController) Proxy.newProxyInstance(
            RobotController.class.getClassLoader(), new Class<?>[] {RobotController.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getLocation" -> me;
                case "getDirection" -> facing;
                case "getTeam" -> Team.A;
                case "getRoundNum" -> round;
                case "getRawCheese" -> cheese;
                case "canPickUpCheese" -> args[0].equals(food);
                case "pickUpCheese" -> {
                    assertEquals(food, args[0]);
                    cheese += GameConstants.CHEESE_SPAWN_AMOUNT;
                    food = null;
                    yield null;
                }
                case "getMapWidth" -> width;
                case "getMapHeight" -> height;
                case "getID" -> 42;
                case "getGlobalCheese" -> stock;
                case "getHealth" -> health;
                case "getDirt" -> dirt;
                case "isCooperation" -> cooperating;
                case "getCurrentRatCost" -> 70;
                case "onTheMap" -> true;
                case "sensePassability" -> !blocked.contains(args[0]) && !args[0].equals(diggable);
                case "canBuildRat" -> { buildChecks++; yield false; }
                case "squeak" -> {
                    signal = (int) args[0];
                    yield true;
                }
                case "readSqueaks" -> calls;
                case "canBecomeRatKing" -> enoughRats;
                case "becomeRatKing" -> {
                    assertTrue(enoughRats);
                    upgraded = true;
                    yield null;
                }
                case "readSharedArray" -> switch ((int) args[0]) {
                    case 0 -> home.x;
                    case 1 -> home.y;
                    default -> shared[(int) args[0]];
                };
                case "writeSharedArray" -> {
                    shared[(int) args[0]] = (int) args[1];
                    yield null;
                }
                case "senseNearbyRobots" -> { robotScans++; yield visible; }
                case "senseNearbyMapInfos" -> {
                    mapScans++;
                    yield blocked.stream().map(tile -> new MapInfo(tile, false, null, true, false, 0, TrapType.NONE,
                            false)).toArray(MapInfo[]::new);
                }
                case "canSenseLocation" -> true;
                case "senseMapInfo" -> {
                    MapLocation tile = (MapLocation) args[0];
                    boolean wall = blocked.contains(tile);
                    yield new MapInfo(tile, !wall, null, wall, false, 0, TrapType.NONE, false);
                }
                case "canRemoveDirt" -> args[0].equals(diggable);
                case "removeDirt" -> {
                    assertEquals(diggable, args[0]);
                    diggable = null;
                    yield null;
                }
                case "adjacentLocation" -> me.add((Direction)args[0]);
                case "isActionReady" -> bitten == null;
                case "isMovementReady" -> moveReady;
                case "canMove" -> { moveChecks++; yield canMove((Direction) args[0]); }
                case "canMoveForward" -> canMove(facing);
                case "canTurn" -> turnReady;
                case "turn" -> {
                    assertTrue(turnReady);
                    facing = (Direction) args[0];
                    turnReady = false;
                    yield null;
                }
                case "move", "moveForward" -> {
                    Direction step = args == null ? facing : (Direction) args[0];
                    assertTrue(canMove(step));
                    me = me.add(step);
                    moveReady = false;
                    yield null;
                }
                case "canAttack" -> canBite((MapLocation) args[0]);
                case "attack" -> {
                    assertTrue(canBite((MapLocation) args[0]));
                    bitten = (MapLocation) args[0];
                    yield null;
                }
                case "canTransferCheese" -> canDeliver((MapLocation) args[0]);
                case "transferCheese" -> {
                    assertTrue(canDeliver((MapLocation) args[0]));
                    assertEquals(cheese, (int) args[1]);
                    cheese = 0;
                    yield null;
                }
                default -> throw new AssertionError(method.getName());
            });

    @Test
    public void scoutsCoverAllReflectionsButLeaveACourier() throws GameActionException {
        round = 5;
        assertTrue(Scout.isNeeded(rc));
        Scout scout = new Scout(rc);
        var goals = new java.util.HashSet<MapLocation>();
        for (int i = 0; i < 3; i++) {
            goals.add(scout.goal);
            scout.nextGoal(round);
        }
        assertEquals(java.util.Set.of(new MapLocation(38, 35), new MapLocation(38, 4),
                new MapLocation(6, 35)), goals);
        round = 8;
        assertFalse(Scout.isNeeded(rc));
    }

    private MapLocation goal(int spawnX, int spawnY, int route, boolean firstSearch) {
        return Scout.pickGoal(width, height, new MapLocation(spawnX, spawnY), route, firstSearch);
    }

    @Test
    public void scoutsGroupForFirstCrossingThenRecheckTheDiagonal() {
        for (int route = 0; route < 3; route++) {
            assertEquals(new MapLocation(42, 14), goal(2, 14, route, true));
            assertEquals(new MapLocation(42, route == 0 ? 25 : 14), goal(2, 14, route, false));
            assertEquals(new MapLocation(28, 3), goal(28, 36, route, true));
            assertEquals(new MapLocation(route == 0 ? 16 : 28, 3), goal(28, 36, route, false));
        }
    }

    @Test
    public void onlyLongRoutesMoreThanOneSightRadiusApartHaveADistantFlank() {
        assertFalse(Scout.hasDistantFlank(44, 44));
        assertFalse(Scout.hasDistantFlank(49, 44));
        assertTrue(Scout.hasDistantFlank(50, 44));
        assertTrue(Scout.hasDistantFlank(44, 50));
        assertFalse(Scout.hasDistantFlank(40, 55));
    }

    @Test
    public void longCrossingsKeepTheShortSideAndReinforceTheDiagonal() {
        width = 58;
        height = 56;
        assertEquals(new MapLocation(53, 49), goal(4, 6, 1, false));
        assertEquals(new MapLocation(4, 49), goal(4, 6, 2, false));
        assertEquals(new MapLocation(7, 53), goal(50, 53, 1, false));
        assertEquals(new MapLocation(7, 2), goal(50, 53, 2, false));
    }

    @Test
    public void scoutsKeepSeparateRoutesWhenBothMirrorsAreFar() {
        assertEquals(new MapLocation(42, 27), goal(2, 12, 0, true));
        assertEquals(new MapLocation(42, 12), goal(2, 12, 1, true));
        assertEquals(new MapLocation(2, 27), goal(2, 12, 2, true));
    }

    @Test
    public void shortMirrorScoutsJoinTheLongDiagonalApproach() {
        // The map is 45 by 40. Only the short reflection should change.
        assertEquals(new MapLocation(25, 36), goal(19, 3, 1, false));
        assertEquals(new MapLocation(19, 36), goal(19, 3, 2, false));
        assertEquals(new MapLocation(42, 23), goal(2, 16, 2, false));
    }

    @Test
    public void scoutReportsCenterAndBitesEdgeInSameTurn() throws GameActionException {
        MapLocation center = me.translate(3, 0);
        visible = new RobotInfo[] {robot(UnitType.RAT_KING, center)};
        new Scout(rc).raid(round);
        assertEquals(center.translate(-1, 0), bitten);
        assertEquals(Comms.KING_SIGNAL | center.x << 6 | center.y, signal);

        visible = new RobotInfo[0];
        calls = new Message[] {new Message(signal, 42, round, me)};
        Scout listener = new Scout(rc);
        listener.raid(round + 1);
        assertEquals(center, listener.sighting);
    }

    @Test
    public void rallyNeedsFoodAndOnlyAcknowledgesASuccessfulUpgrade() throws GameActionException {
        King king = new King(rc);
        round = King.RALLY_ROUND;
        king.planRally(home, round, 1800);
        assertEquals(0, shared[5]);
        king.supply.recentlyBroughtHome = 3 * Supply.RECENT_ROUNDS;
        king.planRally(home, round, 100);
        assertEquals(0, shared[5]);
        king.planRally(home, round, 2500);
        assertEquals("Income cannot feed two kings", 0, shared[5]);
        king.supply.recentlyBroughtHome = 6 * Supply.RECENT_ROUNDS;
        king.planRally(home, round, 1800);
        assertEquals("High recent income alone is insufficient", 0, shared[5]);
        king.planRally(home, round, 2500);
        assertNotEquals(0, shared[5]);
        me = new MapLocation(shared[5], shared[6]);
        assertTrue(rat.joinRally());
        assertFalse(upgraded);
        assertEquals(0, shared[7]);
        enoughRats = true;
        assertTrue(rat.joinRally());
        assertTrue(upgraded);
        assertEquals(Rat.State.SECOND_KING, rat.state);
        assertEquals(0, shared[5]);
        assertEquals(1, shared[7]);
        king.planRally(home, round + 1, 1800);
        assertTrue(king.hasSecondKing);
        assertNull(king.rally);
    }

    @Test
    public void shortScanCoversThePickupConeInAllEightDirections() throws GameActionException {
        for (Direction dir : Navigation.DIRECTIONS) {
            facing = dir;
            for (Direction offset : Direction.allDirections()) {
                food = me.add(offset);
                if (!inReach(food, GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED)) continue;
                cheese = 0;
                rat.collectCheese(round, 0);
                assertNull(food);
                assertEquals(GameConstants.CHEESE_SPAWN_AMOUNT, cheese);
            }
        }
    }

    @Test
    public void bitesKingRimFromEveryApproachWithinOneStep() throws GameActionException {
        MapLocation start = me;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                if (Math.max(Math.abs(dx), Math.abs(dy)) < 2) continue;
                me = start;
                bitten = null;
                moveReady = turnReady = true;
                MapLocation center = me.translate(dx, dy);
                facing = me.directionTo(center);
                visible = new RobotInfo[] {robot(UnitType.RAT_KING, center)};
                rat.act();
                assertNotNull("Missed king at " + center, bitten);
            }
        }
    }

    @Test
    public void bitesVisibleCornerWhenTurningIsOnCooldown() throws GameActionException {
        facing = Direction.NORTH;
        turnReady = false;
        visible = new RobotInfo[] {robot(UnitType.RAT_KING, me.translate(2, 0))};
        MapLocation corner = me.translate(1, 1);
        rat.act();
        assertEquals(corner, bitten);
    }

    @Test
    public void scoutFlanksAVisibleKingBehindAWallInEitherDirection() throws GameActionException {
        MapLocation start = me;
        for (int dy = -1; dy <= 1; dy++) blocked.add(start.translate(1, dy));
        for (int side : new int[] {-1, 1}) {
            me = start;
            Scout scout = new Scout(rc);
            moveReady = turnReady = true;
            facing = Direction.EAST;
            MapLocation center = start.translate(3, side);
            visible = new RobotInfo[] {new RobotInfo(1, Team.B, UnitType.RAT_KING, 100, center,
                    Direction.WEST, 1, 0, null)};
            scout.raid(round);
            assertEquals(start.translate(0, side), me);
            moveReady = turnReady = true;
            scout.raid(round + 1);
            assertEquals(start.translate(1, 2 * side), me);
            assertTrue(me.isAdjacentTo(Combat.nearestKingTile(me, center)));
            bitten = null;
        }
    }

    @Test
    public void permanentlyBlockedSitesAreCachedButAnOccupiedSiteIsRetried() throws GameActionException {
        King king = new King(rc);
        MapLocation site = me.translate(2, 1);
        king.sites = new MapLocation[] {site};
        king.fightOrBuild(me, null, 0, round, stock);
        assertEquals(1, king.sites.length);
        assertEquals(1, buildChecks);
        blocked.add(site);
        king.fightOrBuild(me, null, 0, round, stock);
        assertEquals(0, king.sites.length);
        king.fightOrBuild(me, null, 0, round, stock);
        assertEquals(2, buildChecks);
    }

    @Test
    public void courierAvoidsCatDuringDetour() throws GameActionException {
        checkDetour(false);
    }

    @Test
    public void courierRemembersCatWhileMovementIsOnCooldown() throws GameActionException {
        checkDetour(true);
    }

    private void checkDetour(boolean wait) throws GameActionException {
        cheese = 20;
        rat.nav.wallHeading = 5;
        MapLocation cat = me.translate(3, 0);
        visible = new RobotInfo[] {robot(UnitType.CAT, cat)};
        if (wait) {
            moveReady = false;
            rat.act();
            round++;
            visible = new RobotInfo[0];
            moveReady = true;
        }
        rat.act();
        assertTrue(Combat.catDistance(me, cat) > 9);
        assertEquals(-1, rat.nav.wallHeading);
        assertEquals(20, cheese);
    }

    @Test
    public void transfersToDiagonalCornerBeforeTakingAnotherStep() throws GameActionException {
        home = me.translate(3, 3);
        cheese = 20;
        rat.nav.wallHeading = 5;
        moveReady = false;
        rat.act();
        assertEquals(0, cheese);
        assertEquals(-1, rat.nav.wallHeading);
    }

    @Test
    public void returnTrailNeverCyclesOrBridgesAJump() {
        MapLocation a = me, b = a.add(Direction.NORTH), c = b.add(Direction.EAST);
        for (MapLocation p : new MapLocation[] {a, b, c, a, c, b}) rat.map.remember(p);
        assertEquals(Direction.CENTER, rat.map.wayBack(a));
        assertEquals(Direction.SOUTH, rat.map.wayBack(b));
        assertEquals(Direction.WEST, rat.map.wayBack(c));
        rat.map.remember(home);
        assertEquals(Direction.CENTER, rat.map.wayBack(home));
    }

    @Test
    public void courierChecksAnOpenShortcutOnlyOnce() throws GameActionException {
        MapLocation start = me;
        rat.map.remember(me.add(Direction.SOUTH));
        cheese = GameConstants.CHEESE_SPAWN_AMOUNT;
        rat.act();
        assertEquals(start.add(Direction.EAST), me);
        assertEquals(1, moveChecks);
    }

    @Test
    public void loadedRatTakesTheShortestWayAroundAWall() throws GameActionException {
        MapLocation start = me;
        for (int dy = -4; dy <= 1; dy++) {
            blocked.add(start.translate(2, dy));
        }
        cheese = 20;
        for (int step = 1; step <= 2; step++) {
            moveReady = turnReady = true;
            rat.act();
            assertEquals(start.translate(step, step), me);
        }
    }

    @Test
    public void wallsRuleOutSymmetries() {
        MapMemory map = new MapMemory(20, 20);
        map.update(new MapInfo[] {tile(3, 4, true), tile(3, 15, false)}, false);
        assertArrayEquals(new boolean[] {false, false, true}, map.ruledOut);
        map.update(new MapInfo[] {tile(16, 15, false)}, false);
        assertArrayEquals(new boolean[] {true, false, true}, map.ruledOut);
    }

    private static MapInfo tile(int x, int y, boolean wall) {
        return new MapInfo(new MapLocation(x, y), !wall, null, wall, false, 0, TrapType.NONE, false);
    }

    @Test
    public void returningRatStopsCollectingAfterALargePickup() throws GameActionException {
        food = me.add(facing);
        cheese = Rat.RETURN_LOAD;
        rat.collectCheese(round, 0);
        assertNotNull(food);
        assertEquals(Rat.RETURN_LOAD, cheese);
        assertEquals(0, mapScans);
    }

    @Test
    public void quietTurnsSkipScansButStillWalkAndWatchForFood() throws GameActionException {
        MapLocation start = me;
        round++;
        rat.act();
        assertEquals(start.add(Direction.EAST), me);
        assertEquals(0, robotScans);
        assertEquals(0, mapScans);
        round++;
        moveReady = true;
        food = me.add(facing);
        rat.act();
        assertNull(food);
        assertEquals(1, robotScans);
        assertTrue(cheese > 0);
    }

    @Test
    public void hungryForagersWidenTheSearchButCouriersSkipIt() throws GameActionException {
        round = 13;
        rat.collectCheese(round, 0);
        assertEquals(0, mapScans);
        rat.collectCheese(round, Comms.HUNGRY);
        assertEquals(1, mapScans);
        cheese = 20;
        rat.collectCheese(round, Comms.HUNGRY);
        assertEquals(1, mapScans);
    }

    @Test
    public void newDefenderHoldsTheFlankOfACorneredKing() throws GameActionException {
        MapLocation start = me;
        MapLocation cat = me.add(Direction.EAST);
        visible = new RobotInfo[] {robot(UnitType.CAT, cat)};
        shared[2] = Comms.CAT_ALERT | Comms.PINNED;
        shared[8] = cat.x;
        shared[9] = cat.y;
        assertFalse(Scout.isNeeded(rc));
        rat.act();
        assertEquals(start, me);
        assertEquals(cat, bitten);
        assertEquals(0, robotScans);
    }

    @Test
    public void guardUpgradeAccountsForBothKingsAndTheUpgradeFee() throws GameActionException {
        King king = new King(rc);
        round = King.ENDGAME;
        int cost = GameConstants.RAT_KING_UPGRADE_CHEESE_COST
                + (GameConstants.GAME_MAX_NUMBER_OF_ROUNDS - round) * GameConstants.RAT_KING_CHEESE_CONSUMPTION * 2;
        king.planRally(home, round, cost - 1);
        assertNull(king.rally);
        king.planRally(home, round, cost);
        assertNotNull(king.rally);
    }

    @Test
    public void catDistanceAgreesWithAllFourBodyTiles() {
        MapLocation cat = me;
        for (int x = -4; x <= 5; x++) {
            for (int y = -4; y <= 5; y++) {
                MapLocation point = cat.translate(x, y);
                int distance = Integer.MAX_VALUE;
                for (MapLocation tile : UnitType.CAT.getAllTypeLocations(cat)) {
                    distance = Math.min(distance, point.distanceSquaredTo(tile));
                }
                assertEquals(distance, Combat.catDistance(point, cat));
            }
        }
    }

    @Test
    public void kingChecksTheEntireEscapeEdgeBeforeDigging() throws GameActionException {
        King king = new King(rc);
        MapLocation cat = me.translate(0, 2);
        diggable = me.translate(0, -2);
        blocked.add(me.translate(1, -2));
        assertFalse(king.clearEscape(me, cat));
        assertNotNull(diggable);
        blocked.clear();
        assertTrue(king.clearEscape(me, cat));
        assertNull(diggable);
        assertFalse(king.clearEscape(me, cat));
    }

    @Test
    public void kingDoesNotDigTowardTheCat() throws GameActionException {
        King king = new King(rc);
        diggable = me.translate(0, 2);
        assertFalse(king.clearEscape(me, me.translate(0, 3)));
        assertNotNull(diggable);
    }

    @Test
    public void longSupplyLinesBroadenTheSearchWithoutExtraDigging() {
        Supply supply = new Supply(rc, true);
        dirt = Supply.TUNNEL_DIRT / 2;
        int round = Supply.RECENT_ROUNDS;
        int stock = Supply.UPKEEP + 1;
        assertEquals(Comms.HUNGRY, supply.flags(round, stock));
        supply.recentlyBroughtHome = Supply.CRITICAL;
        assertEquals(0, supply.flags(round, stock));
    }

    @Test
    public void earlyProbeRespectsIncomeAndUpkeep() {
        Supply supply = new Supply(rc, false);
        int start = Supply.RECENT_ROUNDS;
        int funds = Supply.UPKEEP + 1;
        dirt = Supply.TUNNEL_DIRT / 2;
        assertEquals(0, supply.flags(start - 1, funds));
        assertEquals(Comms.TUNNEL, supply.flags(start, funds));
        assertEquals(Comms.HUNGRY, supply.flags(start, Supply.UPKEEP));
        assertEquals(0, supply.flags(Supply.FED_CHECK_ROUND, funds));
        supply.recentlyBroughtHome = Supply.CRITICAL;
        assertEquals(0, supply.flags(start, funds));
    }

    @Test
    public void stalledTunnelsGetASeparateDigBudget() {
        Supply supply = new Supply(rc, false);
        dirt = Supply.TUNNEL_DIRT;
        int window = Supply.RECENT_ROUNDS;
        int reserve = Supply.UPKEEP;
        assertEquals(0, supply.flags(window - 1, reserve + 1));
        assertEquals(Comms.HUNGRY | Comms.TUNNEL,
                supply.flags(window, reserve + 1));
        assertEquals(Comms.HUNGRY, supply.flags(window, reserve));
        assertEquals(0, supply.flags(window, Navigation.DIG_RESERVE));
        supply.recentlyBroughtHome = Supply.CRITICAL;
        assertEquals(0, supply.flags(window, reserve + 1));
    }

    @Test
    public void woundedKingWidensCombatSearchWithoutFundingMoreTunnels() {
        Supply supply = new Supply(rc, false);
        dirt = 2 * Supply.TUNNEL_DIRT;
        cooperating = false;
        int now = 2 * Supply.RECENT_ROUNDS;
        assertEquals(0, supply.flags(now, Supply.UPKEEP + 1));
        health -= GameConstants.CAT_SCRATCH_DAMAGE;
        assertEquals(Comms.HUNGRY, supply.flags(now, Supply.UPKEEP + 1));
        supply.recentlyBroughtHome = Supply.CRITICAL;
        assertEquals(0, supply.flags(now, Supply.UPKEEP + 1));
        assertEquals(Comms.HUNGRY,
                supply.flags(now, Supply.CRITICAL - 1));
    }

    @Test
    public void healthySupplyRestoresNormalExploration() {
        Supply supply = new Supply(rc, false);
        dirt = Supply.TUNNEL_DIRT;
        supply.recentlyBroughtHome = Supply.UPKEEP;
        assertEquals(Comms.FED | Comms.TUNNEL,
                supply.flags(Supply.FED_CHECK_ROUND, Navigation.DIG_RESERVE + 1));
        cooperating = false;
        assertEquals(Comms.FED, supply.flags(Supply.FED_CHECK_ROUND, stock));
    }

    @Test
    public void scarceGlobalCheeseIsReservedWhileLoadedRatsCanStillDig() {
        stock = 300;
        assertFalse(rat.nav.canFundDig());
        cheese = GameConstants.DIG_DIRT_CHEESE_COST;
        assertTrue(rat.nav.canFundDig());
    }

    @Test
    public void ratNextToAWallCanStepSidewaysToClearTheKing() throws GameActionException {
        home = me.add(Direction.WEST).add(Direction.WEST);
        for (int y = -1; y <= 1; y++) blocked.add(me.translate(1, y));
        MapLocation start = me;
        rat.nav.makeWay(home);
        assertEquals(start.x, me.x);
        assertEquals(1, Math.abs(me.y - start.y));
    }
}
