package dev.hornet;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;

/** Everything whose Minecraft API differs between supported versions. */
final class Compat {
    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("hornet", path);
    }

    static boolean isOperator(CommandSourceStack source) {
        return source.hasPermission(Commands.LEVEL_GAMEMASTERS);
    }

    static boolean hurt(ServerLevel level, LivingEntity victim, DamageSource source, float amount) {
        return victim.hurtServer(level, source, amount);
    }

    static Mob createHornetBody(ServerLevel level) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:wither_skeleton");
        tag.putString("DeathLootTable", "minecraft:empty");
        return EntityType.loadEntityRecursive(tag, level, EntitySpawnReason.COMMAND, e -> e) instanceof Mob m ? m : null;
    }

    static void dress(Mob mob) {
        attribute(mob, Attributes.MAX_HEALTH, 60);
        attribute(mob, Attributes.MOVEMENT_SPEED, 0.3);
        attribute(mob, Attributes.SCALE, 0.75);
        attribute(mob, Attributes.STEP_HEIGHT, 1);
        attribute(mob, Attributes.FOLLOW_RANGE, 32);
        ItemStack needle = new ItemStack(Items.IRON_SWORD);
        needle.set(DataComponents.CUSTOM_NAME, Component.literal("Hornet's Needle"));
        mob.setItemSlot(EquipmentSlot.MAINHAND, needle);
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.SKELETON_SKULL));
        mob.setItemSlot(EquipmentSlot.CHEST, red(Items.LEATHER_CHESTPLATE));
        mob.setItemSlot(EquipmentSlot.LEGS, red(Items.LEATHER_LEGGINGS));
    }

    private static ItemStack red(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.DYED_COLOR, new DyedItemColor(0xA3182B, false));
        return stack;
    }

    private static void attribute(Mob mob, net.minecraft.core.Holder<Attribute> attribute, double value) {
        var instance = mob.getAttribute(attribute);
        if (instance != null) instance.setBaseValue(value);
    }
}
