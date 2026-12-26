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
    void whoeverAttacksHerFriendComesFirst() {
        Focus.Enemy close = new Focus.Enemy(1, 5, false, false, true);
        Focus.Enemy attacker = new Focus.Enemy(18, 15, true, false, false);
        assertTrue(Focus.better(attacker, close));
        assertFalse(Focus.better(close, attacker));
        assertTrue(Focus.eligible(attacker), "her friend's attackers need not be in her own sight");
        assertFalse(Focus.eligible(new Focus.Enemy(5, 5, false, false, false)));
        assertTrue(Focus.better(close, null));
        // Among equals she sticks to the one she is on, unless the other is much more pressing.
        assertFalse(Focus.better(new Focus.Enemy(4, 4, true, false, true), new Focus.Enemy(5, 5, true, false, true)));
        assertTrue(Focus.better(new Focus.Enemy(4, 2, true, true, true), new Focus.Enemy(5, 9, true, false, true)));
    }

    @Test
    void sheGivesUpOnAnEnemyOnlyWithoutProgress() {
        Focus focus = new Focus();
        focus.chosen(0);
        assertFalse(focus.hopeless(10, 1));
        assertFalse(focus.hopeless(8, 60), "she is getting closer");
        assertFalse(focus.hopeless(8, 60 + Focus.PATIENCE));
        focus.landed(130);
        assertFalse(focus.hopeless(8, 130 + Focus.PATIENCE), "she has hit it");
        assertTrue(focus.hopeless(8, 131 + Focus.PATIENCE));
        UUID enemy = UUID.randomUUID();
        focus.shun(enemy, false, 300);
        assertTrue(focus.shuns(enemy, 299 + Focus.SHUN));
        assertFalse(focus.shuns(enemy, 300 + Focus.SHUN));
        focus.shun(enemy, true, 500);
        assertFalse(focus.shuns(enemy, 500 + Focus.SHUN_ATTACKER), "she soon tries her friend's attacker again");
    }

    @Test
    void statusIsSentOnChangeAndOtherwiseOnceASecond() {
        StatusFeed feed = new StatusFeed();
        Status whole = new Status(60, 60, 9, 9, false);
        assertTrue(feed.due(whole, 100), "the first status always goes out");
        assertFalse(feed.due(whole, 101));
        assertFalse(feed.due(new Status(60, 60, 9, 9, false), 100 + StatusFeed.HEARTBEAT - 1), "equal is unchanged");
        assertTrue(feed.due(whole, 100 + StatusFeed.HEARTBEAT), "the heartbeat");
        assertTrue(feed.due(new Status(54, 60, 9, 9, false), 121), "a change goes out at once");
        assertTrue(feed.due(new Status(54, 60, 8, 9, false), 122));
        assertTrue(feed.due(new Status(54, 60, 8, 9, true), 123));
        assertFalse(feed.due(new Status(54, 60, 8, 9, true), 124));
        feed.reset();
        assertTrue(feed.due(new Status(54, 60, 8, 9, true), 125), "after her friend was away");
        assertTrue(StatusFeed.STALE_AFTER > 2 * StatusFeed.HEARTBEAT, "one lost heartbeat must not hide the display");
        assertEquals(0.5f, new Status(30, 60, 0, 9, false).healthShare());
        assertEquals(1f, new Status(70, 60, 0, 9, false).healthShare());
        assertEquals(0f, new Status(5, 0, 0, 9, false).healthShare());
    }

    @Test
    void statusShowsWhileLookedAtAndForgetsAStaleReport() {
        StatusView view = new StatusView();
        Status hurt = new Status(30, 60, 4, 9, false);
        assertNull(view.shown(0, StatusView.Mode.ALWAYS), "nothing heard yet");
        view.heard(7, hurt, 100);
        assertEquals(7, view.entityId());
        assertEquals(hurt, view.shown(100, StatusView.Mode.ALWAYS));
        assertNull(view.shown(100, StatusView.Mode.NEVER));
        assertNull(view.shown(100, StatusView.Mode.LOOKING), "not looked at yet");
        view.lookedAtHer(101);
        assertEquals(hurt, view.shown(101, StatusView.Mode.LOOKING));
        view.heard(7, hurt, 150);
        assertEquals(hurt, view.shown(101 + StatusView.LINGER, StatusView.Mode.LOOKING), "lingers");
        view.heard(7, hurt, 170);
        assertNull(view.shown(102 + StatusView.LINGER, StatusView.Mode.LOOKING), "looked away long enough");
        assertEquals(hurt, view.shown(170 + StatusFeed.STALE_AFTER, StatusView.Mode.ALWAYS));
        assertNull(view.shown(171 + StatusFeed.STALE_AFTER, StatusView.Mode.ALWAYS), "the server went quiet");
        view.clear();
        assertNull(view.shown(171, StatusView.Mode.ALWAYS));
        assertEquals(-1, view.entityId());
    }

    @Test
    void lookingAtHerMeansNearTheLineOfSightAndInFront() {
        double[] eye = {0, 1.6, 0}, north = {0, 0, -1};
        assertTrue(StatusView.aimsAt(eye, north, new double[] {0, 1.6, -10}, 48));
        assertTrue(StatusView.aimsAt(eye, north, new double[] {1.2, 1.6, -10}, 48), "within the aim radius");
        assertFalse(StatusView.aimsAt(eye, north, new double[] {1.3, 1.6, -10}, 48), "just outside it");
        assertFalse(StatusView.aimsAt(eye, north, new double[] {0, 1.6, 10}, 48), "behind the player");
        assertFalse(StatusView.aimsAt(eye, north, new double[] {0, 1.6, -49}, 48), "too far");
        assertFalse(StatusView.aimsAt(eye, north, new double[] {0, 4, -10}, 48), "above the line of sight");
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
