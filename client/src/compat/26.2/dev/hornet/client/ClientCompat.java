package dev.hornet.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;

/** Minecraft 26.2 and 26.3: a HUD element is handed the drawing surface and the frame timer. */
final class ClientCompat {
    private ClientCompat() {
    }

    /** Puts the status display on the screen. */
    static void start() {
        StatusDisplay.start();
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR,
                Identifier.fromNamespaceAndPath("hornet", "status"), (graphics, timer) -> StatusDisplay.draw(graphics));
    }
}
