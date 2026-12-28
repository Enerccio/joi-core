package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.bodies.joim.JoimMetadata;
import com.github.enerccio.joi.domain.collections.ModelFormat;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.protocol.joim.JoimFile;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Converts an uploaded avatar (an FBX, alone or in a zip or a Unity package) to a VRM with headless Blender ({@code convert_avatar.py}) and
 * writes its spring bones. It works on files and on the settings of a {@link Model}, which need not be stored: no database, no user. The
 * conversion of a user's models ({@code ModelConversionService}) and an application's converter without an account call it.
 */
public final class ModelConverter {

    private static final Logger LOG = LoggerFactory.getLogger(ModelConverter.class);

    /** The converter, a resource next to this class. */
    private static final String SCRIPT = "/com/github/enerccio/joi/domain/bodies/convert_avatar.py";
    /** What the upload was unpacked into, in the work folder. */
    private static final String SOURCE = "src";
    /** The settings the script got, in the work folder. */
    public static final String CONFIG = "config.json";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private ModelConverter() {
    }

    /**
     * How a conversion runs.
     *
     * @param blender          the Blender executable, blank for the default ({@link Blender#executable})
     * @param timeoutMinutes   when Blender is ended
     * @param maxUnpackedBytes how large the upload may be unpacked
     * @param yielding         whether it lets the conversions that do not yield go first
     */
    public record Options(String blender, long timeoutMinutes, long maxUnpackedBytes, boolean yielding) {
    }

    /**
     * What came of it.
     *
     * @param error        why it failed, null when the VRM was written
     * @param report       the report of the script (JSON), null when it wrote none
     * @param springChains the chains of the spring bones, null when they were not written
     */
    public record Result(String error, String report, List<SpringChain> springChains) {
    }

    /**
     * Converts the upload. It never throws for a conversion that fails: the error is in the result and in the log.
     *
     * @param model  its settings: the file name, the FBX, what to leave out, the texture size, the spring chains
     * @param upload the uploaded file
     * @param workFolder a folder of its own for the unpacked files and Blender's; the caller deletes it
     * @param vrm    where the VRM is written
     * @param log    told each line of the log
     */
    public static Result convert(Model model, File upload, Path workFolder, File vrm, Options options, Consumer<String> log) {
        // Blender runs in it: the paths in the config must not be relative
        Path work = workFolder.toAbsolutePath();
        Consumer<String> lines = line -> log.accept(withoutFolder(line, work));
        String report = null;
        try {
            if (upload == null) {
                throw new IllegalStateException("the uploaded file is gone");
            }
            lines.accept("Unpacking " + model.getFileName() + "…");
            ConversionSource source = ConversionSource.unpack(upload, model.getFileName(), work.resolve(SOURCE), options.maxUnpackedBytes());
            // a single FBX is unpacked under its own name, which is its only entry of fbxFiles
            String fbx = model.fbxToConvert();
            if (fbx == null) {
                throw new IllegalStateException("the upload has no FBX to convert");
            }
            // the name comes from the upload's entries: it must stay in the folder the upload was unpacked into
            Path fbxFile = source.root().resolve(fbx).normalize();
            if (!fbxFile.startsWith(source.root().normalize()) || !Files.isRegularFile(fbxFile)) {
                throw new IllegalStateException("the FBX " + fbx + " is not in the upload");
            }
            Map<String, Map<String, Object>> materials = source.materials();
            Path materialsJson = work.resolve("materials.json");
            Files.writeString(materialsJson, GSON.toJson(materials), StandardCharsets.UTF_8);
            lines.accept("Found " + materials.size() + " Unity materials.");

            Path output = work.resolve("out.vrm");
            Path reportFile = work.resolve("report.json");
            Path script = Blender.script(ModelConverter.class, SCRIPT, work);
            Path config = work.resolve(CONFIG);
            Map<String, Object> settings = config(model, source, fbx, materialsJson, output, reportFile);
            ConversionSource.MeshMaterials worn = source.meshMaterials(fbx);
            if (worn != null) {
                settings.put("meshMaterials", worn.meshes());
                settings.put("hiddenInUnity", worn.hidden());
                settings.put("meshesComplete", worn.complete());
                lines.accept("Took the materials of " + worn.meshes().size() + " meshes from " + worn.file() + ".");
            }
            Files.writeString(config, GSON.toJson(settings), StandardCharsets.UTF_8);

            String executable = Blender.executable(options.blender());
            lines.accept("Running " + executable + "…");
            int exit = Blender.run(executable, script, config, work, lines, options.timeoutMinutes(), options.yielding());
            if (Files.isRegularFile(reportFile)) {
                report = withoutFolder(Files.readString(reportFile, StandardCharsets.UTF_8), work);
            }
            if (exit != 0 || !Files.isRegularFile(output)) {
                String reported = reportedError(report);
                throw new IllegalStateException(reported != null ? reported : "Blender ended with " + exit);
            }
            // the spring bones: the model's chains, guessed from the bones' names at its first conversion
            try {
                SpringBones.Result springs = SpringBones.write(output.toFile(), vrm, SpringChain.listFromJson(model.getSpringChains()));
                lines.accept("Spring bones: " + springs.chains().stream().filter(SpringChain::enabled).count() + " chains, "
                        + springs.springs() + " springs.");
                Files.deleteIfExists(output);
                return new Result(null, withSprings(report, springs.springs()), springs.chains());
            } catch (IOException e) {
                lines.accept("Spring bones were not written: " + e.getMessage());
                Files.move(output, vrm.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return new Result(null, report, null);
            }
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            String error = withoutFolder(StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()), work);
            lines.accept("FAILED: " + error);
            LOG.warn("The conversion of {} failed: {}", model.getFileName(), error, e);
            FileUtils.deleteQuietly(vrm);
            return new Result(error, report, null);
        }
    }

