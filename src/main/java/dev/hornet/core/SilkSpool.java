package dev.hornet.core;

/** Hornet's silk meter: filled by needle hits, spent on skills, slowly regenerating up to a floor. */
public final class SilkSpool {
    public static final int MAX = 9;
    public static final int REGEN_CAP = 3;
    public static final int REGEN_TICKS = 40;

    private int silk;
    private int regen;

    public SilkSpool(int silk) {
        this.silk = Math.clamp(silk, 0, MAX);
    }

    public int silk() {
        return silk;
    }

    public void gain(int amount) {
        silk = Math.clamp(silk + amount, 0, MAX);
    }

    public boolean spend(int cost) {
        if (silk < cost) return false;
        silk -= cost;
        return true;
    }

    public void tick() {
        if (silk >= REGEN_CAP) {
            regen = 0;
        } else if (++regen >= REGEN_TICKS) {
            regen = 0;
            silk++;
        }
    }
}
