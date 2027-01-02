package rcCanWin_v11;

import battlecode.common.*;
import skeleton.skeleton_02.*;

/**
 * v10, but better at the race that decides most games: which king dies first. Two good bots attack each other
 * at the same time, and v10 lost that race with more than 1000 cheese unspent. v11 spends it on more rats at
 * the start, on defenders when enemies arrive, and on stronger bites. Everything else is in skeleton_02.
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
            return new RichKing(rc);
        }
        return Scout.isNeeded(rc) ? new StrongScout(rc) : new Rat(rc);
    }

    static class RichKing extends King {
        /** v10 keeps 1800 here. With 1200, too little was left on maps where our scouts cannot get through. */
        static final int START_RESERVE = 1500;
        static final int DEFENSE_RESERVE = 800;
        /** After this the race is over, and the cheese has to last until the end. */
        static final int RACE_ROUNDS = 300;

        RichKing(RobotController rc) throws GameActionException {
            super(rc);
        }

        @Override
        protected int reserve(int round, int flags) throws GameActionException {
            if (rally == null && round < RACE_ROUNDS
                    && rc.senseNearbyRobots(-1, rc.getTeam().opponent()).length > 0) {
                return DEFENSE_RESERVE;
            }
            if (rally == null && round <= Scout.OPENING_ROUNDS) {
                return START_RESERVE;
            }
            return super.reserve(round, flags);
        }

        /** 16 damage instead of 10, so a rat dies after 7 bites instead of 10. */
        @Override
        protected int biteCheese() {
            return rc.getGlobalCheese() > 600 ? 26 : 0;
        }
    }

    static class StrongScout extends Scout {
        /** Not for bites, so our king can still eat if the attack fails. */
        static final int KEEP = 300;

        StrongScout(RobotController rc) throws GameActionException {
            super(rc);
        }

        /** The strongest bite that we can pay for again and again until the enemy king is dead. */
        @Override
        protected int biteCheese(RobotInfo king) {
            int cheese = rc.getGlobalCheese();
            if (cheese <= 200) {
                return 0;
            }
            int best = 2;
            for (int extra = 3; extra <= 12; extra++) {
                int price = (extra - 1) * (extra - 1) + 1; // the cheapest way to get this much extra damage
                int bites = (king.health + 9 + extra) / (10 + extra);
                if (bites * price > cheese - KEEP) {
                    break;
                }
                best = price;
            }
            return best;
        }
    }
}
