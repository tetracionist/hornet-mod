package dev.hornet.core;

/**
 * The client's side of her status: the last status the server sent, and whether to show it now. Time is
 * counted in the client's own ticks. Plain Java, so the rules can be tested without a game.
 */
public final class StatusView {
    /** When the display is on screen. */
    public enum Mode {
        /** While the player looks at her, and for a moment after. */
        LOOKING,
        /** Whenever the server reports her, which it does while she is near. */
        ALWAYS,
        NEVER
    }

    /** Ticks the display stays after the player looks away. */
    public static final int LINGER = 60;
    /** How far from the line of sight her middle may be, in blocks, to count as looked at. */
    public static final double AIM = 1.25;

    private Status status;
    private int entityId = -1;
    private long heardAt;
    private long lookedAt = Long.MIN_VALUE / 2;

    public void heard(int entityId, Status status, long tick) {
        this.entityId = entityId;
        this.status = status;
        this.heardAt = tick;
    }

    public void lookedAtHer(long tick) {
        lookedAt = tick;
    }

    /** Leaving a world: forget her. */
    public void clear() {
        status = null;
        entityId = -1;
        lookedAt = Long.MIN_VALUE / 2;
    }

    /** The network id of the creature the status is about, or -1. */
    public int entityId() {
        return entityId;
    }

    /** The status to draw at this tick, or null for nothing. */
    public Status shown(long tick, Mode mode) {
        if (status == null || mode == Mode.NEVER || tick - heardAt > StatusFeed.STALE_AFTER) return null;
        if (mode == Mode.LOOKING && tick - lookedAt > LINGER) return null;
        return status;
    }

    /**
     * Whether a point is looked at: near the line of sight and in front of the eye. All three are x, y, z;
     * {@code view} is a unit vector.
     */
    public static boolean aimsAt(double[] eye, double[] view, double[] point, double reach) {
        double x = point[0] - eye[0], y = point[1] - eye[1], z = point[2] - eye[2];
        double along = x * view[0] + y * view[1] + z * view[2];
        if (along <= 0 || along > reach) return false;
        double px = x - view[0] * along, py = y - view[1] * along, pz = z - view[2] * along;
        return px * px + py * py + pz * pz <= AIM * AIM;
    }
}
