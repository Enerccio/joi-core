package com.github.enerccio.joi.domain.bodies;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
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
                obj.name = obj.data.name = name
                obj.scale = scale
                obj.parent = arm
                obj.vertex_groups.new(name="Hips").add(range(8), 1, "REPLACE")
                obj.modifiers.new("Armature", "ARMATURE").object = arm
            # keys that raise the top of the body: it is saved with the first on
            body = bpy.data.objects["Body"]
            body.shape_key_add(name="Basis")
            for name, height in (("Tall", .5), ("Fit", .1), ("Hide hat", .2)):
                key = body.shape_key_add(name=name, from_mix=False)
                key.value = 0
                for point in key.data:
                    if point.co.z > 0:
                        point.co.z += height
            body.data.shape_keys.key_blocks["Tall"].value = 1
            # two horns on the head, two pieces of one mesh: a key that shrinks each to a point, one that shrinks them both a little, one for all
            import bmesh
            bm = bmesh.new()
            for x in (-.1, .1, .5):
                bmesh.ops.create_cube(bm, size=.04, matrix=__import__("mathutils").Matrix.Translation((x, 0, 1.7)))
            mesh = bpy.data.meshes.new("Extras")
            bm.to_mesh(mesh)
            extras = bpy.data.objects.new("Extras", mesh)
            bpy.context.collection.objects.link(extras)
            extras.parent = arm
            extras.vertex_groups.new(name="Head").add(range(24), 1, "REPLACE")
            extras.modifiers.new("Armature", "ARMATURE").object = arm
            extras.shape_key_add(name="Basis")
            for name, pieces, scale in (("Horns", (0, 1), 0), ("Glasses", (2,), 0), ("Slim", (0, 1), .6), ("Extras", (0, 1, 2), 0)):
                key = extras.shape_key_add(name=name, from_mix=False)
                key.value = 0
                for i, point in enumerate(key.data):
                    x = (-.1, .1, .5)[i // 8]
                    if i // 8 in pieces:
                        point.co = (x + (point.co.x - x) * scale, point.co.y * scale, 1.7 + (point.co.z - 1.7) * scale)
            mesh.shape_keys.key_blocks["Glasses"].value = 1
            # a fit: a corner of a piece is pulled in to nothing, the rest of it stays
            fit = extras.shape_key_add(name="Suit On", from_mix=False)
            fit.value = 0
            for i in (16, 17, 18):
                fit.data[i].co = (.5, 0, 1.7)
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
    /** The hash of "Type:GameObject->//RootNode/root/Garter0". */
    private static final String GARTER_OBJECT_ID = "-337201220182350765";
    /** The hash of "Type:Mesh->Body0". */
    private static final String BODY_MESH_ID = "2959467708922500008";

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
            Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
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
                List.of(Map.of("id", GARTER_ID, "slots", Map.of("0", "a/Lace.mat", "1", "a/Metal.mat"))), "hiddenInUnity",
                List.of(GARTER_OBJECT_ID)), "their materials from the avatar in Unity: 1");
        assertThat(hidden(json)).containsExactly("Garter");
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

    /** The names of the nodes marked as switched off in Unity. */
    private static List<String> hidden(JsonObject json) {
        return json.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(node -> node.has("extras") && node.getAsJsonObject("extras").has("joi_hidden")).map(node -> node.get("name").getAsString()).toList();
    }

    /** How high the body reaches. */
    private static double height(JsonObject json) {
        for (JsonElement mesh : json.getAsJsonArray("meshes")) {
            if (mesh.getAsJsonObject().get("name").getAsString().startsWith("Body")) {
                JsonObject primitive = mesh.getAsJsonObject().getAsJsonArray("primitives").get(0).getAsJsonObject();
                return json.getAsJsonArray("accessors").get(primitive.getAsJsonObject("attributes").get("POSITION").getAsInt()).getAsJsonObject().getAsJsonArray("max")
                        .get(1).getAsDouble();
            }
        }
        throw new AssertionError("no body");
    }

    @Test
    void aRemovedShapeKeyLeavesWhatItDidOnTheAvatar() throws Exception {
        // the FBX's own weight when Unity tells none, then the scene's: "Tall" off, half of "Fit"; a toggle is kept as it stands
        assertThat(height(convert(Map.of(), "kept Body Tall at 1.0"))).isCloseTo(1.6, within(0.001));
        JsonObject json = convert(Map.of("meshMaterials", List.of(Map.of("name", "Body", "slots", Map.of(), "weights", Map.of("1", 50, "2", 100))), "hiddenInUnity", List.of()),
                "kept Body Fit at 0.5", "shape keys Body 3 -> 1");
        assertThat(hidden(json)).isEmpty();
        assertThat(height(json)).isCloseTo(1.15, within(0.001));
        assertThat(json.getAsJsonArray("meshes")).anySatisfy(mesh -> {
            assertThat(mesh.getAsJsonObject().get("name").getAsString()).startsWith("Body");
            assertThat(mesh.getAsJsonObject().getAsJsonArray("weights").get(0).getAsDouble()).isEqualTo(1);
        });
    }

    @Test
    void aKeyThatShrinksAPartToNothingIsAToggle() throws Exception {
        convert(Map.of(), "shape keys that hide a part of Extras: Horns, Glasses", "shape keys Extras 5 -> 2");
        ModelCapabilities capabilities = ModelCapabilities.read(dir.resolve("avatar.vrm").toFile());
        // the glasses are on the avatar put away; the key of the whole mesh is the mesh's own toggle
        assertThat(capabilities.toggles()).filteredOn(toggle -> toggle.mesh().equals("Extras")).containsExactly(new ModelCapabilities.Toggle("Extras", null, false, true),
                new ModelCapabilities.Toggle("Extras", "Horns", true, true), new ModelCapabilities.Toggle("Extras", "Glasses", true, false));

        convert(Map.of("meshMaterials", List.of(Map.of("name", "Extras", "slots", Map.of(), "weights", Map.of("3", 100))), "hiddenInUnity", List.of()),
                "switched off by its shape key: Extras Extras");
        capabilities = ModelCapabilities.read(dir.resolve("avatar.vrm").toFile());
        assertThat(capabilities.toggles()).filteredOn(toggle -> toggle.mesh().equals("Extras")).first().extracting(ModelCapabilities.Toggle::shown).isEqualTo(false);
    }

    @Test
    void transClippingIsACutOutAndTheAlphaMaskGoesIntoTheTexture() throws Exception {
        // white, with a mask that is black on its left half
        BufferedImage color = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        BufferedImage mask = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < 64; i++) {
            color.setRGB(i % 8, i / 8, 0xFFFFFF);
            mask.setRGB(i % 8 / 2, i / 16, i % 8 < 4 ? 0 : 0xFFFFFF);
        }
        ImageIO.write(color, "png", dir.resolve("color.png").toFile());
        ImageIO.write(mask, "png", dir.resolve("mask.png").toFile());
        Map<String, Object> materials = Map.of("a/Face.mat", Map.of("name", "Face", "floats", Map.of("_Mode", 9.0, "_Cutoff", 0.01), "textures",
                Map.of("_MainTex", "color.png", "_AlphaMask", "mask.png")));
        JsonObject json = convert(Map.of("textureDir", dir.toString(), "materialsJson",
                Files.writeString(dir.resolve("materials.json"), new Gson().toJson(materials)).toString(), "meshMaterials",
                List.of(Map.of("name", "Garter", "slots", Map.of("0", "a/Face.mat")), Map.of("name", "Extras", "slots", Map.of()),
                        // known by its mesh: it is renamed in Unity
                        Map.of("name", "Torso", "mesh", BODY_MESH_ID, "hidden", true, "slots", Map.of())), "meshesComplete", true), "material Face <- Face (avatar)");
        assertThat(hidden(json)).containsExactly("Body");
        JsonObject face = null;
        for (JsonElement material : json.getAsJsonArray("materials")) {
            if (material.getAsJsonObject().get("name").getAsString().equals("Face")) {
                face = material.getAsJsonObject();
            }
        }
        assertThat(face).isNotNull();
        assertThat(face.get("alphaMode").getAsString()).isEqualTo("MASK");
        JsonObject texture = json.getAsJsonArray("textures").get(face.getAsJsonObject("pbrMetallicRoughness").getAsJsonObject("baseColorTexture").get("index").getAsInt())
                .getAsJsonObject();
        JsonObject view = json.getAsJsonArray("bufferViews").get(json.getAsJsonArray("images").get(texture.get("source").getAsInt()).getAsJsonObject()
                .get("bufferView").getAsInt()).getAsJsonObject();
        byte[] vrm = Files.readAllBytes(dir.resolve("avatar.vrm"));
        int binary = 20 + ByteBuffer.wrap(vrm).order(ByteOrder.LITTLE_ENDIAN).getInt(12) + 8;
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(vrm, binary + (view.has("byteOffset") ? view.get("byteOffset").getAsInt() : 0),
                view.get("byteLength").getAsInt()));
        assertThat(image.getRGB(0, 4) >>> 24).isZero();
        assertThat(image.getRGB(7, 4)).isEqualTo(0xFFFFFFFF);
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
