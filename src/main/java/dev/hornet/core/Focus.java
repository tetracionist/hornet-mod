package dev.hornet.core;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Whom she fights: how pressing each enemy is, and when to give up on one she cannot get at.
 * Whoever is attacking her friend always comes before everybody else.
 */
public final class Focus {
    /** While she follows her friend, she fights only monsters this close to them, and stays this close herself. */
    public static final double LEASH = 20;
    /** How close to her friend a monster is a danger to them right now. */
    public static final double REACH = 5;
    /** Within this of her friend she needs no teleport to help them. */
    public static final double AT_HAND = 6;
    /** A monster after her friend and this close to them counts as attacking even before it has rounded the last corner. */
    public static final double CLOSING_IN = 10;
    /** Ticks between two rescues, so that she fights instead of flickering about. */
    public static final int RESCUE_PAUSE = 60;
    /** Ticks without a hit or a step closer after which an enemy counts as out of her reach. */
    public static final int PATIENCE = 80;
    /** Ticks for which she then looks for others. */
    public static final int SHUN = 100;
    /** The same for one that is attacking her friend: just long enough to try another first. */
    public static final int SHUN_ATTACKER = 20;
    /** Ticks without a way to her friend on foot after which she teleports to them. */
    public static final int LOST = 60;
    /** How much more pressing, in blocks, another enemy must be before she turns away from her target. */
    private static final double SWITCH = 6;

    /** One enemy as she sees it. attacking and hurt are about her friend; visible is whether she sees it herself. */
    public record Enemy(double toHer, double toFriend, boolean attacking, boolean hurt, boolean visible) {
        double urgency() {
            if (!attacking) return -toHer;
            return 1000 + (hurt ? 8 : 0) + (visible ? 8 : 0) - 2 * toFriend - toHer / 2;
        }

        public boolean pressesMoreThan(Enemy other) {
            return urgency() > other.urgency();
        }
    }

    private final Map<UUID, Long> shunned = new HashMap<>();
    private double closest;
    private long progress;

    /** Whether she may pick this enemy: she needs to see it herself, unless it is attacking her friend. */
    public static boolean eligible(Enemy e) {
        return e.visible || e.attacking;
    }

    /** Whether to leave the current target, or none if null, for this one. */
    public static boolean better(Enemy candidate, Enemy current) {
        return current == null || candidate.urgency() > current.urgency() + SWITCH;
    }

    /** She has turned to a new target. */
    public void chosen(long now) {
        closest = Double.MAX_VALUE;
        progress = now;
    }

    /** She has hit her target. */
    public void landed(long now) {
        progress = now;
    }

    /** Every tick of a fight: whether her target has proved out of reach. */
    public boolean hopeless(double distance, long now) {
        if (distance < closest - 0.5) {
            closest = distance;
            progress = now;
        }
        return now - progress > PATIENCE;
    }

    public void shun(UUID enemy, boolean attacking, long now) {
        shunned.put(enemy, now + (attacking ? SHUN_ATTACKER : SHUN));
    }

    public boolean shuns(UUID enemy, long now) {
        return shunned.getOrDefault(enemy, 0L) > now;
    }

    public void forget(long now) {
        shunned.values().removeIf(until -> until <= now);
    }
}
