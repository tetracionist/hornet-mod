package dev.hornet;

import dev.hornet.core.Status;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** The client test's hands on the server side of the game it runs in. Every method is for the server thread. */
public final class StatusProbe {
    private StatusProbe() {
    }

    private static HornetBrain her() {
        return HornetMod.all().stream().filter(b -> b.mob.isAlive()).findFirst().orElse(null);
    }

    /** Daylight and Peaceful: nothing for her to fight, so she stays on the ground. */
    public static void calm(MinecraftServer server) {
        for (String command : new String[] {"difficulty peaceful", "time set day"}) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
        }
    }

    /** Puts one Hornet at a place relative to the only player, as the command does. */
    public static boolean summon(MinecraftServer server, double dx, double dy, double dz) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        return HornetMod.spawn((ServerLevel) player.level(), player.position().add(new Vec3(dx, dy, dz)), true);
    }

    /** One gift of string from the player, the way a click would give it. Returns whether she is now their friend. */
    public static boolean giveSilk(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        HornetBrain brain = her();
        if (brain == null) return false;
        if (!brain.bond().isFriend(player.getUUID())) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STRING, 64));
            brain.interact(player);
        }
        return brain.bond().isFriend(player.getUUID());
    }

    /** What the server would send about her now, or null if there is no Hornet. */
    public static Status status() {
        HornetBrain brain = her();
        return brain == null ? null : brain.status();
    }

    /** Her network id, which the client knows her by, or -1. */
    public static int id() {
        HornetBrain brain = her();
        return brain == null ? -1 : brain.mob.getId();
    }

    public static boolean hurt(MinecraftServer server, float amount) {
        HornetBrain brain = her();
        ServerLevel level = (ServerLevel) brain.mob.level();
        return Compat.hurt(level, brain.mob, level.damageSources().magic(), amount);
    }

    /** Whether the server thinks the player's game has the client mod. */
    public static boolean playerHasClientMod(MinecraftServer server) {
        return net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(
                server.getPlayerList().getPlayers().get(0), StatusPayload.TYPE);
    }
}
