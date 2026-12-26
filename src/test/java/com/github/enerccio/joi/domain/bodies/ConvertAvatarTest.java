package com.github.enerccio.joi.domain.bodies;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The converter script itself, in the real Blender with the VRM add-on, on a small avatar made here; skipped where Blender is not installed. */
class ConvertAvatarTest {

    private static final String MAC_BLENDER = "/Applications/Blender.app/Contents/MacOS/Blender";

    /** A humanoid of bones named as VRM's, with a body and a mesh mirrored by a negative scale, as an FBX. */
    private static final String AVATAR = """
            import bpy, sys
            bpy.ops.wm.read_factory_settings(use_empty=True)
            data = bpy.data.armatures.new("Armature")
            arm = bpy.data.objects.new("Armature", data)
            bpy.context.collection.objects.link(arm)
            bpy.context.view_layer.objects.active = arm
            bpy.ops.object.mode_set(mode="EDIT")
            def bone(name, head, tail, parent=None):
                b = data.edit_bones.new(name)
                b.head, b.tail = head, tail
                if parent:
                    b.parent = data.edit_bones[parent]
            bone("Hips", (0, 0, 1), (0, 0, 1.1))
            bone("Spine", (0, 0, 1.1), (0, 0, 1.2), "Hips")
            bone("Chest", (0, 0, 1.2), (0, 0, 1.4), "Spine")
            bone("Neck", (0, 0, 1.4), (0, 0, 1.5), "Chest")
            bone("Head", (0, 0, 1.5), (0, 0, 1.7), "Neck")
            for side, x in (("Left", 1), ("Right", -1)):
                bone(side + "UpperArm", (.2 * x, 0, 1.4), (.4 * x, 0, 1.4), "Chest")
                bone(side + "LowerArm", (.4 * x, 0, 1.4), (.6 * x, 0, 1.4), side + "UpperArm")
                bone(side + "Hand", (.6 * x, 0, 1.4), (.7 * x, 0, 1.4), side + "LowerArm")
                bone(side + "UpperLeg", (.1 * x, 0, 1), (.1 * x, 0, .5), "Hips")
                bone(side + "LowerLeg", (.1 * x, 0, .5), (.1 * x, 0, .1), side + "UpperLeg")
                bone(side + "Foot", (.1 * x, 0, .1), (.1 * x, -.1, 0), side + "LowerLeg")
            bpy.ops.object.mode_set(mode="OBJECT")
            for name, scale in (("Body", (1, 1, 1)), ("Garter", (-1, 1, 1))):
                bpy.ops.mesh.primitive_cube_add(size=.2, location=(.1, 0, 1))
                obj = bpy.context.object
                obj.name = name
                obj.scale = scale
                obj.parent = arm
                obj.vertex_groups.new(name="Hips").add(range(8), 1, "REPLACE")
                obj.modifiers.new("Armature", "ARMATURE").object = arm
            bpy.ops.export_scene.fbx(filepath=sys.argv[-1], add_leaf_bones=False)
            """;

    private static final List<String> BONES = List.of("Hips", "Spine", "Chest", "Neck", "Head", "LeftUpperArm", "LeftLowerArm", "LeftHand", "RightUpperArm",
            "RightLowerArm", "RightHand", "LeftUpperLeg", "LeftLowerLeg", "LeftFoot", "RightUpperLeg", "RightLowerLeg", "RightFoot");

    @TempDir
    Path dir;

    private String blender(Path script, Object argument) throws Exception {
        File log = dir.resolve("blender.log").toFile();
        Process process = new ProcessBuilder(MAC_BLENDER, "-b", "--factory-startup", "--python-exit-code", "1", "--python", script.toString(), "--",
                argument.toString()).redirectErrorStream(true).redirectOutput(log).start();
        assertThat(process.waitFor(2, TimeUnit.MINUTES)).isTrue();
        String output = Files.readString(log.toPath());
        assertThat(process.exitValue()).as(output).isZero();
        return output;
    }

    @Test
    void aMirroredMeshIsExportedWithoutItsNegativeScale() throws Exception {
        assumeTrue(new File(MAC_BLENDER).canExecute(), "needs Blender");
        Path fbx = dir.resolve("avatar.fbx");
        blender(Files.writeString(dir.resolve("avatar.py"), AVATAR), fbx);

        StringBuilder meta = new StringBuilder("  humanDescription:\n    human:\n");
        BONES.forEach(bone -> meta.append("    - boneName: ").append(bone).append("\n      humanName: ").append(bone).append("\n"));
        Path vrm = dir.resolve("avatar.vrm");
        Path config = Files.writeString(dir.resolve("config.json"), new Gson().toJson(Map.of("fbx", fbx.toString(), "output", vrm.toString(),
                "report", dir.resolve("report.json").toString(), "unityMeta", Files.writeString(dir.resolve("avatar.fbx.meta"), meta).toString())));
        Path script = dir.resolve("convert_avatar.py");
        try (InputStream in = ModelFiles.class.getResourceAsStream("convert_avatar.py")) {
            Files.copy(in, script);
        }

        assertThat(blender(script, config)).contains("[convert] applied the negative scale of Garter", "[convert] done")
                .doesNotContain("applied the negative scale of Body");
        JsonObject json = ModelCapabilities.json(vrm.toFile());
        assertThat(json.getAsJsonObject("extensions").has("VRMC_vrm")).isTrue();
        assertThat(json.getAsJsonArray("nodes")).extracting(node -> node.getAsJsonObject().get("name").getAsString()).contains("Body", "Garter");
        for (JsonElement node : json.getAsJsonArray("nodes")) {
            if (node.getAsJsonObject().has("scale")) {
                assertThat(node.getAsJsonObject().getAsJsonArray("scale")).allSatisfy(scale -> assertThat(scale.getAsDouble()).isPositive());
            }
        }
    }
}
