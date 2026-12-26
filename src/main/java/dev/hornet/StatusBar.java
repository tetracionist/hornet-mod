package dev.hornet;

import dev.hornet.core.SilkSpool;
import dev.hornet.core.StatusRange;
import java.util.Collection;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Her health and silk, shown to her friend while they are near her: the bar is her health, its title names
 * her silk. It is the game's own boss bar, so the friend needs nothing installed to see it.
 */
final class StatusBar {
    private final ServerBossEvent bar = Compat.bossBar(Component.literal("Hornet"));
    private int silk = -1;
    private boolean staying;

    /** @param friend her friend if they are in her dimension, otherwise null */
    void update(Mob mob, int silk, boolean staying, ServerPlayer friend) {
        Collection<ServerPlayer> seenBy = bar.getPlayers();
        boolean shown = !seenBy.isEmpty();
        boolean show = friend != null && mob.isAlive() && StatusRange.shows(mob.distanceTo(friend), shown);
        if (!show) {
            if (shown) bar.removeAllPlayers();
            return;
        }
        if (silk != this.silk || staying != this.staying) {
            this.silk = silk;
            this.staying = staying;
            bar.setName(title(silk, staying));
        }
        bar.setProgress(Math.clamp(mob.getHealth() / mob.getMaxHealth(), 0f, 1f));
        // Compared by identity: after a respawn the game has a new player object that equals the old one.
        if (seenBy.size() != 1 || seenBy.iterator().next() != friend) {
            bar.removeAllPlayers();
            bar.addPlayer(friend);
        }
    }

    void close() {
        bar.removeAllPlayers();
    }

    private static Component title(int silk, boolean staying) {
        return Component.literal(staying ? "Hornet (waiting)" : "Hornet").withStyle(ChatFormatting.RED)
                .append(Component.literal("   Silk " + silk + "/" + SilkSpool.MAX).withStyle(ChatFormatting.WHITE));
    }

    Collection<ServerPlayer> seenBy() {
        return bar.getPlayers();
    }

    float shownHealth() {
        return bar.getProgress();
    }

    String shownTitle() {
        return bar.getName().getString();
    }
}