    /**
     * Gives the model what its uploaded file is (the format, the FBX files), and a name when it has none.
     *
     * @return false when the file has no model
     * @throws IOException when it can't be read to its end
     */
    public static boolean describe(Model model, File upload, String fileName) throws IOException {
        ModelFiles.Inspection inspection = ModelFiles.inspect(upload, fileName);
        if (inspection == null) {
            return false;
        }
        model.setFormat(inspection.format());
        model.setMainFile(inspection.mainFile());
        model.setFileCount(inspection.fileCount());
        model.setFbxFiles(inspection.fbxFiles());
        model.setFileName(fileName);
        model.setFileSize(upload.length());
        if (StringUtils.isBlank(model.getName())) {
            model.setName(FilenameUtils.getBaseName(fileName));
        }
        return true;
    }

    /** Gives the model what a conversion that ended well knows: the report, the spring chains and what the VRM can do. */
    public static void apply(Model model, Result result, File vrm) throws IOException {
        model.setConversionReport(result.report());
        if (result.springChains() != null) {
            String chains = SpringChain.toJson(result.springChains());
            model.setSpringChains(chains);
            model.setAppliedSpringChains(chains);
        }
        model.setCapabilities(ModelCapabilities.read(vrm).toJson());
    }

    /** Writes the {@code .joim} of a model that need not be stored: its VRM and what was decided on it. */
    public static void writeJoim(Model model, File vrm, File joim) throws IOException {
        JsonObject meta = JoimMetadata.of(model, ModelFormat.VRM, vrm.length());
        meta.addProperty("exportedAt", Instant.now().toString());
        JoimFile.write(joim, JoimFile.Profile.FULL, meta, vrm, JoimFile.sha256(vrm), bytes -> {
        });
    }

    /** The files a conversion unpacked into the work folder, a line each: the size in bytes and the path. */
    public static List<String> unpackedFiles(Path work) throws IOException {
        Path root = work.resolve(SOURCE);
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<String> files = new ArrayList<>();
        try (Stream<Path> all = Files.walk(root)) {
            for (Path file : all.filter(Files::isRegularFile).sorted().toList()) {
                files.add(String.format("%,14d  %s", Files.size(file), root.relativize(file).toString().replace(File.separatorChar, '/')));
            }
        }
        return files;
    }

    /** The text with the paths in the work folder as they are inside it: where the server keeps its files says nothing to the user. */
    public static String withoutFolder(String text, Path work) {
        return text.replace(work.toAbsolutePath() + File.separator, "");
    }

    /** The converter's config for the model (see the script's documentation). */
    private static Map<String, Object> config(Model model, ConversionSource source, String fbx, Path materialsJson, Path output, Path report)
            throws IOException {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("fbx", source.root().resolve(fbx).toString());
        config.put("output", output.toString());
        config.put("report", report.toString());
        config.put("name", StringUtils.defaultIfBlank(model.getName(), "avatar"));
        Path meta = source.root().resolve(fbx + ".meta");
        if (Files.isRegularFile(meta)) {
            config.put("unityMeta", meta.toString());
        }
        config.put("materialsJson", materialsJson.toString());
        config.put("textureDir", source.root().toString());
        config.put("materialMap", source.materialMap(fbx));
        config.put("maxTextureSize", model.getMaxTextureSize() == null ? 2048 : model.getMaxTextureSize());
        config.put("removeMeshes", model.getRemoveMeshes());
        config.put("dropShapeKeyParts", model.getDropShapeKeys());
        Map<String, List<String>> bake = new LinkedHashMap<>();
        for (String pair : model.getBakeShapeKeys()) {
            int slash = pair.indexOf(" / ");
            if (slash > 0) {
                bake.computeIfAbsent(pair.substring(0, slash).strip(), k -> new ArrayList<>()).add(pair.substring(slash + 3).strip());
            }
        }
        config.put("bakeShapeKeys", bake);
        return config;
    }

    /** The report with the number of springs written (the converter leaves them to Joi). */
    private static String withSprings(String report, int springs) {
        if (report == null) {
            return null;
        }
        try {
            JsonObject json = JsonParser.parseString(report).getAsJsonObject();
            json.addProperty("springs", springs);
            return GSON.toJson(json);
        } catch (Exception e) {
            return report;
        }
    }

    private static String reportedError(String report) {
        if (report == null) {
            return null;
        }
        try {
            Map<?, ?> map = GSON.fromJson(report, Map.class);
            Object error = map == null ? null : map.get("error");
            return error == null ? null : error.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
