package dev.hornet.client;

import dev.hornet.FortressProbe;
import dev.hornet.StatusProbe;
import dev.hornet.core.StatusView;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A survival player and a Hornet go through a real nether fortress together: string makes her a friend, then
 * they run from an outer bridge to a blaze spawner and fight there. The player is a real game client whose
 * keys are pressed by this script; everything Hornet does is her own. scripts/fortress-run.sh starts it.
 *
 * With -Dhornet.record=true it is drawn at 30 frames a second of game time, however long that takes, except
 * for the quiet waits between the spawner's waves.
 */
public final class FortressRun implements FabricClientGameTest {
    private static final Logger LOG = LoggerFactory.getLogger("hornet");
    private static final boolean RECORD = Boolean.getBoolean("hornet.record");
    /** Films both of them with {@link FollowCamera} instead of through the player's own views. */
    private static final boolean FOLLOW = Boolean.getBoolean("hornet.follow");
    private static final int SWORD = 0, BOW = 1, STRING = 2, POTION = 3, APPLE = 4;
    private static final int BLAZES = 6;
    private static final int TIME_LIMIT = 3600;

    private ClientGameTestContext context;
    private TestInput input;
    private TestServerContext server;
    private List<BlockPos> route;
    private int leg;
    private int tick;
    private int frame;
    private int lastCut = -1000;
    private int hornetId;
    private int quiet;
    private float yaw, pitch;

