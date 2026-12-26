package dev.hornet.client;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client mod. The mod that drives her is nested in this jar, which is what makes single-player
 * worlds work; code that needs a game client goes in this package.
 */
public final class HornetClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("hornet-client");

    @Override
    public void onInitializeClient() {
        LOG.info("The Hornet client mod is loaded; it brings the Hornet mod to this game's own worlds");
    }
}
