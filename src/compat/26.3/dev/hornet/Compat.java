package dev.hornet;

import java.util.function.BiPredicate;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.util.EventResult;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.SwingAnimation;

/**
 * Every call whose Minecraft API differs between versions. There is one copy of this class per group of
 * versions; versions.json says which copy each version compiles. This copy starts at Minecraft 26.3.
 */
final class Compat {
    /** Spears exist from 1.21.11; before that she carries a sword. */
    static final Item NEEDLE = Items.IRON_SPEAR;

    static Identifier id(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    /** The check for /hornet: game masters (permission level 2) and above. */
    static Predicate<CommandSourceStack> operatorsOnly() {
        return Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));
    }

    static Mob create(ServerLevel level, CompoundTag tag) {
        return EntityType.loadEntityRecursive(EntityTypes.WITHER_SKELETON, tag, level, EntitySpawnReason.COMMAND, e -> e) instanceof Mob mob ? mob : null;
    }

    static DyedItemColor dye(int rgb) {
        return new DyedItemColor(rgb);
    }

    /** Shows text above the player's hotbar. */
    static void tell(ServerPlayer player, Component text) {
        player.sendOverlayMessage(text);
    }

    /** Makes a message from server to client known to the game. Call once, on both sides, before use. */
    static <T extends CustomPacketPayload> void registerClientbound(CustomPacketPayload.Type<T> type,
                                                                    StreamCodec<RegistryFriendlyByteBuf, T> codec) {
        PayloadTypeRegistry.clientboundPlay().register(type, codec);
    }

    static boolean hurt(ServerLevel level, LivingEntity victim, DamageSource source, float amount) {
        return victim.hurtServer(level, source, amount);
    }

    /** Ends the brief immunity after a hit, so that the next hit of a combo lands too. */
    static void endInvulnerability(LivingEntity victim) {
        victim.damageCooldownTime = 0;
    }

    static void knockback(LivingEntity victim, double strength, double x, double z, DamageSource source, float damage) {
        victim.knockback(strength, x, z, source, damage);
    }

    /** Makes a kill count as the player's, so it drops experience and player-only loot. */
    static void credit(LivingEntity victim, Player player) {
        victim.setLastHurtByPlayer(player, 100);
    }

    static boolean isSwinging(LivingEntity entity) {
        return entity.isSwinging();
    }

    static void swing(LivingEntity entity) {
        entity.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
    }

    /** Sends her new velocity to clients on the next tick. */
    static void syncVelocity(Entity entity) {
        entity.syncVelocity = true;
    }

    /** Lets a player sleep despite "monsters nearby" whenever the rule says so. */
    static void allowSleepWhen(BiPredicate<Player, BlockPos> rule) {
        EntitySleepEvents.ALLOW_NEARBY_MONSTERS.register((player, bed, vanillaAllows) ->
                !vanillaAllows && rule.test(player, bed) ? EventResult.ALLOW : EventResult.PASS);
    }

    static boolean preventsRest(Monster monster, Player player) {
        return monster.isPreventingPlayerRest((ServerLevel) monster.level(), player);
    }

    // ---------------------------------------------------------------- her custom model

    static Display.ItemDisplay newItemDisplay(ServerLevel level) {
        return new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
    }

    /** Mounts a model part on her even though she already carries others. */
    static boolean ride(Entity passenger, Entity vehicle) {
        return passenger.startRiding(vehicle, true, true);
    }

    /** The item a model part displays. The item only carries the model; which item it is does not matter. */
    static ItemStack partItem(String model, int customModelData) {
        ItemStack stack = new ItemStack(Items.STRUCTURE_VOID);
        stack.set(DataComponents.ITEM_MODEL, id("hornet", model));
        return stack;
    }
}
