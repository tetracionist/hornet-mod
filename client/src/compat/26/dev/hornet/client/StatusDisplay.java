package dev.hornet.client;

import dev.hornet.StatusPayload;
import dev.hornet.core.Status;
import dev.hornet.core.StatusFeed;
import dev.hornet.core.StatusView;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Your Hornet's health and silk in the top left corner of the screen: her name, a bar for her health with
 * the numbers beside it, and one square per silk. Text and plain rectangles only, so it needs no textures.
 * The server sends the numbers to her friend's game; see {@link StatusPayload}.
 */
final class StatusDisplay {
    private static final int X = 6, Y = 6, BAR_WIDTH = 80, BAR_HEIGHT = 5, PIP = 6, GAP = 2;
    private static final int PANEL = 0x90101014, NAME = 0xFFFFFFFF, NOTE = 0xFFA0A0A8;
    private static final int BAR_BACK = 0xFF2A1418, BAR_FILL = 0xFFD8384A, PIP_FULL = 0xFFF2F2F6, PIP_EMPTY = 0xFF34343C;

    static final StatusView VIEW = new StatusView();
    /** Counts the frames in which the display was drawn, for the client test. */
    static int drawn;
    private static StatusView.Mode mode = StatusView.Mode.LOOKING;
    private static long tick;

    private StatusDisplay() {
    }

    static void start() {
        mode = ClientConfig.statusMode();
        // Registering for the message is also what tells a server that this game has the client mod.
        ClientPlayNetworking.registerGlobalReceiver(StatusPayload.TYPE,
                (payload, context) -> VIEW.heard(payload.entityId(), payload.status(), tick));
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> VIEW.clear());
        ClientTickEvents.END_CLIENT_TICK.register(StatusDisplay::tick);
    }

    static void mode(StatusView.Mode value) {
        mode = value;
    }

    /** What would be drawn in this frame, or null for nothing. */
    static Status shownNow() {
        return VIEW.shown(tick, mode);
    }

    private static void tick(Minecraft client) {
        tick++;
        if (client.level == null) return;
        Entity camera = client.getCameraEntity();
        Entity her = VIEW.entityId() < 0 ? null : client.level.getEntity(VIEW.entityId());
        if (camera == null || her == null) return;
        Vec3 eye = camera.getEyePosition(1), view = camera.getViewVector(1), middle = her.getBoundingBox().getCenter();
        if (StatusView.aimsAt(new double[] {eye.x, eye.y, eye.z}, new double[] {view.x, view.y, view.z},
                new double[] {middle.x, middle.y, middle.z}, StatusFeed.RANGE)) {
            noteLooked();
        }
    }

    /** The player is looking at her in this tick. */
    static void noteLooked() {
        VIEW.lookedAtHer(tick);
    }

    /** Once per frame, as part of the HUD: hidden with it by F1. */
    static void draw(GuiGraphicsExtractor graphics) {
        Minecraft client = Minecraft.getInstance();
        Status status = shownNow();
        if (status == null || client.player == null) return;
        drawn++;
        Font font = client.font;
        String numbers = Math.round(status.health()) + "/" + Math.round(status.maxHealth());
        int width = Math.max(BAR_WIDTH + 4 + font.width(numbers), status.maxSilk() * (PIP + GAP) - GAP);
        int barY = Y + font.lineHeight + 2, pipY = barY + BAR_HEIGHT + 4;
        graphics.fill(X - 3, Y - 3, X + width + 3, pipY + PIP + 3, PANEL);

        graphics.text(font, "Hornet", X, Y, NAME);
        if (status.staying()) graphics.text(font, "waiting", X + font.width("Hornet "), Y, NOTE);

        graphics.fill(X, barY, X + BAR_WIDTH, barY + BAR_HEIGHT, BAR_BACK);
        graphics.fill(X, barY, X + Math.round(BAR_WIDTH * status.healthShare()), barY + BAR_HEIGHT, BAR_FILL);
        graphics.text(font, numbers, X + BAR_WIDTH + 4, barY - 2, NOTE);

        for (int i = 0; i < status.maxSilk(); i++) {
            int x = X + i * (PIP + GAP);
            graphics.fill(x, pipY, x + PIP, pipY + PIP, i < status.silk() ? PIP_FULL : PIP_EMPTY);
        }
    }
}
