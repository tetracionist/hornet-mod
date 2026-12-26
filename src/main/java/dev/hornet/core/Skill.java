package dev.hornet.core;

/** Every ability Hornet can use. Silk is spent when the cast starts; times are in ticks. */
public enum Skill {
    // Needle
    NEEDLE_SLASH(0, 10, 4),
    NEEDLE_STRIKE(0, 100, 20),
    DOWN_STRIKE(0, 80, 40),
    // Movement
    SWIFT_STEP(0, 40, 6),
    CLING_GRIP(0, 5, 12),
    DRIFTERS_CLOAK(0, 0, 60),
    FAYDOWN_CLOAK(0, 40, 16),
    CLAWLINE(1, 80, 20),
    SILK_SOAR(0, 160, 30),
    // Silk skills
    SILKSPEAR(4, 60, 12),
    THREAD_STORM(4, 100, 25),
    CROSS_STITCH(4, 120, 20),
    SHARPDART(4, 80, 10),
    RUNE_RAGE(4, 160, 30),
    PALE_NAILS(4, 140, 60),
    // Support
    BIND(9, 200, 24),
    NEEDOLIN(0, 2400, 80);

    public final int silkCost;
    public final int cooldown;
    public final int duration;

    Skill(int silkCost, int cooldown, int duration) {
        this.silkCost = silkCost;
        this.cooldown = cooldown;
        this.duration = duration;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
