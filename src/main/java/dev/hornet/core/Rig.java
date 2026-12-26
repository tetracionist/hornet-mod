package dev.hornet.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * The pieces of her custom model and where each sits when she stands still. Read from hornet-rig.json,
 * which the resource pack generator writes next to the models, so the two cannot drift apart.
 *
 * <p>Positions here are in "body space": blocks, origin on the ground between her feet, +Y up, and she
 * faces +Z with her right hand towards -X. The rig file itself has her facing the other way (north, as
 * models are drawn), because the game turns every displayed item half round; {@link #read} converts.
 */
public record Rig(List<Part> parts) {
    public enum Kind { HEAD, CLOAK, FLAP, LEG_LEFT, LEG_RIGHT, NEEDLE }

    /**
     * @param model           name of the model in the resource pack
     * @param customModelData how Minecraft 1.21.1 selects that model
     * @param rest            where the part's pivot sits at rest
     * @param restYaw         radians the part is turned about the vertical at rest; the flaps use it to go
     *                        round the hem
     */
    public record Part(String name, Kind kind, String model, int customModelData, Vector3f rest, float restYaw) {
    }

    public Part first(Kind kind) {
        return parts.stream().filter(p -> p.kind() == kind).findFirst().orElseThrow();
    }

    public static Rig read(Reader json) {
        List<Part> parts = new ArrayList<>();
        JsonArray array = JsonParser.parseReader(json).getAsJsonObject().getAsJsonArray("parts");
        for (JsonElement element : array) {
            JsonObject o = element.getAsJsonObject();
            String name = o.get("name").getAsString();
            JsonArray pivot = o.getAsJsonArray("pivot");
            // Half a turn about the vertical: x and z change sign, and a turn about the vertical stays as it is.
            Vector3f rest = new Vector3f(-pivot.get(0).getAsFloat(), pivot.get(1).getAsFloat(), -pivot.get(2).getAsFloat());
            parts.add(new Part(name, kind(name), o.get("model").getAsString(), o.get("customModelData").getAsInt(),
                    rest, (float) Math.toRadians(o.get("yaw").getAsFloat())));
        }
        return new Rig(List.copyOf(parts));
    }

    private static Kind kind(String name) {
        if (name.startsWith("flap")) return Kind.FLAP;
        return switch (name) {
            case "head" -> Kind.HEAD;
            case "cloak" -> Kind.CLOAK;
            case "leg_left" -> Kind.LEG_LEFT;
            case "leg_right" -> Kind.LEG_RIGHT;
            case "needle" -> Kind.NEEDLE;
            default -> throw new IllegalArgumentException("Unknown model part: " + name);
        };
    }
}
