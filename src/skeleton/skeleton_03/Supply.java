package skeleton.skeleton_03;

import battlecode.common.*;

/** Our king's view of how much cheese comes in, and what the rats should do about it. */
public class Supply {
    public static final int RECENT_ROUNDS = 200;
    /** What our king eats in that time. */
    public static final int UPKEEP = GameConstants.RAT_KING_CHEESE_CONSUMPTION * RECENT_ROUNDS;
    public static final int CRITICAL = UPKEEP / 4;
    public static final int FED_CHECK_ROUND = 500;
    public static final int TUNNEL_DIRT = 80;

    private final RobotController rc;
    private final boolean distantFlank;
    // How much our cheese grew in each recent round, after any spending that round
    private final int[] broughtHome = new int[RECENT_ROUNDS];
    public int recentlyBroughtHome; // the sum of broughtHome
    private int lastCheese = Integer.MAX_VALUE;

    public Supply(RobotController rc, boolean distantFlank) {
        this.rc = rc;
        this.distantFlank = distantFlank;
    }

    /** Call this once per round. */
    public void update(int round, int cheese) {
        int gained = Math.max(0, cheese - lastCheese);
        if (gained > 0 || recentlyBroughtHome != 0) {
            int slot = round % RECENT_ROUNDS;
            recentlyBroughtHome += gained - broughtHome[slot];
            broughtHome[slot] = gained;
        }
        lastCheese = cheese;
    }

    /**
     * Any of FED, TUNNEL and HUNGRY from Comms. The dirt we own measures how much we have dug. It does not
     * tell us whether a cheese mine is reachable.
     */
    public int flags(int round, int cheese) {
        if (round >= FED_CHECK_ROUND && recentlyBroughtHome >= UPKEEP) {
            return cheese > Navigation.DIG_RESERVE && rc.getDirt() >= TUNNEL_DIRT && rc.isCooperation()
                    ? Comms.FED | Comms.TUNNEL : Comms.FED;
        }
        if (cheese >= Navigation.DIG_RESERVE) {
            return 0;
        }
        if (cheese < CRITICAL) {
            return Comms.HUNGRY;
        }
        int dirt = rc.getDirt();
        if (dirt == 0) {
            return Comms.HUNGRY;
        }
        if (dirt < TUNNEL_DIRT / 2 || round < RECENT_ROUNDS || recentlyBroughtHome >= CRITICAL) {
            return 0;
        }
        if (dirt < TUNNEL_DIRT) {
            // Before normal production, let one explorer in four try a passage if the first digs yielded
            // little food. Keep enough cheese for the king.
            if (round >= FED_CHECK_ROUND) {
                return 0;
            }
            // A distant worker may still be several turns from home, so search more widely close by before
            // spending more on a long route
            return distantFlank || cheese <= UPKEEP ? Comms.HUNGRY : Comms.TUNNEL;
        }
        if (rc.isCooperation()) {
            return cheese > UPKEEP ? Comms.HUNGRY | Comms.TUNNEL : Comms.HUNGRY;
        }
        // A wounded king has less time to survive a shortage in combat
        return rc.getHealth() < UnitType.RAT_KING.health ? Comms.HUNGRY : 0;
    }
}
