package dev.hornet;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** config/hornet.properties, created with defaults on first start. */
public record HornetConfig(int silkToBefriend, boolean naturalSpawns, double spawnChancePerMinute) {
    static HornetConfig load(Path file) {
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException e) {
                HornetMod.LOG.warn("Could not read {}, using defaults", file, e);
            }
        } else {
            p.setProperty("silkToBefriend", "8");
            p.setProperty("naturalSpawns", "true");
            p.setProperty("spawnChancePerMinute", "0.02");
            try {
                Files.createDirectories(file.getParent());
                try (Writer out = Files.newBufferedWriter(file)) {
                    p.store(out, "Hornet mod");
                }
            } catch (IOException e) {
                HornetMod.LOG.warn("Could not write {}", file, e);
            }
        }
        return new HornetConfig(
                Math.max(1, (int) number(p, "silkToBefriend", 8)),
                Boolean.parseBoolean(p.getProperty("naturalSpawns", "true").trim()),
                Math.clamp(number(p, "spawnChancePerMinute", 0.02), 0, 1));
    }

    private static double number(Properties p, String key, double fallback) {
        try {
            return Double.parseDouble(p.getProperty(key, String.valueOf(fallback)).trim());
        } catch (NumberFormatException e) {
            HornetMod.LOG.warn("{} is not a number, using {}", key, fallback);
            return fallback;
        }
    }
}
