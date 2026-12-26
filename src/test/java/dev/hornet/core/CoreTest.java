package dev.hornet.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CoreTest {
    private static Situation at(double d, double up, int enemies, boolean threat, double hp) {
        return new Situation(d, up, true, false, true, threat, enemies, hp);
    }

    @Test
    void spoolClampsSpendsAndRegeneratesOnlyToCap() {
        SilkSpool s = new SilkSpool(99);
        assertEquals(9, s.silk());
        assertTrue(s.spend(9));
        assertFalse(s.spend(1));
        for (int i = 0; i < 1000; i++) s.tick();
        assertEquals(SilkSpool.REGEN_CAP, s.silk());
    }

    @Test
    void statusAppearsNearAndLingersToTheEdge() {
        assertTrue(StatusRange.shows(StatusRange.APPEAR, false));
        assertFalse(StatusRange.shows(StatusRange.APPEAR + 0.5, false));
        assertTrue(StatusRange.shows(StatusRange.APPEAR + 0.5, true));
        assertTrue(StatusRange.shows(StatusRange.VANISH, true));
        assertFalse(StatusRange.shows(StatusRange.VANISH + 0.5, true));
        assertTrue(StatusRange.VANISH > StatusRange.APPEAR);
    }

    @Test
    void cooldownRunsFromEndOfCast() {
        Cooldowns c = new Cooldowns();
        c.start(Skill.SILKSPEAR, 100);
        assertFalse(c.ready(Skill.SILKSPEAR, 171));
        assertTrue(c.ready(Skill.SILKSPEAR, 172));
        assertTrue(c.ready(Skill.BIND, 100));
    }

    @Test
    void silkBuildsTrustUntilBefriended() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Bond bond = Bond.NONE.offerSilk(a, 3).offerSilk(a, 3).offerSilk(b, 3);
        assertEquals(2, bond.trustOf(a));
        assertTrue(bond.friend().isEmpty());
        assertEquals(0, bond.betray(a).trustOf(a));
        assertEquals(1, bond.betray(a).trustOf(b));
        Bond friends = bond.offerSilk(a, 3);
        assertTrue(friends.isFriend(a));
        assertSame(friends, friends.offerSilk(b, 1));
    }

    @Test
    void bindsWhenHurtAndHoardsSilkForIt() {
        assertEquals(Optional.of(Skill.BIND), SkillPlanner.choose(at(2, 0, 1, true, 0.2), 9, k -> true));
        Skill cheap = SkillPlanner.choose(at(2, 0, 4, true, 0.2), 8, k -> true).orElseThrow();
        assertEquals(0, cheap.silkCost);
    }

    /** Guards against a rule being shadowed so that a skill is never used in a fight. */
    @Test
    void everyCombatSkillIsReachable() {
        Set<Skill> seen = EnumSet.noneOf(Skill.class);
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < 200_000; i++) {
            Set<Skill> ready = EnumSet.noneOf(Skill.class);
            for (Skill k : Skill.values()) if (random.nextBoolean()) ready.add(k);
            int silk = random.nextInt(10);
            Situation s = new Situation(random.nextDouble() * 18, random.nextDouble() * 24 - 8, random.nextBoolean(),
                    random.nextBoolean(), random.nextBoolean(), random.nextBoolean(), random.nextInt(6),
                    random.nextDouble());
            SkillPlanner.choose(s, silk, ready::contains).ifPresent(k -> {
                assertTrue(ready.contains(k) && silk >= k.silkCost);
                seen.add(k);
            });
        }
        // These two are used outside target selection: gliding while falling, and playing at rest.
        assertEquals(EnumSet.complementOf(EnumSet.of(Skill.DRIFTERS_CLOAK, Skill.NEEDOLIN)), seen);
    }
}
