package mybot_v10;

import battlecode.common.*;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class RobotPlayerTest {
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

    @Before
    public void resetRoute() throws GameActionException {
        shared[3] = 6;
        shared[4] = 4;
        RobotPlayer.initRaid(rc);
        RobotPlayer.previous = null;
        RobotPlayer.exploreSteps = 0;
        RobotPlayer.midfield = null;
        RobotPlayer.distantFlank = false;
        RobotPlayer.clearRoute();
        RobotPlayer.lastEnemy = null;
        RobotPlayer.lastCat = null;
        RobotPlayer.guard = false;
        RobotPlayer.raidUntil = RobotPlayer.sightingUntil = 0;
        RobotPlayer.rally = null;
        RobotPlayer.rallyAttempt = RobotPlayer.rallyStart = 0;
        RobotPlayer.hasGuard = false;
        RobotPlayer.sites = null;
        RobotPlayer.watchUntil = 0;
        RobotPlayer.recentlyBroughtHome = 0;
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
                case "senseNearbyMapInfos" -> { mapScans++; yield new MapInfo[0]; }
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
        RobotPlayer.initRaid(rc);
        var goals = new java.util.HashSet<MapLocation>();
        for (int i = 0; i < 3; i++) {
            goals.add(RobotPlayer.goal);
            RobotPlayer.nextGoal(rc, round);
        }
        assertEquals(java.util.Set.of(new MapLocation(38, 35), new MapLocation(38, 4),
                new MapLocation(6, 35)), goals);
        RobotPlayer.raidUntil = 0;
        round = 8;
        RobotPlayer.initRaid(rc);
        assertEquals(0, RobotPlayer.raidUntil);
    }

    @Test
    public void scoutsGroupForFirstCrossingThenRecheckTheDiagonal() {
        RobotPlayer.raidUntil = round + RobotPlayer.RAID_LENGTH;
        for (int route = 0; route < 3; route++) {
            RobotPlayer.spawn = new MapLocation(2, 14);
            RobotPlayer.route = route;
            RobotPlayer.nextGoal(rc, round);
            assertEquals(new MapLocation(42, 14), RobotPlayer.goal);
            RobotPlayer.route = route;
            RobotPlayer.nextGoal(rc, round + 1);
            assertEquals(new MapLocation(42, route == 0 ? 25 : 14), RobotPlayer.goal);

            RobotPlayer.spawn = new MapLocation(28, 36);
            RobotPlayer.route = route;
            RobotPlayer.nextGoal(rc, round);
            assertEquals(new MapLocation(28, 3), RobotPlayer.goal);
            RobotPlayer.route = route;
            RobotPlayer.nextGoal(rc, round + 1);
            assertEquals(new MapLocation(route == 0 ? 16 : 28, 3), RobotPlayer.goal);
        }
    }

    @Test
    public void onlyLongRoutesMoreThanOneSightRadiusApartHaveADistantFlank() {
        assertFalse(RobotPlayer.hasDistantFlank(44, 44));
        assertFalse(RobotPlayer.hasDistantFlank(49, 44));
        assertTrue(RobotPlayer.hasDistantFlank(50, 44));
        assertTrue(RobotPlayer.hasDistantFlank(44, 50));
        assertFalse(RobotPlayer.hasDistantFlank(40, 55));
    }

    @Test
    public void longCrossingsKeepTheShortSideAndReinforceTheDiagonal() {
        width = 58;
        height = 56;
        RobotPlayer.spawn = new MapLocation(4, 6);
        RobotPlayer.route = 1;
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(53, 49), RobotPlayer.goal);
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(4, 49), RobotPlayer.goal);

        RobotPlayer.spawn = new MapLocation(50, 53);
        RobotPlayer.route = 1;
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(7, 53), RobotPlayer.goal);
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(7, 2), RobotPlayer.goal);
    }

    @Test
    public void scoutsKeepSeparateRoutesWhenBothMirrorsAreFar() {
        RobotPlayer.raidUntil = round + RobotPlayer.RAID_LENGTH;
        RobotPlayer.spawn = new MapLocation(2, 12);
        RobotPlayer.route = 0;
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(42, 27), RobotPlayer.goal);
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(42, 12), RobotPlayer.goal);
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(2, 27), RobotPlayer.goal);
    }

    @Test
    public void shortMirrorScoutsJoinTheLongDiagonalApproach() {
        // The map is 45 by 40. Only the short reflection should change.
        RobotPlayer.spawn = new MapLocation(19, 3);
        RobotPlayer.route = 1;
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(25, 36), RobotPlayer.goal);
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(19, 36), RobotPlayer.goal);
        RobotPlayer.spawn = new MapLocation(2, 16);
        RobotPlayer.route = 2;
        RobotPlayer.nextGoal(rc, round);
        assertEquals(new MapLocation(42, 23), RobotPlayer.goal);
    }

    @Test
    public void scoutReportsCenterAndBitesEdgeInSameTurn() throws GameActionException {
        RobotPlayer.initRaid(rc);
        MapLocation center = me.translate(3, 0);
        visible = new RobotInfo[] {robot(UnitType.RAT_KING, center)};
        RobotPlayer.raid(rc, round);
        assertEquals(center.translate(-1, 0), bitten);
        assertEquals(RobotPlayer.KING_SIGNAL | center.x << 6 | center.y, signal);
        visible = new RobotInfo[0];
        RobotPlayer.sightingUntil = 0;
        RobotPlayer.sighting = null;
        calls = new Message[] {new Message(signal, 42, round, me)};
        RobotPlayer.raid(rc, round + 1);
        assertEquals(center, RobotPlayer.sighting);
    }

    @Test
    public void rallyNeedsFoodAndOnlyAcknowledgesASuccessfulUpgrade() throws GameActionException {
        round = RobotPlayer.RALLY_ROUND;
        RobotPlayer.planRally(rc, home, round, 1800);
        assertEquals(0, shared[5]);
        RobotPlayer.recentlyBroughtHome = 3 * RobotPlayer.RECENT_ROUNDS;
        RobotPlayer.planRally(rc, home, round, 100);
        assertEquals(0, shared[5]);
        RobotPlayer.planRally(rc, home, round, 2500);
        assertEquals("Income cannot feed two kings", 0, shared[5]);
        RobotPlayer.recentlyBroughtHome = 6 * RobotPlayer.RECENT_ROUNDS;
        RobotPlayer.planRally(rc, home, round, 1800);
        assertEquals("High recent income alone is insufficient", 0, shared[5]);
        RobotPlayer.planRally(rc, home, round, 2500);
        assertNotEquals(0, shared[5]);
        me = new MapLocation(shared[5], shared[6]);
        assertTrue(RobotPlayer.joinRally(rc, me));
        assertFalse(upgraded);
        assertEquals(0, shared[7]);
        enoughRats = true;
        assertTrue(RobotPlayer.joinRally(rc, me));
        assertTrue(upgraded && RobotPlayer.guard);
        assertEquals(0, shared[5]);
        assertEquals(1, shared[7]);
        RobotPlayer.planRally(rc, home, round + 1, 1800);
        assertTrue(RobotPlayer.hasGuard);
        assertNull(RobotPlayer.rally);
    }

    @Test
    public void shortScanCoversThePickupConeInAllEightDirections() throws GameActionException {
        for (Direction dir : RobotPlayer.directions) {
            facing = dir;
            for (Direction offset : Direction.allDirections()) {
                food = me.add(offset);
                if (!inReach(food, GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED)) continue;
                cheese = 0;
                RobotPlayer.collectCheese(rc, me, round, 0);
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
                RobotPlayer.runBaby(rc);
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
        RobotPlayer.runBaby(rc);
        assertEquals(corner, bitten);
    }

    @Test
    public void scoutFlanksAVisibleKingBehindAWallInEitherDirection() throws GameActionException {
        MapLocation start = me;
        RobotPlayer.initRaid(rc);
        for (int dy = -1; dy <= 1; dy++) blocked.add(start.translate(1, dy));
        for (int side : new int[] {-1, 1}) {
            me = start;
            RobotPlayer.clearRoute();
            moveReady = turnReady = true;
            facing = Direction.EAST;
            MapLocation center = start.translate(3, side);
            visible = new RobotInfo[] {new RobotInfo(1, Team.B, UnitType.RAT_KING, 100, center,
                    Direction.WEST, 1, 0, null)};
            RobotPlayer.raid(rc, round);
            assertEquals(start.translate(0, side), me);
            moveReady = turnReady = true;
            RobotPlayer.raid(rc, round + 1);
            assertEquals(start.translate(1, 2 * side), me);
            assertTrue(me.isAdjacentTo(RobotPlayer.nearestKingTile(me, center)));
            bitten = null;
        }
    }

    @Test
    public void permanentlyBlockedSitesAreCachedButAnOccupiedSiteIsRetried() throws GameActionException {
        MapLocation site = me.translate(2, 1);
        RobotPlayer.sites = new MapLocation[] {site};
        RobotPlayer.kingAction(rc, me, null, 0, round, stock);
        assertEquals(1, RobotPlayer.sites.length);
        assertEquals(1, buildChecks);
        blocked.add(site);
        RobotPlayer.kingAction(rc, me, null, 0, round, stock);
        assertEquals(0, RobotPlayer.sites.length);
        RobotPlayer.kingAction(rc, me, null, 0, round, stock);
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
        RobotPlayer.wallHeading = 5;
        RobotPlayer.retrace = true;
        MapLocation cat = me.translate(3, 0);
        visible = new RobotInfo[] {robot(UnitType.CAT, cat)};
        if (wait) {
            moveReady = false;
            RobotPlayer.runBaby(rc);
            round++;
            visible = new RobotInfo[0];
            moveReady = true;
        }
        RobotPlayer.runBaby(rc);
        assertTrue(RobotPlayer.catDistance(me, cat) > 9);
        assertEquals(-1, RobotPlayer.wallHeading);
        assertFalse(RobotPlayer.retrace);
        assertEquals(20, cheese);
    }

    @Test
    public void transfersToDiagonalCornerBeforeTakingAnotherStep() throws GameActionException {
        home = me.translate(3, 3);
        cheese = 20;
        RobotPlayer.wallHeading = 5;
        RobotPlayer.retrace = true;
        moveReady = false;
        RobotPlayer.runBaby(rc);
        assertEquals(0, cheese);
        assertEquals(-1, RobotPlayer.wallHeading);
        assertFalse(RobotPlayer.retrace);
    }

    @Test
    public void returnTrailNeverCyclesOrBridgesAJump() {
        MapLocation a = me, b = a.add(Direction.NORTH), c = b.add(Direction.EAST);
        for (MapLocation p : new MapLocation[] {a, b, c, a, c, b}) RobotPlayer.remember(p);
        assertEquals(Direction.CENTER, RobotPlayer.trail[a.y][a.x]);
        assertEquals(Direction.SOUTH, RobotPlayer.trail[b.y][b.x]);
        assertEquals(Direction.WEST, RobotPlayer.trail[c.y][c.x]);
        RobotPlayer.remember(home);
        assertEquals(Direction.CENTER, RobotPlayer.trail[home.y][home.x]);
    }

    @Test
    public void courierChecksAnOpenShortcutOnlyOnce() throws GameActionException {
        MapLocation start = me;
        RobotPlayer.remember(me.add(Direction.SOUTH));
        cheese = GameConstants.CHEESE_SPAWN_AMOUNT;
        RobotPlayer.runBaby(rc);
        assertEquals(start.add(Direction.EAST), me);
        assertEquals(1, moveChecks);
        assertFalse(RobotPlayer.retrace);
    }

    @Test
    public void loadedRatRetracesAnOpenPassageWhenTheShortcutIsBlocked() throws GameActionException {
        MapLocation opening = me.add(Direction.SOUTH);
        RobotPlayer.remember(opening);
        blocked.add(me.add(Direction.EAST));
        cheese = 20;
        RobotPlayer.runBaby(rc);
        assertEquals(opening, me);
        assertTrue(RobotPlayer.retrace);
        assertEquals(0, mapScans);
    }

    @Test
    public void returningRatStopsCollectingAfterALargePickup() throws GameActionException {
        food = me.add(facing);
        cheese = RobotPlayer.RETURN_LOAD;
        RobotPlayer.collectCheese(rc, me, round, 0);
        assertNotNull(food);
        assertEquals(RobotPlayer.RETURN_LOAD, cheese);
        assertEquals(0, mapScans);
    }

    @Test
    public void quietTurnsSkipScansButStillWalkAndWatchForFood() throws GameActionException {
        MapLocation start = me;
        round++;
        RobotPlayer.runBaby(rc);
        assertEquals(start.add(Direction.EAST), me);
        assertEquals(0, robotScans);
        assertEquals(0, mapScans);
        round++;
        moveReady = true;
        food = me.add(facing);
        RobotPlayer.runBaby(rc);
        assertNull(food);
        assertEquals(1, robotScans);
        assertTrue(cheese > 0);
    }

    @Test
    public void hungryForagersWidenTheSearchButCouriersSkipIt() throws GameActionException {
        round = 13;
        RobotPlayer.collectCheese(rc, me, round, 0);
        assertEquals(0, mapScans);
        RobotPlayer.collectCheese(rc, me, round, RobotPlayer.HUNGRY);
        assertEquals(1, mapScans);
        cheese = 20;
        RobotPlayer.collectCheese(rc, me, round, RobotPlayer.HUNGRY);
        assertEquals(1, mapScans);
    }

    @Test
    public void newDefenderHoldsTheFlankOfACorneredKing() throws GameActionException {
        MapLocation start = me;
        MapLocation cat = me.add(Direction.EAST);
        visible = new RobotInfo[] {robot(UnitType.CAT, cat)};
        shared[2] = RobotPlayer.CAT_ALERT | RobotPlayer.PINNED;
        shared[8] = cat.x;
        shared[9] = cat.y;
        RobotPlayer.initRaid(rc);
        assertEquals(0, RobotPlayer.raidUntil);
        RobotPlayer.runBaby(rc);
        assertEquals(start, me);
        assertEquals(cat, bitten);
        assertEquals(0, robotScans);
    }

    @Test
    public void guardUpgradeAccountsForBothKingsAndTheUpgradeFee() throws GameActionException {
        round = RobotPlayer.ENDGAME;
        int cost = GameConstants.RAT_KING_UPGRADE_CHEESE_COST
                + (GameConstants.GAME_MAX_NUMBER_OF_ROUNDS - round) * GameConstants.RAT_KING_CHEESE_CONSUMPTION * 2;
        RobotPlayer.planRally(rc, home, round, cost - 1);
        assertNull(RobotPlayer.rally);
        RobotPlayer.planRally(rc, home, round, cost);
        assertNotNull(RobotPlayer.rally);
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
                assertEquals(distance, RobotPlayer.catDistance(point, cat));
            }
        }
    }

    @Test
    public void kingChecksTheEntireEscapeEdgeBeforeDigging() throws GameActionException {
        MapLocation cat = me.translate(0, 2);
        diggable = me.translate(0, -2);
        blocked.add(me.translate(1, -2));
        assertFalse(RobotPlayer.clearEscape(rc, me, cat));
        assertNotNull(diggable);
        blocked.clear();
        assertTrue(RobotPlayer.clearEscape(rc, me, cat));
        assertNull(diggable);
        assertFalse(RobotPlayer.clearEscape(rc, me, cat));
    }

    @Test
    public void kingDoesNotDigTowardTheCat() throws GameActionException {
        diggable = me.translate(0, 2);
        assertFalse(RobotPlayer.clearEscape(rc, me, me.translate(0, 3)));
        assertNotNull(diggable);
    }

    @Test
    public void longSupplyLinesBroadenTheSearchWithoutExtraDigging() {
        RobotPlayer.distantFlank = true;
        dirt = RobotPlayer.TUNNEL_DIRT / 2;
        int round = RobotPlayer.RECENT_ROUNDS;
        int stock = RobotPlayer.UPKEEP + 1;
        assertEquals(RobotPlayer.HUNGRY, RobotPlayer.supplyFlags(rc, round, stock));
        RobotPlayer.recentlyBroughtHome = RobotPlayer.CRITICAL;
        assertEquals(0, RobotPlayer.supplyFlags(rc, round, stock));
    }

    @Test
    public void earlyProbeRespectsIncomeAndUpkeep() {
        int start = RobotPlayer.RECENT_ROUNDS;
        int funds = RobotPlayer.UPKEEP + 1;
        dirt = RobotPlayer.TUNNEL_DIRT / 2;
        assertEquals(0, RobotPlayer.supplyFlags(rc, start - 1, funds));
        assertEquals(RobotPlayer.TUNNEL, RobotPlayer.supplyFlags(rc, start, funds));
        assertEquals(RobotPlayer.HUNGRY, RobotPlayer.supplyFlags(rc, start, RobotPlayer.UPKEEP));
        assertEquals(0, RobotPlayer.supplyFlags(rc, RobotPlayer.FED_CHECK_ROUND, funds));
        RobotPlayer.recentlyBroughtHome = RobotPlayer.CRITICAL;
        assertEquals(0, RobotPlayer.supplyFlags(rc, start, funds));
    }

    @Test
    public void stalledTunnelsGetASeparateDigBudget() {
        dirt = RobotPlayer.TUNNEL_DIRT;
        int window = RobotPlayer.RECENT_ROUNDS;
        int reserve = RobotPlayer.UPKEEP;
        assertEquals(0, RobotPlayer.supplyFlags(rc, window - 1, reserve + 1));
        assertEquals(RobotPlayer.HUNGRY | RobotPlayer.TUNNEL,
                RobotPlayer.supplyFlags(rc, window, reserve + 1));
        assertEquals(RobotPlayer.HUNGRY, RobotPlayer.supplyFlags(rc, window, reserve));
        assertEquals(0, RobotPlayer.supplyFlags(rc, window, RobotPlayer.DIG_RESERVE));
        RobotPlayer.recentlyBroughtHome = RobotPlayer.CRITICAL;
        assertEquals(0, RobotPlayer.supplyFlags(rc, window, reserve + 1));
    }

    @Test
    public void woundedKingWidensCombatSearchWithoutFundingMoreTunnels() {
        dirt = 2 * RobotPlayer.TUNNEL_DIRT;
        cooperating = false;
        int now = 2 * RobotPlayer.RECENT_ROUNDS;
        assertEquals(0, RobotPlayer.supplyFlags(rc, now, RobotPlayer.UPKEEP + 1));
        health -= GameConstants.CAT_SCRATCH_DAMAGE;
        assertEquals(RobotPlayer.HUNGRY, RobotPlayer.supplyFlags(rc, now, RobotPlayer.UPKEEP + 1));
        RobotPlayer.recentlyBroughtHome = RobotPlayer.CRITICAL;
        assertEquals(0, RobotPlayer.supplyFlags(rc, now, RobotPlayer.UPKEEP + 1));
        assertEquals(RobotPlayer.HUNGRY,
                RobotPlayer.supplyFlags(rc, now, RobotPlayer.CRITICAL - 1));
    }

    @Test
    public void healthySupplyRestoresNormalExploration() {
        dirt = RobotPlayer.TUNNEL_DIRT;
        RobotPlayer.recentlyBroughtHome = RobotPlayer.UPKEEP;
        assertEquals(RobotPlayer.FED | RobotPlayer.TUNNEL,
                RobotPlayer.supplyFlags(rc, RobotPlayer.FED_CHECK_ROUND, RobotPlayer.DIG_RESERVE + 1));
        cooperating = false;
        assertEquals(RobotPlayer.FED, RobotPlayer.supplyFlags(rc, RobotPlayer.FED_CHECK_ROUND, stock));
    }

    @Test
    public void scarceGlobalCheeseIsReservedWhileLoadedRatsCanStillDig() {
        stock = 300;
        assertFalse(RobotPlayer.canFundDig(rc));
        cheese = GameConstants.DIG_DIRT_CHEESE_COST;
        assertTrue(RobotPlayer.canFundDig(rc));
    }

    @Test
    public void ratNextToAWallCanStepSidewaysToClearTheKing() throws GameActionException {
        home = me.add(Direction.WEST).add(Direction.WEST);
        for (int y = -1; y <= 1; y++) blocked.add(me.translate(1, y));
        MapLocation start = me;
        RobotPlayer.makeWayForKing(rc, me, home);
        assertEquals(start.x, me.x);
        assertEquals(1, Math.abs(me.y - start.y));
    }
}
