package dev.hornet;

import com.mojang.authlib.GameProfile;
import dev.hornet.core.Skill;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Runs inside a real server on a flat world: plays through every skill and the friendship, logs one
 * "SMOKE ok/FAIL" line per check and "SMOKE RESULT PASSED/FAILED" at the end, then stops the server.
 */
public final class SmokeTest implements ModInitializer {
    /** Far from the world spawn, so nothing else keeps these chunks loaded. */
    private static final int X = 4096;
    private static final int Y = -60;
    private static final int Z = 4096;
    private static final Vec3 HOME = new Vec3(X + 0.5, Y, Z + 0.5);
    private static final String AT_HOME = "execute in minecraft:overworld positioned " + HOME.x + " " + Y + " " + HOME.z + " run ";
    private static final String AREA = (X - 16) + " " + (Z - 16) + " " + (X + 31) + " " + (Z + 31);
    private static final AABB EVERYWHERE = AABB.ofSize(HOME, 400, 200, 400);

    /**
     * Polled once per tick until it returns true. It fails once its limit has passed: a number of ticks,
     * or, for steps that wait for chunks to load or save, a number of real seconds. The test fast-forwards
     * game time, and disk and worker threads do not speed up with it.
     */
    private record Step(String name, int limit, int realSeconds, Runnable start, BooleanSupplier done) {
    }

    private final Queue<Step> steps = new ArrayDeque<>();
    private MinecraftServer server;
    private ServerLevel level;
    private Step current;
    private int waited;
    private long stepStart;
    private int failures;

    private HornetBrain hornet;
    private LivingEntity foe;
    private double peak;
    private boolean damaged;

    /** When the server last finished a tick, for the watchdog. */
    private volatile long lastTick;
    private volatile boolean underWay;
    private volatile Boolean result;

