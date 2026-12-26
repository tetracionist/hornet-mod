package dev.hornet.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PoseTest {
    private static Rig rig() throws IOException {
        try (Reader in = new InputStreamReader(PoseTest.class.getResourceAsStream("/hornet-rig.json"), StandardCharsets.UTF_8)) {
            return Rig.read(in);
        }
    }

    private static Pose.Placed part(List<Pose.Placed> pose, String name) {
        return pose.stream().filter(p -> p.part().name().equals(name)).findFirst().orElseThrow();
    }

    /** How far the lower end of a part has swung towards her front (+Z). */
    private static float forward(Pose.Placed placed) {
        return placed.rotation().transform(new org.joml.Vector3f(0, -1, 0)).z;
    }

    @Test
    void standingStillPutsEveryPartAtItsRestPosition() throws IOException {
        Rig rig = rig();
        List<Pose.Placed> pose = Pose.of(rig, Pose.Input.standing(0), 0);
        assertEquals(rig.parts().size(), pose.size());
        for (Pose.Placed placed : pose) {
            assertEquals(0, placed.translation().distance(placed.part().rest()), 1e-4, placed.part().name());
            assertEquals(1, placed.rotation().lengthSquared(), 1e-4);
            assertEquals(1, placed.scale());
        }
        assertEquals(6, rig.parts().stream().filter(p -> p.kind() == Rig.Kind.FLAP).count());
    }

    @Test
    void theRideHeightIsTakenOffAndTheBodyYawTurnsEverything() throws IOException {
        Rig rig = rig();
        Pose.Placed head = part(Pose.of(rig, Pose.Input.standing(0), 1.5f), "head");
        assertEquals(rig.first(Rig.Kind.HEAD).rest().y - 1.5f, head.translation().y, 1e-4);

        // Minecraft yaw 90 faces west, which is -X: a part in front of her must end up on that side.
        Pose.Input west = new Pose.Input(90, 0, 0, 0, 0, 0, true, -1, null, 0, 0, 0);
        Pose.Placed frontFlap = part(Pose.of(rig, west, 0), "flap_0");
        assertTrue(frontFlap.translation().x < -0.1f, "front flap at " + frontFlap.translation());
    }

    @Test
    void legsAlternateAndTheCloakReactsToMovement() throws IOException {
        Rig rig = rig();
        Pose.Input walking = new Pose.Input(0, 0, 0, (float) Math.PI / 2, 0.3f, 0, true, -1, null, 0, 0, 0);
        List<Pose.Placed> walk = Pose.of(rig, walking, 0);
        assertTrue(forward(part(walk, "leg_left")) * forward(part(walk, "leg_right")) < 0, "legs should swing opposite ways");

        Pose.Input falling = new Pose.Input(0, 0, 0, 0, 0, -0.4f, false, -1, null, 0, 0, 0);
        float still = forward(part(Pose.of(rig, Pose.Input.standing(0), 0), "flap_0"));
        float inFall = forward(part(Pose.of(rig, falling, 0), "flap_0"));
        assertTrue(inFall > still + 0.3f, "the front flap should fly outward in a fall");
    }

    /** Not a check: writes poses to build/poses for tools/pack/render.py, to look at her outside the game. */
    @Test
    void writePreviewScenes() throws IOException {
        Rig rig = rig();
        Map<String, Pose.Input> scenes = new LinkedHashMap<>();
        scenes.put("stand", Pose.Input.standing(0));
        for (int i = 0; i < 4; i++) {
            scenes.put("walk" + i, new Pose.Input(0, 0, 0, i * (float) Math.PI / 2, 0.3f, 0, true, -1, null, 0, i * 4, 0));
        }
        scenes.put("rise", new Pose.Input(0, 0, -20, 0, 0, 0.6f, false, -1, null, 0, 0, 0));
        scenes.put("glide", new Pose.Input(0, 0, 10, 0, 0, -0.18f, false, -1, null, 0, 0, 0));
        scenes.put("fall", new Pose.Input(0, 0, 20, 0, 0, -0.6f, false, -1, null, 0, 0, 0));
        for (int i = 0; i <= 3; i++) {
            scenes.put("slash" + i, new Pose.Input(0, 0, 0, 0, 0, 0, true, i / 3f, null, 0, 0, 0));
        }
        scenes.put("strike_charge", new Pose.Input(0, 0, 0, 0, 0, 0, true, -1, Skill.NEEDLE_STRIKE, 5, 0, 0));
        scenes.put("silkspear", new Pose.Input(0, 0, 0, 0, 0, 0, true, -1, Skill.SILKSPEAR, 6, 0, 0));
        scenes.put("thread_storm", new Pose.Input(0, 0, 0, 0, 0, 0, true, -1, Skill.THREAD_STORM, 3, 0, 0));
        scenes.put("cross_stitch", new Pose.Input(0, 0, 0, 0, 0, 0, true, -1, Skill.CROSS_STITCH, 5, 0, 0));
        scenes.put("down_strike", new Pose.Input(0, 0, 30, 0, 0, -0.8f, false, -1, Skill.DOWN_STRIKE, 10, 0, 0));
        scenes.put("bind", new Pose.Input(0, 0, 0, 0, 0, 0, true, -1, Skill.BIND, 8, 0, 0));
        scenes.put("needolin", new Pose.Input(0, 0, 0, 0, 0, 0, true, -1, Skill.NEEDOLIN, 8, 0, 0));
        scenes.put("look_right", new Pose.Input(0, 60, 15, 0, 0, 0, true, -1, null, 0, 0, 0));

        Path dir = Path.of("build", "poses");
        Files.createDirectories(dir);
        for (Map.Entry<String, Pose.Input> scene : scenes.entrySet()) {
            String parts = Pose.of(rig, scene.getValue(), 0).stream().map(p -> String.format(Locale.ROOT,
                    "{\"model\":\"%s\",\"translation\":[%f,%f,%f],\"rotation\":[%f,%f,%f,%f],\"scale\":[%f,%f,%f]}",
                    p.part().model(), p.translation().x, p.translation().y, p.translation().z,
                    p.rotation().x, p.rotation().y, p.rotation().z, p.rotation().w,
                    p.scale(), p.scale(), p.scale())).collect(Collectors.joining(",\n  "));
            Files.writeString(dir.resolve(scene.getKey() + ".json"), "{\"parts\":[\n  " + parts + "\n]}\n");
        }
    }
}
