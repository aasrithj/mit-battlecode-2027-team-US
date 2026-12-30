package rcCanWin_v10;

import battlecode.common.*;

/** Where the engine starts every robot. Picks the class for its type and calls it once per turn. */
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