    @Override
    public void onInitialize() {
        Thread watchdog = new Thread(this::watch, "Hornet self-test watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.overworld();
            lastTick = System.nanoTime();
            underWay = true;
            run("forceload add " + AREA);
            HornetMod.customLook = false; // a release build would default to her own model; start from the costume
            plan();
        });
        ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            lastTick = System.nanoTime();
            if (server == null) return;
            try {
                tick();
            } catch (Throwable t) {
                HornetMod.LOG.error("SMOKE FAIL {} threw", current == null ? "setup" : current.name, t);
                finish(false);
            }
        });
    }

    private void tick() {
        if (current == null) {
            current = steps.poll();
            if (current == null) {
                finish(failures == 0);
                return;
            }
            waited = 0;
            stepStart = System.nanoTime();
            if (!attempt(current.start)) return;
        }
        if (hornet != null) peak = Math.max(peak, hornet.mob.getY() - Y);
        if (foe != null) damaged |= foe.getHealth() < foe.getMaxHealth() || !foe.isAlive();
        boolean[] ok = new boolean[1];
        if (!attempt(() -> ok[0] = current.done.getAsBoolean())) return;
        waited++;
        boolean expired = current.realSeconds > 0
                ? System.nanoTime() - stepStart > current.realSeconds * 1_000_000_000L
                : waited > current.limit;
        if (ok[0] || expired) {
            HornetMod.LOG.info("SMOKE {} {}", ok[0] ? "ok  " : "FAIL", current.name);
            if (!ok[0]) failures++;
            current = null;
        }
    }

    /** Runs part of a step. If it throws, that step has failed and the run goes on with the next one. */
    private boolean attempt(Runnable part) {
        try {
            part.run();
            return true;
        } catch (RuntimeException | AssertionError e) {
            HornetMod.LOG.error("SMOKE FAIL {} ({})", current.name, e.toString());
            failures++;
            current = null;
            return false;
        }
    }

    private void finish(boolean ok) {
        HornetMod.LOG.info("SMOKE RESULT {}", ok ? "PASSED" : "FAILED");
        result = ok;
        server.halt(false);
        server = null;
    }

    /**
     * Keeps a stuck server from holding up the build. Once the result is out, a server that does not exit
     * by itself is ended. A server that stops ticking in the middle of the test is ended too, after the
     * stack of every thread has been logged so that the cause can be found.
     */
    private void watch() {
        try {
            while (true) {
                Thread.sleep(2000);
                long idleSeconds = (System.nanoTime() - lastTick) / 1_000_000_000L;
                if (result != null && idleSeconds >= 30) {
                    HornetMod.LOG.warn("SMOKE note: the server did not exit by itself after the test; ending it");
                    Runtime.getRuntime().halt(result ? 0 : 1);
                }
                if (result == null && underWay && idleSeconds >= 120) {
                    StringBuilder dump = new StringBuilder("SMOKE FAIL the server stopped ticking during '")
                            .append(current == null ? "?" : current.name).append("'. Threads:");
                    Thread.getAllStackTraces().forEach((thread, stack) -> {
                        dump.append("\n  ").append(thread.getName()).append(" (").append(thread.getState()).append(')');
                        for (StackTraceElement frame : stack) dump.append("\n      at ").append(frame);
                    });
                    HornetMod.LOG.error(dump.toString());
                    HornetMod.LOG.error("SMOKE RESULT FAILED");
                    Thread.sleep(1000);
                    Runtime.getRuntime().halt(1);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void plan() {
        await("the test area is loaded", () -> { }, () -> level.isPositionEntityTicking(BlockPos.containing(HOME)));
        // A flat world grows villages unless told not to, and one on this spot walls her in. Say so plainly
        // if it ever happens, instead of failing a handful of skills for no visible reason.
        boolean[] bare = new boolean[1];
        step("the test site is bare, flat ground", 1, () -> {
            int solid = 0;
            for (BlockPos pos : BlockPos.betweenClosed(X - 12, Y, Z - 12, X + 14, Y + 30, Z + 12)) {
                if (!level.getBlockState(pos).isAir()) solid++;
            }
            int mobs = level.getEntitiesOfClass(Mob.class, EVERYWHERE, e -> true).size();
            boolean ground = !level.getBlockState(BlockPos.containing(HOME).below()).isAir();
            bare[0] = solid == 0 && mobs == 0 && ground;
            if (!bare[0]) {
                HornetMod.LOG.error("SMOKE note the test site has {} blocks above ground and {} creatures; is there ground: {}",
                        solid, mobs, ground);
            }
        }, () -> bare[0]);
        // From here on game time runs as fast as the machine allows.
        step("her sounds exist in this version", 1, () -> run("tick sprint 3d"), () -> {
            for (Sfx sfx : Sfx.values()) {
                if (BuiltInRegistries.SOUND_EVENT.containsKey(Compat.id("minecraft", sfx.id))) continue;
                HornetMod.LOG.error("SMOKE missing sound {}", sfx.id);
                return false;
            }
            return true;
        });
        skills();
        world();
        friendship();
        customModel();
    }

    private void skills() {
        attack(Skill.NEEDLE_SLASH, 2);
        attack(Skill.NEEDLE_STRIKE, 2);
        attack(Skill.DOWN_STRIKE, 2);
        attack(Skill.CLAWLINE, 7);
        attack(Skill.SILKSPEAR, 6);
        // Five hits of 4 leave a husk with 20 health almost dead, but only if each one lands despite the
        // moment of immunity the game grants after a hit.
        skill(Skill.THREAD_STORM, 3, () -> { }, () -> damaged && foe.getHealth() < 5);
        attack(Skill.SHARPDART, 5);
        attack(Skill.RUNE_RAGE, 4);
        attack(Skill.PALE_NAILS, 8);
        skill(Skill.CROSS_STITCH, 3, () -> {
            boolean hurt = Compat.hurt(level, hornet.mob, level.damageSources().mobAttack(foe), 5);
            check(!hurt && hornet.mob.getHealth() == hornet.mob.getMaxHealth(), "the parry should cancel the hit");
        }, () -> damaged);
        skill(Skill.BIND, 0, () -> hornet.mob.setHealth(10), () -> hornet.mob.getHealth() > 30);
        skill(Skill.SWIFT_STEP, 7, () -> { }, () -> hornet.mob.getX() > X + 2.5);
        skill(Skill.SILK_SOAR, 0, () -> { }, () -> peak > 8);
        skill(Skill.FAYDOWN_CLOAK, 0, () -> { }, () -> peak > 5); // one jump alone peaks below 4
        // In free fall she would be on the ground long before the cast ends.
        skill(Skill.DRIFTERS_CLOAK, 0, () -> hornet.mob.setPos(X + 0.5, Y + 12, Z + 0.5),
                () -> hornet.mob.getY() > Y + 5 && hornet.mob.getHealth() == hornet.mob.getMaxHealth());
        Mob[] listener = new Mob[1];
        skill(Skill.NEEDOLIN, 0, () -> {
            // A monster that has picked a fight elsewhere should forget about it when she plays.
            listener[0] = summon("minecraft:husk", 4, 0);
            listener[0].setTarget(summon("minecraft:husk", 6, 0));
            check(listener[0].getTarget() != null, "the husk should have a target before the song");
        }, () -> listener[0].getTarget() == null);

        step("she lands from a leap unhurt", 400, () -> {
            reset(0);
            hornet.force(Skill.SILK_SOAR);
        }, () -> peak > 8 && waited > 30 && hornet.mob.onGround() && hornet.mob.getHealth() == hornet.mob.getMaxHealth());
        // In free fall she would have landed after about 35 ticks.
        after("a long fall without any skill becomes a glide", 40, () -> {
            reset(0);
            hornet.mob.setPos(X + 0.5, Y + 14, Z + 0.5);
        }, () -> hornet.mob.getY() > Y + 3);
        step("in costume she carries her needle and wears her mask", 1, () -> reset(0), () ->
                hornet.mob.getMainHandItem().is(Compat.NEEDLE) && hornet.mob.getItemBySlot(EquipmentSlot.HEAD).is(Items.SKELETON_SKULL)
                        && !hornet.mob.isInvisible() && HornetModel.partsOn(hornet.mob).isEmpty());

        skill(Skill.CLING_GRIP, 0, () -> {
            run("fill " + (X + 2) + " -60 " + (Z - 2) + " " + (X + 2) + " -55 " + (Z + 2) + " minecraft:stone");
            foe = summon("minecraft:husk", 4, 6);
            hornet.mob.setPos(X + 1.4, Y, Z + 0.5);
            hornet.force(Skill.CLING_GRIP); // again, now that there is a wall and someone up there to aim at
        }, "cling_grip climbs a wall", () -> peak > 3);
        step("she kills a monster unaided", 600, () -> {
            run("fill " + (X + 2) + " -60 " + (Z - 2) + " " + (X + 2) + " -55 " + (Z + 2) + " minecraft:air");
            reset(8);
        }, () -> !foe.isAlive());
        Mob[] bystanders = new Mob[2];
        skill(Skill.THREAD_STORM, 3, () -> {
            bystanders[0] = summon("minecraft:zombified_piglin", -2, 0);
            bystanders[1] = summon("minecraft:villager", 0, 0);
            bystanders[1].setNoAi(true);
        }, "her area attacks spare neutral monsters and bystanders", () -> damaged
                && bystanders[0].getHealth() == bystanders[0].getMaxHealth()
                && bystanders[1].getHealth() == bystanders[1].getMaxHealth());
    }

    private void world() {
        Mob[] others = new Mob[2];
        after("golems and wolves leave her alone", 100, () -> {
            reset(0);
            others[0] = summon("minecraft:iron_golem", 3, 0);
            others[1] = summon("minecraft:wolf", -3, 0);
        }, () -> others[0].getTarget() == null && others[1].getTarget() == null
                && hornet.mob.getHealth() == hornet.mob.getMaxHealth());
        after("Peaceful does not remove her", 40, () -> run("difficulty peaceful"), () -> hornet.mob.isAlive());
        int[] before = new int[1];
        step("/hornet summon works, in Peaceful too", 5, () -> {
            before[0] = HornetMod.all().size();
            run(AT_HOME + "hornet summon");
        }, () -> HornetMod.all().size() == before[0] + 1);
        step("/hornet skill works", 5, () -> {
            run("difficulty normal");
            reset(0);
            run(AT_HOME + "hornet skill silk_soar");
        }, () -> hornet.casting() == Skill.SILK_SOAR);

        FakePlayer sleeper = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "Sleeper"));
        step("a bed ignores her but not a real monster", 1, () -> reset(0), () -> {
            // Compared with each other because the result type differs between Fabric API versions.
            var beds = EntitySleepEvents.ALLOW_NEARBY_MONSTERS.invoker();
            BlockPos bed = BlockPos.containing(HOME);
            var noOpinion = beds.allowNearbyMonsters(sleeper, bed, true);
            var alone = beds.allowNearbyMonsters(sleeper, bed, false);
            summon("minecraft:husk", 3, 0);
            var crowded = beds.allowNearbyMonsters(sleeper, bed, false);
            return alone != noOpinion && crowded == noOpinion;
        });
    }

    private void friendship() {
        FakePlayer rude = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "Rude"));
        FakePlayer kind = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "Kind"));
        int needed = HornetMod.config.silkToBefriend();
        step("attacking her makes her refuse silk", 1, () -> {
            reset(0);
            hold(rude, new ItemStack(Items.STRING, 64));
            check(Compat.hurt(level, hornet.mob, level.damageSources().playerAttack(rude), 1), "a stranger can hurt her");
        }, () -> click(rude) == InteractionResult.FAIL && silk(rude) == 64);
        step("a wild Hornet stays once she is given silk, and a doubled click counts once", 1, () -> {
            wild();
            hold(kind, new ItemStack(Items.STRING, 64));
            check(!hornet.mob.isPersistenceRequired(), "a wild Hornet should be able to wander off");
        }, () -> click(kind) == InteractionResult.SUCCESS && click(kind) == InteractionResult.SUCCESS
                && hornet.bond().trustOf(kind.getUUID()) == 1 && hornet.mob.isPersistenceRequired() && silk(kind) == 63);
        int[] silkBefore = new int[1];
        await("a Hornet with one gift unloads", () -> {
            silkBefore[0] = hornet.silk();
            run("forceload remove all");
        }, () -> HornetMod.all().isEmpty());
        reloaded("she remembers the gift and her silk after loading", () -> hornet.mob.isAlive()
                && hornet.bond().trustOf(kind.getUUID()) == 1 && hornet.silk() == silkBefore[0] && silkBefore[0] > 0);
        step("silk earns her friendship", 200, () -> { }, () -> {
            click(kind);
            click(kind); // a doubled packet must not cost a second string
            return hornet.bond().isFriend(kind.getUUID());
        });
        step("it took exactly " + needed + " string", 1, () -> { }, () -> silk(kind) == 64 - needed);
        step("a friend cannot hurt her, a stranger can", 1, () -> { }, () ->
                !Compat.hurt(level, hornet.mob, level.damageSources().playerAttack(kind), 1)
                        && Compat.hurt(level, hornet.mob, level.damageSources().playerAttack(rude), 1));

        // The rest needs her friend to be in the world. A spectator, so that no monsters spawn around them.
        step("she follows her friend", 400, () -> {
            kind.setGameMode(GameType.SPECTATOR);
            place(kind, HOME.add(28, 0, 0));
            check(level.addFreshEntity(kind), "her friend could not join the world");
        }, () -> hornet.mob.distanceTo(kind) < 5.5);
        // Her friend here has no client mod, so nothing is sent; this is what a game with it would be told.
        after("her status for her friend's display is her health and silk", 2,
                () -> check(Compat.hurt(level, hornet.mob, level.damageSources().magic(), 6), "magic can hurt her"),
                () -> hornet.status().health() == hornet.mob.getHealth() && hornet.status().healthShare() < 0.95f
                        && hornet.status().maxHealth() == hornet.mob.getMaxHealth()
                        && hornet.status().silk() == hornet.silk() && hornet.status().maxSilk() == 9
                        && !hornet.status().staying());
        step("her song mends her friend", 120, () -> hornet.force(Skill.NEEDOLIN),
                () -> kind.hasEffect(MobEffects.REGENERATION));
        step("a kill with a single hit counts as her friend's", 60, () -> {
            foe = summonAt("minecraft:husk", hornet.mob.position().add(2, 0, 0));
            foe.setHealth(1);
        }, () -> {
            // Not in the husk's very first tick: before 1.21.5 the game dates the credit by the victim's age.
            if (waited == 3 && foe.isAlive()) hornet.force(Skill.NEEDLE_SLASH);
            return !foe.isAlive() && !level.getEntitiesOfClass(ExperienceOrb.class, EVERYWHERE, orb -> true).isEmpty();
        });
        Mob[] cow = new Mob[1];
        after("she leaves the animals her friend hits alone", 60, () -> {
            cow[0] = summonAt("minecraft:cow", hornet.mob.position().add(-2, 0, 0));
            kind.setLastHurtMob(cow[0]);
        }, () -> cow[0].getHealth() == cow[0].getMaxHealth());
        // Monsters cannot go for a spectator, so her friend is one of the living for this one step.
        Mob[] near = new Mob[1];
        boolean[] engaged = new boolean[1];
        step("she leaves her fight for a monster that attacks her friend", 100, () -> {
            clearFoes();
            kind.setGameMode(GameType.SURVIVAL);
            place(kind, hornet.mob.position().add(3, 0, 0));
            near[0] = summonAt("minecraft:husk", hornet.mob.position().add(-2, 0, 0));
            engaged[0] = false;
        }, () -> {
            near[0].setHealth(near[0].getMaxHealth()); // so that only her own choice can end that fight
            if (!engaged[0]) {
                if (hornet.target() != near[0]) return false;
                engaged[0] = true;
                foe = summonAt("minecraft:husk", hornet.mob.position().add(6, 0, 0));
                ((Mob) foe).setTarget(kind);
                check(((Mob) foe).getTarget() == kind, "the husk should be after her friend");
            }
            return hornet.target() == foe;
        });
        step("she is at her friend's side when a monster reaches them", 100, () -> {
            clearFoes();
            hornet.mob.setPos(HOME.x, HOME.y, HOME.z);
            place(kind, HOME.add(14, 0, 0));
            near[0] = summon("minecraft:husk", -2, 0);
            hornet.force(Skill.PALE_NAILS);
            kind.setOnGround(false); // knocked off their feet by the blows
            foe = summon("minecraft:husk", 16, 0);
            ((Mob) foe).setTarget(kind);
        }, () -> hornet.mob.distanceTo(kind) < 5 && hornet.target() == foe);
        step("she gives up on an enemy she cannot reach", 400, () -> {
            clearFoes();
            kind.setGameMode(GameType.SPECTATOR);
            hornet.mob.setPos(HOME.x, HOME.y, HOME.z);
            place(kind, HOME.add(2, 0, 0));
            foe = summon("minecraft:husk", 3, 12);
            foe.setNoGravity(true);
            platform("stone");
            engaged[0] = false;
        }, () -> {
            if (!engaged[0]) {
                Compat.endInvulnerability(hornet.mob);
                Compat.hurt(level, hornet.mob, level.damageSources().mobAttack(foe), 1);
                engaged[0] = hornet.target() == foe;
                return false;
            }
            return hornet.target() == null && foe.isAlive();
        });
        step("she teleports to a friend she cannot walk to", 200, () -> {
            clearFoes();
            hornet.mob.setPos(HOME.x, HOME.y, HOME.z);
            place(kind, HOME.add(3, 10, 0)); // on the roof
        }, () -> hornet.mob.distanceTo(kind) < 3);
        step("the platform is gone again", 1, () -> {
            platform("air");
            clearFoes();
            hornet.mob.setPos(X + 26.5, Y, Z + 0.5); // where the next step expects her
            place(kind, HOME.add(23, 0, 0));
        }, () -> true);
        // Still inside the area this test keeps loaded, so that she can be unloaded and loaded again below.
        step("she teleports to a friend who got far away", 400, () -> {
            place(kind, HOME.add(-15.5, 0, 0));
            check(hornet.mob.distanceTo(kind) > 24, "her friend should be out of walking range");
        }, () -> hornet.mob.distanceTo(kind) < 3);
        step("an empty hand tells her to stay", 10, () -> {
            kind.discard();
            kind.setGameMode(GameType.SURVIVAL);
            hold(kind, ItemStack.EMPTY);
        }, () -> {
            if (!hornet.bond().staying()) click(kind);
            return hornet.bond().staying();
        });

        Vec3[] spot = new Vec3[1];
        after("told to stay, she stays put", 200, () -> spot[0] = hornet.mob.position(),
                () -> hornet.mob.position().distanceTo(spot[0]) < 0.5);

        // From Minecraft 26.2 the game refuses to load monsters in Peaceful; she must come back all the same.
        await("she unloads with her chunk", () -> {
            run("difficulty peaceful");
            run("forceload remove all");
        }, () -> HornetMod.all().isEmpty());
        await("she loads again in Peaceful and remembers her friend", () -> run("forceload add " + AREA), () ->
                HornetMod.all().stream().anyMatch(b -> b.mob.isAlive() && b.bond().isFriend(kind.getUUID()) && b.bond().staying()));
    }

    private void customModel() {
        int pieces = HornetMod.rig.parts().size();
        after("with her own model the skeleton is hidden and carries every part", 5, () -> {
            run("difficulty normal");
            HornetMod.customLook = true;
            reset(0);
        }, () -> HornetModel.partsOn(hornet.mob).size() == pieces && hornet.mob.isInvisible()
                && hornet.mob.getMainHandItem().isEmpty());
        skill(Skill.SILK_SOAR, 0, () -> { }, "her model stays on her through a leap",
                () -> peak > 8 && HornetModel.partsOn(hornet.mob).size() == pieces);
        skill(Skill.NEEDLE_SLASH, 2, () -> { }, "she still fights with her own model", () -> damaged);
        await("her model unloads with her", () -> run("forceload remove all"),
                () -> HornetMod.all().isEmpty() && modelParts() == 0);
        reloaded("her model is whole and not doubled after loading",
                () -> HornetModel.partsOn(hornet.mob).size() == pieces && modelParts() == pieces);
        await("switching looks: she unloads", () -> {
            HornetMod.customLook = false;
            run("forceload remove all");
        }, () -> HornetMod.all().isEmpty());
        reloaded("a Hornet saved with her own model takes the costume when the look is switched",
                () -> modelParts() == 0 && !hornet.mob.isInvisible() && !hornet.mob.getMainHandItem().isEmpty());
        step("nothing of her model is left when she dies", 61, () -> {
            HornetMod.customLook = true;
            reset(0);
        }, () -> {
            if (waited == 10) run("kill @e[type=minecraft:wither_skeleton]");
            return waited >= 60 && HornetMod.all().isEmpty() && modelParts() == 0;
        });
    }

    /** Loads the test area again and judges her 30 ticks after she is back. */
    private void reloaded(String name, BooleanSupplier check) {
        int[] since = new int[1];
        await(name, () -> {
            since[0] = -1;
            run("forceload add " + AREA);
        }, () -> {
            if (HornetMod.all().isEmpty()) return false;
            if (since[0] < 0) since[0] = waited;
            if (waited - since[0] < 30) return false;
            adopt();
            return check.getAsBoolean();
        });
    }

    private int modelParts() {
        return level.getEntitiesOfClass(Display.ItemDisplay.class, EVERYWHERE, d -> d.hasAttached(HornetMod.PART)).size();
    }

    // ---------------------------------------------------------------- helpers

    private void attack(Skill skill, double distance) {
        skill(skill, distance, () -> { }, () -> damaged);
    }

    private void skill(Skill skill, double foeDistance, Runnable during, BooleanSupplier result) {
        skill(skill, foeDistance, during, skill.id(), result);
    }

    /**
     * Casts a skill with a still husk that far away (0 for none). The result is judged once, at the moment
     * the cast ends, so that whatever she decides to do next cannot make a broken skill look fine.
     */
    private void skill(Skill skill, double foeDistance, Runnable during, String name, BooleanSupplier result) {
        Boolean[] verdict = new Boolean[1];
        step(name, skill.duration + 40, () -> {
            reset(foeDistance);
            hornet.force(skill);
            during.run();
        }, () -> {
            if (hornet.casting() == skill) return false;
            if (verdict[0] == null) verdict[0] = result.getAsBoolean();
            return verdict[0];
        });
    }

    /** Clears the area and puts a fresh, summoned Hornet at its centre. */
    private void reset(double foeDistance) {
        clear();
        check(HornetMod.spawn(level, HOME, true), "spawn");
        adopt();
        if (foeDistance > 0) foe = summon("minecraft:husk", foeDistance, 0);
    }

    /** Like {@link #reset} but with a Hornet that wandered in by herself. */
    private void wild() {
        clear();
        check(HornetMod.spawn(level, HOME, false), "spawn");
        adopt();
    }

    /** A roof of this block over the centre, too wide for her to get around. */
    private void platform(String block) {
        run("fill " + (X - 12) + " " + (Y + 9) + " " + (Z - 12) + " " + (X + 16) + " " + (Y + 9) + " " + (Z + 12)
                + " minecraft:" + block);
    }

    /** Removes every creature but her. */
    private void clearFoes() {
        for (Mob mob : level.getEntitiesOfClass(Mob.class, EVERYWHERE, e -> e != hornet.mob)) mob.discard();
        foe = null;
    }

    private void clear() {
        for (Entity entity : level.getEntitiesOfClass(Entity.class, EVERYWHERE, e -> e instanceof Mob || e instanceof ExperienceOrb)) {
            entity.discard();
        }
        foe = null;
        peak = 0;
        damaged = false;
    }

    private void adopt() {
        hornet = HornetMod.all().stream().filter(b -> b.mob.isAlive()).findFirst().orElseThrow();
        hornet.mob.setOnGround(true);
    }

    /** Summons a mob east of the centre. Monsters get no AI, so they stand still as targets. */
    private Mob summon(String type, double east, double up) {
        return summonAt(type, HOME.add(east, up, 0));
    }

    private Mob summonAt(String type, Vec3 pos) {
        List<Mob> before = level.getEntitiesOfClass(Mob.class, EVERYWHERE, e -> true);
        // The empty tag matters: without one the game randomises the mob, and now and then makes a chicken jockey.
        run("execute in minecraft:overworld run summon " + type + " " + pos.x + " " + pos.y + " " + pos.z + " {}");
        Mob summoned = level.getEntitiesOfClass(Mob.class, EVERYWHERE, e -> !before.contains(e))
                .stream().findFirst().orElseThrow(() -> new AssertionError("could not summon " + type));
        if (summoned instanceof Enemy) summoned.setNoAi(true);
        return summoned;
    }

    private static void place(FakePlayer player, Vec3 pos) {
        player.setPos(pos.x, pos.y, pos.z);
        player.setOnGround(true);
    }

    private InteractionResult click(FakePlayer player) {
        return UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hornet.mob, null);
    }

    private static void hold(FakePlayer player, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    private static int silk(FakePlayer player) {
        return player.getItemInHand(InteractionHand.MAIN_HAND).getCount();
    }

    private void run(String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    private void step(String name, int limit, Runnable start, BooleanSupplier done) {
        steps.add(new Step(name, limit, 0, start, done));
    }

    /** A step that waits for chunks to load, unload or save, which takes real time however fast the ticks go. */
    private void await(String name, Runnable start, BooleanSupplier done) {
        steps.add(new Step(name, 0, 90, start, done));
    }

    /** A check that must hold after exactly this many ticks. */
    private void after(String name, int ticks, Runnable start, BooleanSupplier check) {
        steps.add(new Step(name, ticks, 0, start, () -> waited >= ticks && check.getAsBoolean()));
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
