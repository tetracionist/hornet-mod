package dev.hornet.core;

/**
 * How near her friend must be to be shown her health and silk. The display appears within {@link #APPEAR}
 * blocks and stays until {@link #VANISH}, so that it does not flicker for a friend walking along the edge.
 */
public final class StatusRange {
    public static final double APPEAR = 32;
    public static final double VANISH = 36;

    private StatusRange() {
    }

    public static boolean shows(double distance, boolean shownAlready) {
        return distance <= (shownAlready ? VANISH : APPEAR);
    }
}
