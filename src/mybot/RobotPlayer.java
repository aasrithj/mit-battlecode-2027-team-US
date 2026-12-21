package mybot;

import battlecode.common.*;
import java.util.Random;

public class RobotPlayer {
    static int turnCount = 0;
    static int ratsBuilt = 0;
    static final Random rng = new Random(6147);

    static final Direction[] directions = {
        Direction.NORTH,
        Direction.NORTHEAST,
        Direction.EAST,
        Direction.SOUTHEAST,
        Direction.SOUTH,
        Direction.SOUTHWEST,
        Direction.WEST,
        Direction.NORTHWEST,
    };

    @SuppressWarnings("unused")
    public static void run(RobotController rc) throws GameActionException {
        while (true) {
            turnCount += 1;
            try {
                // 1. Pick up any adjacent cheese
                for (MapInfo tile : rc.senseNearbyMapInfos()) {
                    if (tile.getCheeseAmount() > 0 && rc.canPickUpCheese(tile.getMapLocation())) {
                        rc.pickUpCheese(tile.getMapLocation());
                    }
                }

                // 2. Attack any nearby enemy rats or enemy Rat King
                for (RobotInfo robot : rc.senseNearbyRobots()) {
                    if (robot.getTeam() != rc.getTeam() && robot.getTeam() != Team.NEUTRAL) {
                        if (rc.canAttack(robot.getLocation())) {
                            rc.attack(robot.getLocation());
                            break;
                        }
                    }
                }

                // 3. Rat King builds up to 4 baby rats to gather cheese and fight
                if (rc.getType() == UnitType.RAT_KING && ratsBuilt < 4) {
                    for (MapLocation loc : rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), 8)) {
                        if (rc.canBuildRat(loc)) {
                            rc.buildRat(loc);
                            ratsBuilt++;
                            break;
                        }
                    }
                }

                // 4. Keep exact original movement so our Rat King never gets cornered
                if (rc.canMoveForward()) {
                    rc.moveForward();
                } else {
                    Direction dir = directions[rng.nextInt(8)];
                    if (rc.canTurn(dir)) {
                        rc.turn(dir);
                    }
                }
            } catch (GameActionException e) {
                e.printStackTrace();
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }
}
