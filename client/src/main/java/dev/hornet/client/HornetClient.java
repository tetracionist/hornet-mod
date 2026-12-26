package dev.hornet.client;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client mod. The mod that drives her is nested in this jar, which is what makes single-player
 * worlds work. What this mod adds itself is her friend's display of her health and silk, on the Minecraft
 * versions {@link ClientCompat} has it for.
 */
public final class HornetClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("hornet-client");

    @Override
    public void onInitializeClient() {
        boolean display = ClientCompat.start();
        LOG.info("The Hornet client mod is loaded; {}", display
                ? "it shows your Hornet's health and silk"
                : "on this Minecraft version it only brings the Hornet mod to this game's own worlds");
    }
}
