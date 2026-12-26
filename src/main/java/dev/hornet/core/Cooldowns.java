package dev.hornet.core;

import java.util.EnumMap;
import java.util.Map;

public final class Cooldowns {
    private final Map<Skill, Long> readyAt = new EnumMap<>(Skill.class);

    public boolean ready(Skill skill, long now) {
        return now >= readyAt.getOrDefault(skill, 0L);
    }

    /** The cooldown runs from the end of the cast. */
    public void start(Skill skill, long now) {
        readyAt.put(skill, now + skill.duration + skill.cooldown);
    }
}
