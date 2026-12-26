package dev.hornet.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Who Hornet trusts. Immutable, so it can be stored directly as saved entity data. */
public record Bond(Optional<UUID> friend, Map<UUID, Integer> trust, boolean staying) {
    public static final Bond NONE = new Bond(Optional.empty(), Map.of(), false);

    public Bond {
        trust = Map.copyOf(trust);
    }

    public int trustOf(UUID player) {
        return trust.getOrDefault(player, 0);
    }

    public boolean isFriend(UUID player) {
        return friend.isPresent() && friend.get().equals(player);
    }

    /** One piece of spider silk. The first player to reach {@code needed} becomes her friend. */
    public Bond offerSilk(UUID player, int needed) {
        if (friend.isPresent()) return this;
        int now = trustOf(player) + 1;
        if (now >= needed) return new Bond(Optional.of(player), Map.of(), false);
        Map<UUID, Integer> next = new HashMap<>(trust);
        next.put(player, now);
        return new Bond(friend, next, staying);
    }

    /** Attacking her throws away the trust that player had earned. */
    public Bond betray(UUID player) {
        if (!trust.containsKey(player)) return this;
        Map<UUID, Integer> next = new HashMap<>(trust);
        next.remove(player);
        return new Bond(friend, next, staying);
    }

    public Bond withStaying(boolean value) {
        return new Bond(friend, trust, value);
    }
}
