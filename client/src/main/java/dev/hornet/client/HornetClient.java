package dev.hornet.client;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client mod. The mod that drives her is nested in this jar, which is what makes single-player
 * worlds work. What this mod adds itself is her friend's display of her health and silk.
 */
public final class HornetClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("hornet-client");

    @Override
    public void onInitializeClient() {
        ClientCompat.start();
        LOG.info("The Hornet client mod is loaded; it shows your Hornet's health and silk");
    }
}
