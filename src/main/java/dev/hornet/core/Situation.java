package dev.hornet.core;

/** What Hornet sees when she picks her next combat move. heightAbove is target Y minus her Y. */
public record Situation(double distance, double heightAbove, boolean onGround, boolean againstWall,
                        boolean lineOfSight, boolean threatened, int enemiesNearby, double healthFraction) {
}
