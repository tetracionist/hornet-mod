package dev.hornet.core;

/**
 * Decides when her friend's game is told her status: at once when something changed, and otherwise once a
 * second, so that a game which stops hearing about her knows within a few seconds that she is gone.
 */
public final class StatusFeed {
    /** How near her friend must be, in blocks, to be told at all. */
    public static final double RANGE = 48;
    /** Ticks between two messages while nothing changes. */
    public static final int HEARTBEAT = 20;
    /** Ticks without a message after which a game stops showing her status. */
    public static final int STALE_AFTER = 3 * HEARTBEAT;

    private Status sent;
    private long sentAt;

    /** Whether to send this status now. Saying yes counts as having sent it. */
    public boolean due(Status now, long tick) {
        if (now.equals(sent) && tick - sentAt < HEARTBEAT) return false;
        sent = now;
        sentAt = tick;
        return true;
    }

    /** Her friend is out of reach: the next status is sent whatever it is. */
    public void reset() {
        sent = null;
    }
}
