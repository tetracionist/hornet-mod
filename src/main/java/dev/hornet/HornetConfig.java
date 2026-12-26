package dev.hornet;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/** config/hornet.properties, created with defaults on first start. */
public record HornetConfig(int silkToBefriend, boolean naturalSpawns, double spawnChancePerMinute, Look look,
                           String resourcePackUrl, String resourcePackSha1, boolean resourcePackRequired,
                           boolean statusBar) {
    /** How she is shown: her own model (needs the resource pack), a skeleton in costume, or whichever is possible. */
    public enum Look { AUTO, CUSTOM, VANILLA }

    private static final String DEFAULTS = """
            # Hornet. The server reads this file when it starts.

            # Pieces of string a player must give her to become her friend.
            silkToBefriend=8

            # Whether a wild Hornet now and then appears near players in the Overworld, and the chance of
            # that per player and minute (0 to 1).
            naturalSpawns=true
            spawnChancePerMinute=0.02

            # How she looks.
            #   custom   her own model. Players need the resource pack below, or they see placeholder shapes.
            #   vanilla  a wither skeleton in costume. Needs no resource pack.
            #   auto     custom if this server has a resource pack to offer (see below), otherwise vanilla.
            look=auto

            # The resource pack with her model, offered to every player who joins while the custom look is on.
            #   resourcePackUrl       where players download it. Empty: the address built into this jar, which
            #                         is the pack published with the release. "none": do not offer a pack; use
            #                         this with look=custom if players get the pack some other way.
            #   resourcePackSha1      its SHA-1 checksum, only needed for a pack address of your own.
            #   resourcePackRequired  true makes players who decline the pack leave.
            resourcePackUrl=
            resourcePackSha1=
            resourcePackRequired=false

            # Whether her friend sees her health and silk in a bar at the top of the screen while near her.
            statusBar=true
            """;

    static HornetConfig load(Path file) {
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
            HornetMod.LOG.warn("Could not read {}, using defaults", file, e);
        }
        return new HornetConfig(
                Math.max(1, (int) number(p, "silkToBefriend", 8)),
                Boolean.parseBoolean(text(p, "naturalSpawns", "true")),
                Math.clamp(number(p, "spawnChancePerMinute", 0.02), 0, 1),
                look(text(p, "look", "auto")),
                text(p, "resourcePackUrl", ""),
                text(p, "resourcePackSha1", ""),
                Boolean.parseBoolean(text(p, "resourcePackRequired", "false")),
                Boolean.parseBoolean(text(p, "statusBar", "true")));
    }

    private static String text(Properties p, String key, String fallback) {
        return p.getProperty(key, fallback).trim();
    }

    private static double number(Properties p, String key, double fallback) {
        try {
            double value = Double.parseDouble(text(p, key, String.valueOf(fallback)));
            if (Double.isFinite(value)) return value;
        } catch (NumberFormatException e) {
            // reported below
        }
        HornetMod.LOG.warn("{} is not a number, using {}", key, fallback);
        return fallback;
    }

    private static Look look(String value) {
        try {
            return Look.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            HornetMod.LOG.warn("look must be auto, custom or vanilla, not '{}'; using auto", value);
            return Look.AUTO;
        }
    }
}
