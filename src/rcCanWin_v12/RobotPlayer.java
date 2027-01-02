package rcCanWin_v12;

import battlecode.common.*;
import skeleton.skeleton_03.*;

/**
 * v11, but rats remember every wall they see and plan the shortest way around them, instead of following walls.
 * Scouts also rule out wrong guesses about where the enemy king is, and spread out around him when they attack.
 * All of it is in skeleton_03, so this file only starts the right class for each robot.
 */
public class RobotPlayer {
    public static void run(RobotController rc) {
        Robot robot = null;
        while (true) {
            try {
                if (robot == null) {
                    robot = create(rc);
                }
                robot.act();
            } catch (Exception e) {
                // Without this, one bug kills the robot
                e.printStackTrace();
            }
            Clock.yield();
        }
    }

    static Robot create(RobotController rc) throws GameActionException {
        if (rc.getType() == UnitType.RAT_KING) {
            return new King(rc);
        }
        return Scout.isNeeded(rc) ? new Scout(rc) : new Rat(rc);
    }
}
