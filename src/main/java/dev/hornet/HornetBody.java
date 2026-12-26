package dev.hornet;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Builds Hornet from vanilla parts: a wither skeleton, and for the costume look a mask, a cloak and her needle. */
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

    /** Her stats, set once when she first appears. */
    static void build(Mob mob) {
        attribute(mob, Attributes.MAX_HEALTH, 60);
        attribute(mob, Attributes.MOVEMENT_SPEED, 0.3);
        attribute(mob, Attributes.SCALE, 0.75);
        attribute(mob, Attributes.STEP_HEIGHT, 1);
        attribute(mob, Attributes.FOLLOW_RANGE, 32);
        mob.setHealth(mob.getMaxHealth());
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0);
        mob.setCanPickUpLoot(false);
        mob.setCustomName(Component.literal("Hornet"));
    }

    /**
     * How she is shown, applied every time she loads so that a change of the config reaches Hornets that
     * already exist. With the custom model the skeleton is only her invisible, silent frame; otherwise the
     * skeleton is her, in costume.
     */
    static void dress(Mob mob, boolean customModel) {
        if (customModel != mob.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) {
            ItemStack needle = new ItemStack(Compat.NEEDLE);
            needle.set(DataComponents.CUSTOM_NAME, Component.literal("Hornet's Needle"));
            mob.setItemSlot(EquipmentSlot.MAINHAND, customModel ? ItemStack.EMPTY : needle);
            mob.setItemSlot(EquipmentSlot.HEAD, customModel ? ItemStack.EMPTY : new ItemStack(Items.SKELETON_SKULL));
            mob.setItemSlot(EquipmentSlot.CHEST, customModel ? ItemStack.EMPTY : cloak(Items.LEATHER_CHESTPLATE));
            mob.setItemSlot(EquipmentSlot.LEGS, customModel ? ItemStack.EMPTY : cloak(Items.LEATHER_LEGGINGS));
        }
        // Her costume is leather worth 5 armour points; without it she gets the same protection directly.
        attribute(mob, Attributes.ARMOR, customModel ? 5 : 0);
        // The effect rather than the entity's own invisible flag: the game recomputes that flag from her effects.
        if (customModel && !mob.hasEffect(MobEffects.INVISIBILITY)) {
            mob.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, MobEffectInstance.INFINITE_DURATION, 0, false, false));
        } else if (!customModel) {
            mob.removeEffect(MobEffects.INVISIBILITY);
        }
        mob.setSilent(customModel);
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
