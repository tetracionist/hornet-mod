package dev.hornet.core;

/** What her friend's display shows about her. */
public record Status(float health, float maxHealth, int silk, int maxSilk, boolean staying) {
    /** Her health as a share of the full bar, from 0 to 1. */
    public float healthShare() {
        return maxHealth <= 0 ? 0 : Math.clamp(health / maxHealth, 0f, 1f);
    }
}
