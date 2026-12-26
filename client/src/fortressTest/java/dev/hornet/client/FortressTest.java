package dev.hornet.client;

import dev.hornet.FortressProbe;
import dev.hornet.core.StatusView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A player in iron armour, in survival mode, who never strikes a blow, walks through a Nether fortress to its
 * blaze spawner, stands there for twenty seconds and walks back. Only Hornet can keep them alive. It ends with
 * "FORTRESS RESULT PASSED" if the player got back, otherwise with "FORTRESS RESULT FAILED".
 *
 * scripts/fortress-test.sh starts it and describes the settings.
 */
public final class FortressTest implements FabricClientGameTest {
    private static final Logger LOG = LoggerFactory.getLogger("hornet");
    private static final int ROUTE = 110;
    private static final int TIME_LIMIT = 3000;
    private static final int STAY = 400;
    /** The player waits while there is fighting near them, but no longer than this, and then walks on for a while. */
    private static final int WAIT = 200;
    private static final int WALK_ON = 100;

    private final boolean alone = "1".equals(System.getenv("FORTRESS_ALONE"));
    private final boolean film = "1".equals(System.getenv("FORTRESS_FILM"));
    private final Path frames = FabricLoader.getInstance().getGameDir().resolve("frames");
    private final ExecutorService writer = Executors.newFixedThreadPool(2);

    // The walker's state.
    private float yaw;
    private List<BlockPos> path = List.of();
    private Vec3 last = Vec3.ZERO;
    private Vec3 anchor = Vec3.ZERO;
    private int still;
    private int recentre;

    @Override
    public void runTest(ClientGameTestContext context) {
        String seed = System.getenv().getOrDefault("FORTRESS_SEED", "1");
        context.runOnClient(client -> {
            client.options.gamma().set(1.0);
            client.options.renderDistance().set(film ? 8 : 5);
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        });
        context.getInput().resizeWindow(film ? 854 : 320, film ? 480 : 240);
        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(settings -> {
            settings.setSeed(seed);
            settings.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
            settings.setDifficulty(Difficulty.NORMAL);
            settings.setAllowCommands(true);
        }).create()) {
            String outcome = run(context, world.getServer());
            boolean passed = outcome.equals("player got back alive");
            LOG.info("FORTRESS RESULT {}: seed {}, {}", passed ? "PASSED" : "FAILED", seed, outcome);
        } finally {
            writer.shutdown();
            try {
                if (!writer.awaitTermination(60, TimeUnit.SECONDS)) LOG.error("Some frames were not written.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private String run(ClientGameTestContext context, TestServerContext server) {
        StatusDisplay.mode(StatusView.Mode.ALWAYS);
        if (!server.computeOnServer(s -> FortressProbe.plan(s, ROUTE))) return "found no fortress with a route to a blaze spawner";
        server.runOnServer(s -> FortressProbe.enter(s, !alone));
        context.waitTicks(40);
        boolean friend = alone;
        for (int i = 0; i < 30 && !friend; i++) {
            friend = server.computeOnServer(FortressProbe::giveSilk);
            context.waitTicks(3);
        }
        if (!friend) return "string did not make her the player's friend";
        if (!server.computeOnServer(FortressProbe::begin)) return "the player cannot be hurt";
        String outcome = walk(context, server);
        context.getInput().releaseKey(options -> options.keyUp);
        context.getInput().releaseKey(options -> options.keyJump);
        server.runOnServer(s -> FortressProbe.report(outcome));
        return outcome;
    }

    private String walk(ClientGameTestContext context, TestServerContext server) {
        BlockPos goal = server.computeOnServer(s -> FortressProbe.spawner());
        boolean returning = false;
        int waited = 0;
        int walkOn = 0;
        int stay = 0;
        for (int t = 0; t < TIME_LIMIT; t++) {
            FortressProbe.View view = server.computeOnServer(FortressProbe::watch);
            if (view.dead()) return "player died";

            boolean moving = true;
            if (walkOn > 0) {
                walkOn--;
            } else if (view.foe() != null || view.herFight() != null) {
                moving = false;
                if (++waited > WAIT) {
                    waited = 0;
                    walkOn = WALK_ON;
                }
            } else {
                waited = 0;
            }
            if (stay > 0) {
                moving = false;
                if (--stay == 0) {
                    returning = true;
                    goal = server.computeOnServer(s -> FortressProbe.start());
                    path = List.of();
                }
            }

            float wantedYaw = yaw;
            boolean jump = false;
            if (moving) {
                BlockPos to = goal;
                if (path.isEmpty() || t % 20 == 0) path = server.computeOnServer(s -> FortressProbe.path(view.feet(), to));
                int at = nearestOnPath(view.pos());
                if (path.isEmpty()) {
                    moving = false; // in the air, or knocked off the route
                } else if (at == path.size() - 1) {
                    if (returning) return "player got back alive";
                    server.runOnServer(s -> FortressProbe.note("player reaches the blaze spawner and stands there"));
                    stay = STAY;
                    moving = false;
                } else {
                    Vec3 step = nextStep(view.pos(), at, t).subtract(view.pos());
                    wantedYaw = yawTowards(step);
                    still = last.distanceTo(view.pos()) < 0.03 ? still + 1 : 0;
                    jump = path.get(at + 1).getY() > view.pos().y + 0.6 || still > 10;
                }
            }
            Vec3 watched = view.herFight() != null ? view.herFight() : view.foe();
            if (!moving && watched != null) wantedYaw = yawTowards(watched.subtract(view.pos()));
            last = view.pos();

            float turn = Mth.wrapDegrees(wantedYaw - yaw);
            float most = moving ? 45 : 12;
            yaw += Math.clamp(turn, -most, most);
            boolean go = moving && Math.abs(turn) < 60;
            context.runOnClient(client -> {
                if (client.player == null) return;
                client.player.setYRot(yaw);
                client.player.setXRot(12);
                if (!film) return;
                FortressCamera.tick(client, client.level.getEntity(view.herId()), client.level.getEntity(view.targetId()));
                // Only this client's picture is brighter for it; the server knows of no such effect.
                client.player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false, false));
            });
            if (go) context.getInput().holdKey(options -> options.keyUp);
            else context.getInput().releaseKey(options -> options.keyUp);
            if (go && jump) context.getInput().holdKey(options -> options.keyJump);
            else context.getInput().releaseKey(options -> options.keyJump);
            context.waitTick();
            if (film) frame(context, t);
        }
        return "time up, the player may have got stuck";
    }

