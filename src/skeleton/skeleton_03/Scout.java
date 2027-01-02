package skeleton.skeleton_03;

import battlecode.common.*;

/** A rat that first looks for the enemy king and attacks him, and becomes a normal rat after a while. */
public class Scout extends Rat {
    public static final int OPENING_ROUNDS = 20;
    public static final int RAID_LENGTH = 190;
    public static final int KING_VISION = 5;
    /** Even the closest mirror image of our spawn then needs two full opening windows of travel. */
    public static final int LONG_CROSSING = 2 * OPENING_ROUNDS;
    /** How long we believe that the enemy king is where someone saw him. */
    public static final int SIGHTING_ROUNDS = 6;

    /** Not for bites, so our king can still eat if the attack fails. */
    public static final int KEEP = 300;

    private final MapLocation spawn; // where our king started
    protected final int raidUntil;
    protected int route; // which of the three map symmetries we try next
    protected MapLocation goal; // where the enemy king may be
    private int searchUntil;
    protected MapLocation sighting; // where the enemy king was seen last
    private int sightingUntil;
    private boolean raiding = true;

    public Scout(RobotController rc) throws GameActionException {
        super(rc);
        int now = rc.getRoundNum();
        spawn = comms.spawn();
        route = (now >> 2) + (now & 3) - 1;
        raidUntil = now + RAID_LENGTH;
        nextGoal(now);
    }

    /** The opening wave is mostly scouts, with one round in four for workers. Later it is the reverse. */
    public static boolean isNeeded(RobotController rc) throws GameActionException {
        if ((new Comms(rc).flags() & Comms.PINNED) != 0) {
            return false;
        }
        int now = rc.getRoundNum();
        if (now <= OPENING_ROUNDS) {
            return (now & 3) != 0;
        }
        return now >= 150 && now <= 1620 && (now & 3) == 1 && rc.getGlobalCheese() >= 1200;
    }

    @Override
    public void act() throws GameActionException {
        int now = rc.getRoundNum();
        if (raiding && now > raidUntil) {
            raiding = false;
            nav.reset();
        }
        if (raiding) {
            raid(now);
        } else {
            super.act();
        }
    }

    /** Scouts skip scans of the map. */
    protected void raid(int now) throws GameActionException {
        MapLocation me = rc.getLocation();
        map.remember(me);
        MapLocation cat = null;
        MapLocation victim = null;
        for (RobotInfo robot : rc.senseNearbyRobots()) {
            if (robot.team == rc.getTeam()) {
                continue;
            }
            if (robot.type == UnitType.RAT_KING) {
                attackKing(robot, now);
                return;
            }
            if (robot.type == UnitType.CAT) {
                cat = robot.location;
            } else if (me.isAdjacentTo(robot.location)) {
                victim = robot.location;
            }
        }
        if (cat != null && rc.isActionReady()) {
            combat.counterCat(cat);
        }
        if (victim != null && rc.canAttack(victim)) {
            rc.attack(victim);
        }
        search(now);
    }

    private void attackKing(RobotInfo king, int now) throws GameActionException {
        sighting = king.location;
        sightingUntil = now + SIGHTING_ROUNDS;
        // Helps nearby attackers keep contact with a king that walked out of their vision cone
        comms.callOutKing(sighting);
        // The first wave can walk around obstacles together. Later scouts keep the direct line open for
        // workers that use the same narrow passage.
        boolean flank = raidUntil <= OPENING_ROUNDS + RAID_LENGTH;
        combat.chaseKing(sighting, flank, biteCheese(king));
    }

    /**
     * How much cheese to spend on a bite: the most that we can pay for again and again until the enemy king is
     * dead. A bite does 10 damage, plus the square root of the cheese, rounded up.
     */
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

    private void search(int now) throws GameActionException {
        if (now > sightingUntil) {
            Message call = comms.newestKingCall();
            if (call != null) {
                sighting = Comms.placeIn(call);
                sightingUntil = call.getRound() + SIGHTING_ROUNDS;
            }
        }
        MapLocation me = rc.getLocation();
        if (now <= sightingUntil) {
            nav.forgetWall();
            if (me.distanceSquaredTo(sighting) <= 8) {
                nav.face(me.directionTo(sighting));
            } else {
                nav.travel(sighting);
            }
            return;
        }
        // If we see the goal here, he is not there: raid() attacks as soon as it sees him
        if (now >= searchUntil || rc.canSenseLocation(goal) || isRuledOut(goal)) {
            nextGoal(now);
        }
        nav.travel(goal);
    }

    /** True if the walls we saw do not fit the symmetry that this goal comes from. */
    private boolean isRuledOut(MapLocation loc) {
        return map.ruledOut[loc.x == spawn.x ? 2 : loc.y == spawn.y ? 1 : 0];
    }

    protected void nextGoal(int now) {
        for (int tries = 0; tries < 3; tries++) {
            goal = pickGoal(rc.getMapWidth(), rc.getMapHeight(), spawn, route++, now == raidUntil - RAID_LENGTH);
            if (!isRuledOut(goal)) {
                break;
            }
        }
        MapLocation me = rc.getLocation();
        // Three times the straight distance, because a way through a maze is long and turning back wastes it
        searchUntil = now + 3 * Math.max(Math.abs(me.x - goal.x), Math.abs(me.y - goal.y)) + 32;
        nav.forgetWall();
    }

    /**
     * Where the enemy king starts if the map is rotated (route 0), mirrored left to right (1) or mirrored top
     * to bottom (2). Some map shapes send scouts another way than their number says.
     */
    public static MapLocation pickGoal(int width, int height, MapLocation spawn, int route, boolean firstSearch) {
        int x = width - 1 - spawn.x;
        int y = height - 1 - spawn.y;
        int dx = Math.abs(x - spawn.x);
        int dy = Math.abs(y - spawn.y);
        int axis = route % 3;
        // On long trips keep the shorter flank covered and send the other scouts together through the middle
        if (hasDistantFlank(dx, dy) && axis == (dx < dy ? 2 : 1)) {
            axis = 0;
        }
        if (dx >= 2 * KING_VISION && dy >= 2 * KING_VISION) {
            // On an uneven crossing, group scouts along the long axis only if the short approach lies just
            // beyond what the two kings can see together. Beyond one more vision radius, keep a separate scout
            // on that route. Check the diagonal again after the first search.
            if (axis != 0 || firstSearch) {
                if (dy < 3 * KING_VISION && dx > 2 * dy) {
                    axis = 1;
                } else if (dx < 3 * KING_VISION && dy > 2 * dx) {
                    axis = 2;
                }
            }
            if (axis == 1) {
                y = spawn.y;
            } else if (axis == 2) {
                x = spawn.x;
            }
        } else if (axis == 1 && dx >= 4 && 3 * dx >= dy) {
            // Workers cover very short approaches. Use spare scouts on the diagonal.
            y = spawn.y;
        } else if (axis == 2 && dy >= 4 && 3 * dy >= dx) {
            x = spawn.x;
        }
        return new MapLocation(x, y);
    }

    /** A difference within one sight radius gives neither flank a clear lead. */
    public static boolean hasDistantFlank(int dx, int dy) {
        return dx > LONG_CROSSING && dy > LONG_CROSSING && Math.abs(dx - dy) > KING_VISION;
    }
}
