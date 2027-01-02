package skeleton.skeleton_01;

import battlecode.common.*;

/** Where the engine starts every robot. Picks the class for its type and calls it once per turn. */
public class RobotPlayer {
    public static void run(RobotController rc) {
        Robot robot = create(rc);
        while (true) {
            try {
                robot.takeTurn();
            } catch (Exception e) {
                // Without this, one bug kills the robot
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    /** 2027: one line per robot type. */
    public static Robot create(RobotController rc) {
        if (rc.getType() == UnitType.RAT_KING) {
            return new King(rc);
        }
        return new Rat(rc);
    }
}
