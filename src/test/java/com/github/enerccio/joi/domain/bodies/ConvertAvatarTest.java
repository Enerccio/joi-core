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
import java.util.HashMap;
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
            # the first faces of the garter wear its second material: Unity's slot 0
            garter = bpy.data.objects["Garter"].data
            for name in ("Material.001", "Material.002"):
                garter.materials.append(bpy.data.materials.new(name))
            for polygon in garter.polygons:
                polygon.material_index = 1 if polygon.index < 3 else 0
            bpy.ops.export_scene.fbx(filepath=sys.argv[-1], add_leaf_bones=False)
            """;

    private static final List<String> BONES = List.of("Hips", "Spine", "Chest", "Neck", "Head", "LeftUpperArm", "LeftLowerArm", "LeftHand", "RightUpperArm",
            "RightLowerArm", "RightHand", "LeftUpperLeg", "LeftLowerLeg", "LeftFoot", "RightUpperLeg", "RightLowerLeg", "RightFoot");

    /** The hash of "Type:SkinnedMeshRenderer->//RootNode/root/Garter/SkinnedMeshRenderer0". */
    private static final String GARTER_ID = "8478321190007080349";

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

    /** The avatar converted with what the config adds; its glTF JSON. */
    private JsonObject convert(Map<String, Object> settings, String... logged) throws Exception {
        assumeTrue(new File(MAC_BLENDER).canExecute(), "needs Blender");
        Path fbx = dir.resolve("avatar.fbx");
        blender(Files.writeString(dir.resolve("avatar.py"), AVATAR), fbx);
        StringBuilder meta = new StringBuilder("  humanDescription:\n    human:\n");
        BONES.forEach(bone -> meta.append("    - boneName: ").append(bone).append("\n      humanName: ").append(bone).append("\n"));
        Path vrm = dir.resolve("avatar.vrm");
        Map<String, Object> config = new HashMap<>(Map.of("fbx", fbx.toString(), "output", vrm.toString(), "report", dir.resolve("report.json").toString(),
                "unityMeta", Files.writeString(dir.resolve("avatar.fbx.meta"), meta).toString()));
        config.putAll(settings);
        Path script = dir.resolve("convert_avatar.py");
        try (InputStream in = ModelFiles.class.getResourceAsStream("convert_avatar.py")) {
            Files.copy(in, script);
        }
        assertThat(blender(script, Files.writeString(dir.resolve("config.json"), new Gson().toJson(config)))).contains(logged);
        return ModelCapabilities.json(vrm.toFile());
    }

    @Test
    void theMeshesWearWhatTheyWearInUnity() throws Exception {
        Map<String, Object> materials = Map.of("a/Lace.mat", Map.of("name", "Lace", "floats", Map.of("_Mode", 2.0), "colors", Map.of("_Color", List.of(1, 0, 0, 0.5))),
                "a/Metal.mat", Map.of("name", "Metal", "floats", Map.of(), "colors", Map.of("_Color", List.of(0, 0, 1, 0.5))));
        // the id Unity gives the renderer of "Garter" under the root of the FBX
        JsonObject json = convert(Map.of("materialsJson", Files.writeString(dir.resolve("materials.json"), new Gson().toJson(materials)).toString(), "meshMaterials",
                List.of(Map.of("id", GARTER_ID, "slots", Map.of("0", "a/Lace.mat", "1", "a/Metal.mat")))), "their materials from the avatar in Unity: 1");
        Map<String, JsonObject> worn = new HashMap<>();
        for (JsonElement mesh : json.getAsJsonArray("meshes")) {
            for (JsonElement primitive : mesh.getAsJsonObject().getAsJsonArray("primitives")) {
                if (primitive.getAsJsonObject().has("material")) {
                    JsonObject material = json.getAsJsonArray("materials").get(primitive.getAsJsonObject().get("material").getAsInt()).getAsJsonObject();
                    int indices = json.getAsJsonArray("accessors").get(primitive.getAsJsonObject().get("indices").getAsInt()).getAsJsonObject().get("count").getAsInt();
                    // three of the six faces of the cube each; the count tells the material was read off a real part
                    assertThat(indices).isEqualTo(18);
                    worn.put(material.get("name").getAsString(), material);
                }
            }
        }
        assertThat(worn).containsOnlyKeys("Lace", "Metal");
        assertThat(worn.get("Lace").get("alphaMode").getAsString()).isEqualTo("BLEND");
        assertThat(worn.get("Lace").getAsJsonObject("pbrMetallicRoughness").getAsJsonArray("baseColorFactor")).hasToString("[1,0,0,0.5]");
        assertThat(worn.get("Metal").getAsJsonObject("pbrMetallicRoughness").getAsJsonArray("baseColorFactor")).hasToString("[0,0,1,1]");
        assertThat(worn.get("Metal").has("alphaMode")).isFalse();
    }

    @Test
    void aMirroredMeshIsExportedWithoutItsNegativeScale() throws Exception {
        JsonObject json = convert(Map.of(), "[convert] applied the negative scale of Garter", "[convert] done");
        assertThat(json.getAsJsonObject("extensions").has("VRMC_vrm")).isTrue();
        assertThat(json.getAsJsonArray("nodes")).extracting(node -> node.getAsJsonObject().get("name").getAsString()).contains("Body", "Garter");
        for (JsonElement node : json.getAsJsonArray("nodes")) {
            if (node.getAsJsonObject().has("scale")) {
                assertThat(node.getAsJsonObject().getAsJsonArray("scale")).allSatisfy(scale -> assertThat(scale.getAsDouble()).isPositive());
            }
        }
    }
}
