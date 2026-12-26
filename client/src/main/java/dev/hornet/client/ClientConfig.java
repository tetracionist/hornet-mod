package dev.hornet.client;

import dev.hornet.core.StatusView;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** config/hornet-client.properties, created with defaults on first start. */
public final class ClientConfig {
    private static final Logger LOG = LoggerFactory.getLogger("hornet-client");

    private static final String DEFAULTS = """
            # Hornet, in your own game. Read when the game starts.

            # When your Hornet's health and silk are shown on screen.
            #   looking  while you look at her, and for three seconds after
            #   always   whenever she is within 48 blocks of you
            #   never
            status=looking
            """;

    private ClientConfig() {
    }

    /** When to show her status, as the file says, or LOOKING if it cannot be read. */
    public static StatusView.Mode statusMode() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("hornet-client.properties");
        Properties p = new Properties();
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS);
            }
            try (Reader in = Files.newBufferedReader(file)) {
                p.load(in);
            }
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn("Could not read {}, using defaults", file, e);
        }
        String value = p.getProperty("status", "looking").trim();
        try {
            return StatusView.Mode.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            LOG.warn("status must be looking, always or never, not '{}'; using looking", value);
            return StatusView.Mode.LOOKING;
        }
    }
}
