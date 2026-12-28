package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.bodies.joim.JoimMetadata;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Converts an avatar from the command line, with no server and no database: a file in, a {@code .joim} out, the log on the way
 * ({@code tools/convert_model.sh}). {@code --settings} takes the {@code settings.json} of a conversion's report, to run a conversion that
 * failed somewhere else again.
 */
public final class ConvertModel {

    static final String USAGE = """
            convert_model.sh [options] <file.unitypackage | .zip | .fbx>
              --out <file>          the .joim to write (else next to the input)
              --vrm <file>          keep the VRM too
              --name <name>         the name of the model
              --settings <file>     the settings.json of a conversion's report
              --fbx <path>          the FBX in the upload that is the avatar
              --texture <pixels>    the largest side of a texture (2048)
              --remove-mesh <name>  leave a mesh out (again for each)
              --drop-key <text>     delete the parts of shape keys with the text (again for each)
              --bake-key <mesh / key>  bake a shape key in (again for each)
              --work <folder>       keep the unpacked files, the config and the report there
              --blender <file>      the Blender to run (else JOI_BLENDER, else the usual place)""";

    private ConvertModel() {
    }

    public static void main(String[] args) throws Exception {
        System.exit(run(args));
    }

    /** @return the exit code: 0 converted, 1 the conversion failed, 2 the arguments are wrong */
    static int run(String... args) throws Exception {
        Model model = new Model();
        File input = null;
        File out = null;
        File vrm = null;
        Path work = null;
        String blender = System.getenv("JOI_BLENDER");
        List<String> meshes = new ArrayList<>();
        List<String> drop = new ArrayList<>();
        List<String> bake = new ArrayList<>();
        try {
            for (int i = 0; i < args.length; i++) {
                if (!args[i].startsWith("--")) {
                    input = new File(args[i]);
                    continue;
                }
                if (i + 1 == args.length) {
                    throw new IllegalArgumentException(args[i] + " needs a value");
                }
                String option = args[i];
                String value = args[++i];
                switch (option) {
                    case "--out" -> out = new File(value);
                    case "--vrm" -> vrm = new File(value);
                    case "--name" -> model.setName(value);
                    case "--settings" -> settings(model, Path.of(value), meshes, drop, bake);
                    case "--fbx" -> model.setConvertFbx(value);
                    case "--texture" -> model.setMaxTextureSize(Integer.valueOf(value));
                    case "--remove-mesh" -> meshes.add(value);
                    case "--drop-key" -> drop.add(value);
                    case "--bake-key" -> bake.add(value);
                    case "--work" -> work = Path.of(value);
                    case "--blender" -> blender = value;
                    default -> throw new IllegalArgumentException("unknown option " + option);
                }
            }
            if (input == null || !input.isFile()) {
                throw new IllegalArgumentException(input == null ? "no file to convert" : "no such file: " + input);
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println(USAGE);
            return 2;
        }
        model.setRemoveMeshes(meshes);
        model.setDropShapeKeys(drop);
        model.setBakeShapeKeys(bake);
        if (!ModelConverter.describe(model, input, input.getName())) {
            System.err.println("not a model, nor a zip or a Unity package with one: " + input);
            return 1;
        }
        model.getFbxFiles().forEach(fbx -> System.out.println("FBX: " + fbx + (fbx.equals(model.fbxToConvert()) ? "  (converted)" : "")));
        if (model.getConvertFbx() != null && !model.getConvertFbx().equals(model.fbxToConvert())) {
            System.err.println("the upload has no FBX " + model.getConvertFbx());
            return 1;
        }

        boolean keep = work != null;
        Path folder = keep ? Files.createDirectories(work) : Files.createTempDirectory("joi-convert");
        File made = folder.resolve("model.vrm").toFile();
        try {
            ModelConverter.Result result = ModelConverter.convert(model, input, folder, made,
                    new ModelConverter.Options(blender, 60, Long.MAX_VALUE, false), System.out::println);
            if (result.error() != null) {
                System.err.println("The conversion failed: " + result.error());
                return 1;
            }
            ModelConverter.apply(model, result, made);
            if (out == null) {
                out = new File(input.getAbsoluteFile().getParentFile(),
                        JoimMetadata.fileName(model.getName()));
            }
            ModelConverter.writeJoim(model, made, out);
            if (vrm != null) {
                FileUtils.copyFile(made, vrm);
            }
            System.out.println("Wrote " + out + " (" + FileUtils.byteCountToDisplaySize(out.length()) + ")");
            return 0;
        } finally {
            if (!keep) {
                FileUtils.deleteQuietly(folder.toFile());
            }
        }
    }

    /** The user's choices in the config a conversion ran with. */
    private static void settings(Model model, Path file, List<String> meshes, List<String> drop, List<String> bake) throws IOException {
        JsonObject config = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        if (config.has("name")) {
            model.setName(config.get("name").getAsString());
        }
        if (config.has("maxTextureSize")) {
            model.setMaxTextureSize(config.get("maxTextureSize").getAsInt());
        }
        meshes.addAll(texts(config.getAsJsonArray("removeMeshes")));
        drop.addAll(texts(config.getAsJsonArray("dropShapeKeyParts")));
        if (config.has("bakeShapeKeys")) {
            for (Map.Entry<String, JsonElement> mesh : config.getAsJsonObject("bakeShapeKeys").entrySet()) {
                texts(mesh.getValue().getAsJsonArray()).forEach(key -> bake.add(mesh.getKey() + " / " + key));
            }
        }
    }

    private static List<String> texts(JsonArray array) {
        List<String> texts = new ArrayList<>();
        if (array != null) {
            array.forEach(text -> texts.add(text.getAsString()));
        }
        return texts;
    }
}
