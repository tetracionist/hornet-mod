package dev.hornet;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Builds Hornet from vanilla parts: thin black limbs, a white mask, a red cloak and her needle. */
final class HornetBody {
    private static final int CLOAK_RED = 0xA3182B;

    private HornetBody() {
    }

    static Mob create(ServerLevel level) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:wither_skeleton");
        tag.putString("DeathLootTable", "minecraft:empty");
        return Compat.create(level, tag);
    }

    static void dress(Mob mob) {
        attribute(mob, Attributes.MAX_HEALTH, 60);
        attribute(mob, Attributes.MOVEMENT_SPEED, 0.3);
        attribute(mob, Attributes.SCALE, 0.75);
        attribute(mob, Attributes.STEP_HEIGHT, 1);
        attribute(mob, Attributes.FOLLOW_RANGE, 32);
        mob.setHealth(mob.getMaxHealth());

        ItemStack needle = new ItemStack(Compat.NEEDLE);
        needle.set(DataComponents.CUSTOM_NAME, Component.literal("Hornet's Needle"));
        mob.setItemSlot(EquipmentSlot.MAINHAND, needle);
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.SKELETON_SKULL));
        mob.setItemSlot(EquipmentSlot.CHEST, cloak(Items.LEATHER_CHESTPLATE));
        mob.setItemSlot(EquipmentSlot.LEGS, cloak(Items.LEATHER_LEGGINGS));
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0);
        mob.setCanPickUpLoot(false);
        mob.setCustomName(Component.literal("Hornet"));
    }

    private static ItemStack cloak(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.DYED_COLOR, Compat.dye(CLOAK_RED));
        return stack;
    }

    private static void attribute(Mob mob, Holder<Attribute> attribute, double value) {
        var instance = mob.getAttribute(attribute);
        if (instance != null) instance.setBaseValue(value);
    }
}