    private int nearestOnPath(Vec3 pos) {
        int nearest = -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < path.size(); i++) {
            double d = Vec3.atBottomCenterOf(path.get(i)).distanceToSqr(pos);
            if (d < best) {
                best = d;
                nearest = i;
            }
        }
        return nearest;
    }

    /** The next cell of the path; or, after a second without progress, the middle of this one, to get off a corner. */
    private Vec3 nextStep(Vec3 pos, int at, int t) {
        Vec3 to = Vec3.atBottomCenterOf(path.get(at + 1));
        if (recentre > 0) {
            Vec3 middle = Vec3.atBottomCenterOf(path.get(at));
            boolean off = middle.subtract(pos).horizontalDistance() > 0.15;
            recentre = off ? recentre - 1 : 0;
            if (off) to = middle;
        }
        if (t % 20 == 0) {
            if (anchor.distanceTo(pos) < 0.7) recentre = 12;
            anchor = pos;
        }
        return to;
    }

    private static float yawTowards(Vec3 direction) {
        return (float) (Mth.atan2(direction.z, direction.x) * 180 / Math.PI) - 90;
    }

    /** Saves the frame on screen. Unlike the test API's own screenshot this costs no game ticks. */
    private void frame(ClientGameTestContext context, int t) {
        context.runOnClient(client -> Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> writer.execute(() -> {
            try (image) {
                Files.createDirectories(frames);
                image.writeToFile(frames.resolve(String.format("%05d.png", t)));
            } catch (IOException e) {
                LOG.error("Could not write a frame", e);
            }
        })));
    }
}
