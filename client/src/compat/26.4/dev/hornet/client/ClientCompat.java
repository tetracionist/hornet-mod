package dev.hornet.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;

/** Minecraft 26.4 and later: a HUD element is handed the drawing surface alone. */
final class ClientCompat {
    private ClientCompat() {
    }

    /** Returns whether this version has the status display. */
    static boolean start() {
        StatusDisplay.start();
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR,
                Identifier.fromNamespaceAndPath("hornet", "status"), StatusDisplay::draw);
        return true;
    }
}