    /** What the player wants to do this tick. */
    private static final class Wish {
        Vec3 look;
        boolean forward, sprint, jump, use, hit, waiting;
        int slot = SWORD;
        CameraType camera = CameraType.THIRD_PERSON_BACK;
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Boolean.getBoolean("hornet.fortress")) return;
        this.context = context;
        input = context.getInput();
        context.runOnClient(client -> {
            client.options.renderDistance().set(8);
            client.options.simulationDistance().set(6);
            client.options.gamma().set(1.0);
            client.options.guiScale().set(2);
        });
        if (RECORD) input.resizeWindow(1280, 720);
        else input.resizeWindow(320, 180); // nobody watches, and small is quick
        try (TestSingleplayerContext world = context.worldBuilder()
                .adjustSettings(s -> s.setGenerateStructures(true)).create()) {
            server = world.getServer();
            String result = run();
            String kills = server.computeOnServer(s -> FortressProbe.kills());
            LOG.info("FORTRESS kills {}", kills);
            context.runOnClient(client -> FollowCamera.stop());
            LOG.info("FORTRESS RESULT {}", result);
        } catch (Throwable t) {
            LOG.error("FORTRESS RESULT failed: threw", t);
        }
    }

    private String run() {
        for (String command : new String[] {
                "gamerule minecraft:send_command_feedback false", "gamerule minecraft:spawn_mobs true",
                "difficulty normal", "gamemode survival @a", "clear @a",
                "item replace entity @a hotbar.0 with diamond_sword[enchantments={sharpness:3}]",
                "item replace entity @a hotbar.1 with bow[enchantments={power:3}]",
                "item replace entity @a hotbar.2 with string 8",
                "item replace entity @a hotbar.3 with potion[potion_contents={potion:\"long_fire_resistance\"}]",
                "item replace entity @a hotbar.4 with golden_apple 4",
                "item replace entity @a inventory.0 with arrow 64",
                "item replace entity @a armor.head with iron_helmet[enchantments={protection:2}]",
                "item replace entity @a armor.chest with diamond_chestplate[enchantments={protection:2}]",
                "item replace entity @a armor.legs with iron_leggings[enchantments={protection:2}]",
                "item replace entity @a armor.feet with diamond_boots[enchantments={feather_falling:4}]"}) {
            server.runCommand(command);
        }
        String trouble = settle();
        if (trouble != null) return trouble;
        FortressProbe.countKills();
        if (!server.computeOnServer(s -> FortressProbe.summon(s, route.get(3)))) return "failed: she did not appear";
        context.runOnClient(client -> client.gui.getChat().clearMessages(true));
        StatusDisplay.mode(StatusView.Mode.ALWAYS);
        Vec3 ahead = Vec3.atCenterOf(route.get(3)).add(0, 0.5, 0);
        context.runOnClient(client -> {
            float[] to = angles(client.player, ahead);
            client.player.setYRot(yaw = to[0]);
            client.player.setXRot(pitch = to[1]);
        });

        boolean friend = false;
        int calm = 0;
        for (tick = 0; tick < TIME_LIMIT; tick++) {
            if (!friend) friend = server.computeOnServer(FortressProbe::isFriend);
            if (server.computeOnServer(s -> FortressProbe.player(s).isDeadOrDying())) return "failed: the player died";
            int hornet = server.computeOnServer(s -> StatusProbe.id());
            if (hornet < 0) return "failed: Hornet died";
            int blazes = server.computeOnServer(s -> FortressProbe.blazesKilled());
            hornetId = hornet;
            boolean friends = friend;
            List<BlockPos> upcoming = List.copyOf(route.subList(leg, Math.min(route.size(), leg + 10)));
            if (context.computeOnClient(client -> strayed(client.player))
                    || tick % 10 == 0 && !server.computeOnServer(s -> FortressProbe.clear(s, upcoming))) {
                BlockPos goal = route.get(route.size() - 1);
                List<BlockPos> again = server.computeOnServer(s -> FortressProbe.route(s, goal));
                if (again != null) {
                    route = again;
                    leg = 0;
                }
            }
            Wish wish = context.computeOnClient(client -> decide(client, hornet, friends, blazes >= BLAZES));
            if (tick % 40 == 0) {
                LOG.info("FORTRESS tick {} cell {}/{} blazes {} {} | hornet {}", tick, leg, route.size(), blazes,
                        context.computeOnClient(c -> c.player.blockPosition().toShortString() + " health " + c.player.getHealth()),
                        server.computeOnServer(s -> FortressProbe.hornet()) + " | "
                                + server.computeOnServer(FortressProbe::surroundings));
                if (!RECORD) context.takeScreenshot(TestScreenshotOptions.of(String.format("tick_%04d", tick))
                        .disableCounterPrefix().withSize(640, 360)
                        .withDestinationDir(FRAMES.resolveSibling("screenshots")));
            }
            if (FOLLOW) wish.camera = CameraType.THIRD_PERSON_BACK;
            act(wish);
            if (blazes >= BLAZES && ++calm > 100) return "passed after " + tick / 20 + " seconds, " + rods() + " blaze rods";
        }
        return "failed: out of time";
    }

    /** Takes the player to the start of a route that is still open once the fortress's lava has flowed. */
    private String settle() {
        for (int skip = 0; ; skip++) {
            int passed = skip;
            FortressProbe.Route found = server.computeOnServer(s -> FortressProbe.find(s, passed));
            if (found == null) return "failed: no fortress to walk through";
            BlockPos start = found.cells().get(0);
            BlockPos goal = found.cells().get(found.cells().size() - 1);
            server.runCommand("execute in the_nether run tp @a " + (start.getX() + 0.5) + " " + start.getY() + " " + (start.getZ() + 0.5));
            // Fabric's own waits for chunks time out after this change of dimension, so simply give them a while.
            context.waitTicks(200);
            route = server.computeOnServer(s -> FortressProbe.route(s, goal));
            if (route != null && route.size() < 200) return null;
            LOG.info("FORTRESS lava has closed the way, trying the next spawner");
        }
    }

    private int rods() {
        return server.computeOnServer(s -> FortressProbe.player(s).getInventory().countItem(Items.BLAZE_ROD));
    }

    /** Presses the keys the player wants pressed, lets one tick pass and draws it. */
    private void act(Wish wish) {
        hold(o -> o.keyUp, wish.forward);
        hold(o -> o.keySprint, wish.sprint);
        hold(o -> o.keyJump, wish.jump);
        hold(o -> o.keyUse, wish.use);
        if (wish.hit) input.pressKey(o -> o.keyAttack);
        float fromYaw = yaw, fromPitch = pitch;
        context.runOnClient(client -> {
            if (client.player.getInventory().getSelectedSlot() != wish.slot) client.player.getInventory().setSelectedSlot(wish.slot);
            if (client.options.getCameraType() != wish.camera && tick - lastCut > 80) {
                client.options.setCameraType(wish.camera);
                lastCut = tick;
            }
            if (wish.look != null) {
                float[] to = angles(client.player, wish.look);
                yaw += Mth.clamp(Mth.wrapDegrees(to[0] - yaw) * 0.35f, -30, 30);
                pitch += Mth.clamp((to[1] - pitch) * 0.35f, -20, 20);
            }
            client.player.setYRot(yaw);
            client.player.setXRot(pitch);
        });
        context.waitTick();
        if (FOLLOW) context.runOnClient(client -> FollowCamera.tick(client.player, client.level.getEntity(hornetId)));
        quiet = wish.waiting ? quiet + 1 : 0;
        if (!RECORD || quiet > 50) return; // the film leaves out the long waits between the spawner's waves
        // Three frames for every two ticks of 1/20 second.
        float[] moments = tick % 2 == 0 ? new float[] {2 / 3f} : new float[] {1 / 3f, 1};
        for (float moment : moments) {
            // The game does not smooth the player's own view between ticks: a mouse moves it every frame.
            turn(Mth.lerp(moment, fromYaw, yaw), Mth.lerp(moment, fromPitch, pitch));
            context.takeScreenshot(TestScreenshotOptions.of(String.format("%06d", frame++)).disableCounterPrefix()
                    .withDeltaTicks(moment).withDestinationDir(FRAMES));
        }
        turn(yaw, pitch);
    }

    private static final Path FRAMES = FabricLoader.getInstance().getGameDir().resolve("frames");

    private void turn(float toYaw, float toPitch) {
        context.runOnClient(client -> {
            client.player.setYRot(toYaw);
            client.player.setXRot(toPitch);
        });
    }

    private void hold(Function<Options, KeyMapping> key, boolean down) {
        if (down) input.holdKey(key);
        else input.releaseKey(key);
    }

    // ---------------------------------------------------------------- the player's mind; client thread

    private boolean strayed(LocalPlayer player) {
        return player.onGround() && leg < route.size()
                && Vec3.atBottomCenterOf(route.get(leg)).distanceToSqr(player.position()) > 12;
    }

    private Wish decide(Minecraft client, int hornetId, boolean friends, boolean done) {
        LocalPlayer player = client.player;
        Wish wish = new Wish();
        Entity hornet = client.level.getEntity(hornetId);
        LivingEntity foe = StreamSupport.stream(client.level.entitiesForRendering().spliterator(), false)
                .filter(e -> e instanceof Enemy && e instanceof LivingEntity && e.isAlive() && e.getId() != hornetId)
                .filter(e -> !(e instanceof ZombifiedPiglin piglin) || piglin.isAggressive())
                .map(e -> (LivingEntity) e)
                .filter(e -> e.distanceTo(player) < 20 && player.hasLineOfSight(e))
                .min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
        double far = foe == null ? 99 : foe.distanceTo(player);

        if (player.getHealth() <= 9 && !player.hasEffect(MobEffects.REGENERATION)
                && player.getInventory().getItem(APPLE).is(Items.GOLDEN_APPLE)) {
            wish.slot = APPLE;
            wish.use = player.getInventory().getSelectedSlot() == APPLE;
            wish.look = foe == null ? null : foe.getEyePosition();
            return wish;
        }
        if (far < 3.6) {
            wish.look = foe.getBoundingBox().getCenter();
            wish.camera = CameraType.FIRST_PERSON;
            // Only ever swings at what is under the crosshair, so never at her.
            wish.hit = client.crosshairPickEntity == foe && player.getAttackStrengthScale(0) > 0.95f;
            return wish;
        }
        if (!friends) {
            wish.camera = CameraType.FIRST_PERSON;
            wish.slot = STRING;
            if (hornet != null) {
                wish.look = hornet.getBoundingBox().getCenter();
                wish.use = client.crosshairPickEntity == hornet;
                wish.forward = hornet.distanceTo(player) > 2.5;
            }
            return wish;
        }
        if (foe instanceof Blaze) {
            wish.slot = BOW;
            wish.camera = CameraType.FIRST_PERSON;
            // Lead a little upwards for the arrow's fall over the distance.
            wish.look = foe.getBoundingBox().getCenter().add(0, far * far * 0.0035, 0);
            boolean drawn = player.isUsingItem() && player.getTicksUsingItem() >= 21;
            wish.use = player.getInventory().getSelectedSlot() == BOW && !(drawn && aimedAt(player, wish.look) < 3);
            return wish;
        }
        if (route.size() - leg < 28 && player.getInventory().getItem(POTION).is(Items.POTION)) {
            wish.slot = POTION;
            wish.use = player.getInventory().getSelectedSlot() == POTION;
            return wish;
        }
        if (far < 7 && hornet != null) { // a skeleton coming for them: let it come, sword ready
            wish.look = foe.getEyePosition();
            return wish;
        }
        ItemEntity loot = StreamSupport.stream(client.level.entitiesForRendering().spliterator(), false)
                .filter(e -> e instanceof ItemEntity i && i.getItem().is(Items.BLAZE_ROD) && e.onGround()
                        && e.distanceTo(player) < 6 && Math.abs(e.getY() - player.getY()) < 0.6)
                .map(e -> (ItemEntity) e).min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
        if (loot != null) {
            wish.look = loot.position();
            wish.forward = aimedAt(player, loot.position()) < 40;
            return wish;
        }
        // Wait for her if she has fallen behind.
        if (leg >= route.size() - 1 || hornet == null || hornet.distanceTo(player) > 14) {
            wish.waiting = !done && leg >= route.size() - 1;
            wish.look = hornet == null || !done && leg >= route.size() - 1 ? null : hornet.getEyePosition();
            return wish;
        }
        walk(player, wish);
        return wish;
    }

    private void walk(LocalPlayer player, Wish wish) {
        for (int i = Math.min(route.size() - 1, leg + 4); i > leg; i--) {
            Vec3 cell = Vec3.atBottomCenterOf(route.get(i));
            if (Math.abs(cell.y - player.getY()) < 1.1 && cell.subtract(player.position()).horizontalDistance() < 0.8) {
                leg = i;
                break;
            }
        }
        BlockPos next = route.get(Math.min(route.size() - 1, leg + 1));
        BlockPos beyond = route.get(Math.min(route.size() - 1, leg + 2));
        Vec3 aim = Vec3.atBottomCenterOf(next).lerp(Vec3.atBottomCenterOf(beyond), 0.5).add(0, 1.4, 0);
        wish.look = aim;
        double off = Math.abs(Mth.wrapDegrees(angles(player, aim)[0] - yaw));
        wish.forward = off < 50;
        BlockPos later = route.get(Math.min(route.size() - 1, leg + 5));
        boolean straight = later.getX() == next.getX() || later.getZ() == next.getZ();
        wish.sprint = wish.forward && off < 15 && straight;
        // She runs behind the player, so look back at the two of them now and then.
        if (leg / 14 % 2 == 1) wish.camera = CameraType.THIRD_PERSON_FRONT;
        wish.jump = player.horizontalCollision && player.onGround() && next.getY() > player.getY() + 0.1;
    }

    private static float[] angles(LocalPlayer player, Vec3 to) {
        Vec3 d = to.subtract(player.getEyePosition());
        return new float[] {(float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) Math.toDegrees(-Math.atan2(d.y, d.horizontalDistance()))};
    }

    private static double aimedAt(LocalPlayer player, Vec3 to) {
        float[] a = angles(player, to);
        return Math.hypot(Mth.wrapDegrees(a[0] - player.getYRot()), a[1] - player.getXRot());
    }
}
