package dev.hornet.client;

import dev.hornet.StatusProbe;
import dev.hornet.core.Status;
import dev.hornet.core.StatusFeed;
import dev.hornet.core.StatusView;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs in a real game client: opens a single-player world, makes the player a Hornet's friend and checks
 * that the status display gets her numbers from the server and is drawn when it should be. It prints one
 * "CLIENT ok/FAIL" line per check and "CLIENT RESULT PASSED/FAILED" at the end.
 *
 * The one picture it takes is of the display alone: the camera points straight up, away from her.
 */
public final class StatusClientTest implements FabricClientGameTest {
    private static final Logger LOG = LoggerFactory.getLogger("hornet");
    private int failures;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Boolean.getBoolean("hornet.fortress")) return; // that is FortressRun's turn
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            context.waitTicks(40);
            // Daylight and no monsters, so that she has nothing to fight and stays on the ground; and the
            // camera straight up at the sky from the start, so that she is not in the picture taken below.
            server.runOnServer(StatusProbe::calm);
            context.runOnClient(client -> client.player.setXRot(-90));
            StatusDisplay.mode(StatusView.Mode.ALWAYS);

            check("the server knows this game has the client mod", server.computeOnServer(StatusProbe::playerHasClientMod));
            check("nothing is shown before there is a Hornet", settled(context, () -> StatusDisplay.drawn) == 0);

            check("she can be summoned", server.computeOnServer(s -> StatusProbe.summon(s, 0, 0, -4)));
            context.waitTicks(20);
            check("nothing is shown for a Hornet who is not your friend", settled(context, () -> StatusDisplay.drawn) == 0);

            boolean friend = false;
            for (int i = 0; i < 40 && !friend; i++) {
                friend = server.computeOnServer(StatusProbe::giveSilk);
                context.waitTicks(3);
            }
            check("string made her this player's friend", friend);
            context.waitTicks(StatusFeed.HEARTBEAT + 5);

            Status sent = server.computeOnServer(s -> StatusProbe.status());
            int id = server.computeOnServer(s -> StatusProbe.id());
            check("the client was told about her", context.computeOnClient(client -> StatusDisplay.VIEW.entityId()) == id);
            Status shown = context.computeOnClient(client -> StatusDisplay.shownNow());
            check("the display has the server's numbers", sent != null && sent.equals(shown), sent + " against " + shown);
            check("the display is drawn every frame in the always mode", growing(context));

            float before = shown == null ? 0 : shown.health();
            check("she can be hurt", server.computeOnServer(s -> StatusProbe.hurt(s, 8)));
            context.waitTicks(5);
            Status after = context.computeOnClient(client -> StatusDisplay.shownNow());
            check("a change reaches the display at once", after != null && after.health() < before - 4, before + " then " + after);

            Path out = FabricLoader.getInstance().getGameDir().resolve("screenshots");
            context.takeScreenshot(TestScreenshotOptions.of("status_display").disableCounterPrefix().withDestinationDir(out));

            // The camera stays on the sky. Whether a direction counts as looking at her is plain arithmetic
            // with unit tests of its own; here the display is told that the player looked, as its own tick
            // does when the arithmetic says so.
            StatusDisplay.mode(StatusView.Mode.LOOKING);
            context.waitTicks(StatusView.LINGER + 10);
            check("in the looking mode it is hidden while the player looks elsewhere", !growing(context));
            context.runOnClient(client -> StatusDisplay.noteLooked());
            check("it is shown once the player has looked at her", growing(context));
            context.waitTicks(StatusView.LINGER + 10);
            check("and goes again a few seconds later", !growing(context));

            StatusDisplay.mode(StatusView.Mode.NEVER);
            context.waitTicks(5);
            check("the never mode shows nothing", !growing(context));
        } catch (Throwable t) {
            LOG.error("CLIENT FAIL the test threw", t);
            failures++;
        }
        LOG.info("CLIENT RESULT {}", failures == 0 ? "PASSED" : "FAILED");
        if (failures > 0) throw new AssertionError(failures + " client checks failed");
    }

    /** The counter's value once a few frames have gone by. */
    private static int settled(ClientGameTestContext context, java.util.function.IntSupplier counter) {
        context.waitTicks(10);
        return context.computeOnClient(client -> counter.getAsInt());
    }

    /** Whether the display was drawn during the next ten ticks. */
    private static boolean growing(ClientGameTestContext context) {
        int before = context.computeOnClient(client -> StatusDisplay.drawn);
        context.waitTicks(10);
        return context.computeOnClient(client -> StatusDisplay.drawn) > before;
    }

    private void check(String name, boolean ok) {
        check(name, ok, "");
    }

    private void check(String name, boolean ok, String detail) {
        LOG.info("CLIENT {} {}{}", ok ? "ok  " : "FAIL", name, ok || detail.isEmpty() ? "" : " (" + detail + ")");
        if (!ok) failures++;
    }
}
