package dev.hornet.core;

import java.util.Optional;
import java.util.function.Predicate;

/** Chooses Hornet's next combat move. The first rule whose skill is ready and affordable wins. */
public final class SkillPlanner {
    public static final double LOW_HEALTH = 0.4;

    private SkillPlanner() {
    }

    public static Optional<Skill> choose(Situation s, int silk, Predicate<Skill> ready) {
        boolean hurt = s.healthFraction() <= LOW_HEALTH;
        // When hurt, hoard silk for Bind rather than spending it on attacks.
        Predicate<Skill> can = k -> ready.test(k) && silk >= k.silkCost
                && (!hurt || k == Skill.BIND || k.silkCost == 0 || !ready.test(Skill.BIND));

        if (hurt && can.test(Skill.BIND)) return Optional.of(Skill.BIND);

        double d = s.distance();
        double up = s.heightAbove();

        // Reach enemies above her.
        if (up > 8 && s.onGround() && can.test(Skill.SILK_SOAR)) return Optional.of(Skill.SILK_SOAR);
        if (s.lineOfSight() && d <= 16 && (up > 2 && d > 3 || d > 9) && can.test(Skill.CLAWLINE)) {
            return Optional.of(Skill.CLAWLINE);
        }
        if (up > 1 && s.againstWall() && can.test(Skill.CLING_GRIP)) return Optional.of(Skill.CLING_GRIP);
        if (up > 2 && d < 10 && can.test(Skill.FAYDOWN_CLOAK)) return Optional.of(Skill.FAYDOWN_CLOAK);

        if (!s.lineOfSight()) return Optional.empty();

        if (s.threatened() && d < 3.5 && can.test(Skill.CROSS_STITCH)) return Optional.of(Skill.CROSS_STITCH);
        if (s.enemiesNearby() >= 4 && d < 6 && can.test(Skill.RUNE_RAGE)) return Optional.of(Skill.RUNE_RAGE);
        if (s.enemiesNearby() >= 2 && d < 4 && can.test(Skill.THREAD_STORM)) return Optional.of(Skill.THREAD_STORM);
        if (d >= 3 && d <= 8 && Math.abs(up) < 3) {
            if (can.test(Skill.SILKSPEAR)) return Optional.of(Skill.SILKSPEAR);
            if (can.test(Skill.SHARPDART)) return Optional.of(Skill.SHARPDART);
        }
        if (d >= 5 && d <= 16 && can.test(Skill.PALE_NAILS)) return Optional.of(Skill.PALE_NAILS);

        if (d <= 3) {
            if (s.onGround() && can.test(Skill.DOWN_STRIKE)) return Optional.of(Skill.DOWN_STRIKE);
            if (can.test(Skill.NEEDLE_STRIKE)) return Optional.of(Skill.NEEDLE_STRIKE);
            if (can.test(Skill.NEEDLE_SLASH)) return Optional.of(Skill.NEEDLE_SLASH);
        } else if (d <= 12 && s.onGround() && can.test(Skill.SWIFT_STEP)) {
            return Optional.of(Skill.SWIFT_STEP);
        }
        return Optional.empty();
    }
}
