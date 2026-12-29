package com.github.enerccio.joi.domain.bodies;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The files of an upload unpacked for a conversion, in a work folder: the FBX, its {@code .meta}, the Unity materials,
 * the textures and the prefabs and scenes (they tell which mesh wears which material), at their paths in the zip or the package. A
 * package's other assets (animations, sounds, scripts) are left out. It also reads what Unity knew of them: the GUID of each file (from its {@code .meta}; in a
 * package without one, the folder it is stored in), so the materials find their textures and the FBX its materials.
 */
public final class ConversionSource {

    /** What a conversion needs from a package; everything else stays packed. */
    private static final Set<String> NEEDED = Set.of("fbx", "mat", "png", "jpg", "jpeg", "tga", "tif", "tiff", "bmp", "psd", "exr", "prefab", "unity");

    private static final Pattern GUID = Pattern.compile("^guid: ([0-9a-f]{32})", Pattern.MULTILINE);
    private static final Pattern REF_GUID = Pattern.compile("guid: ([0-9a-f]{32})");

    private final Path root;
    private final Map<String, String> pathsByGuid;

    private ConversionSource(Path root, Map<String, String> pathsByGuid) {
        this.root = root;
        this.pathsByGuid = pathsByGuid;
    }

    /** The folder the files are in. */
    public Path root() {
        return root;
    }

    /** The path (relative to {@link #root()}) of the file with the GUID, null when it was not unpacked. */
    public String pathOf(String guid) {
        String path = pathsByGuid.get(guid);
        return path != null && Files.isRegularFile(root.resolve(path)) ? path : null;
    }

    /**
     * Unpacks the upload into the folder.
     *
     * @param upload   the uploaded file
     * @param fileName its name (tells a zip, a package or a single file)
     */
    public static ConversionSource unpack(File upload, String fileName, Path root) throws IOException {
        return unpack(upload, fileName, root, Long.MAX_VALUE);
    }

    /**
     * Unpacks the upload into the folder, as {@link #unpack(File, String, Path)}.
     *
     * @param maxBytes how large the files may be together
     * @throws IOException also when they are larger
     */
    public static ConversionSource unpack(File upload, String fileName, Path root, long maxBytes) throws IOException {
        long[] left = {maxBytes};
        Files.createDirectories(root);
        Map<String, String> paths = new HashMap<>();
        if (ModelFiles.isUnityPackage(fileName)) {
            // a package stores the asset before its pathname: the paths are read first, then what is needed is unpacked
            ModelFiles.forEachPackageEntry(upload, (guid, part, entry, in) -> {
                if (part.equals("pathname")) {
                    String path = safe(new String(in.readNBytes(ModelFiles.MAX_PATH_BYTES), StandardCharsets.UTF_8).lines().findFirst().orElse(""));
                    if (path != null) {
                        paths.put(guid, path);
                    }
                }
            });
            ModelFiles.forEachPackageEntry(upload, (guid, part, entry, in) -> {
                String path = paths.get(guid);
                if (path == null || !needed(path)) {
                    return;
                }
                if (part.equals("asset")) {
                    copy(root, path, in, left);
                } else if (part.equals("asset.meta")) {
                    copy(root, path + ".meta", in, left);
                }
            });
            // what refers to a file has the GUID of its .meta; the folder has the same one only when Unity itself wrote the package
            Map<String, String> folders = new HashMap<>(paths);
            paths.clear();
            paths.putAll(metaGuids(root));
            Set<String> known = new HashSet<>(paths.values());
            folders.forEach((guid, path) -> {
                if (!known.contains(path)) {
                    paths.putIfAbsent(guid, path);
                }
            });
        } else if (ModelFiles.isZip(fileName)) {
            try (ZipFile zip = new ZipFile(upload)) {
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    String path = safe(entry.getName());
                    if (entry.isDirectory() || path == null || ModelFiles.isJunk(path)) {
                        continue;
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        copy(root, path, in, left);
                    }
                }
            }
            paths.putAll(metaGuids(root));
        } else {
            String path = safe(fileName);
            Files.copy(upload.toPath(), root.resolve(path == null ? "model.fbx" : path), StandardCopyOption.REPLACE_EXISTING);
        }
        return new ConversionSource(root, paths);
    }

    /** The paths of the unpacked files by the GUID in their {@code .meta}. */
    private static Map<String, String> metaGuids(Path root) throws IOException {
        Map<String, String> paths = new HashMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path meta : files.filter(p -> p.getFileName().toString().endsWith(".meta") && Files.isRegularFile(p)).toList()) {
                Matcher matcher = GUID.matcher(new String(Files.readAllBytes(meta), StandardCharsets.UTF_8));
                if (matcher.find()) {
                    String path = root.relativize(meta).toString().replace(File.separatorChar, '/');
                    paths.put(matcher.group(1), path.substring(0, path.length() - ".meta".length()));
                }
            }
        }
        return paths;
    }

    /**
     * The Unity materials of the source, for the converter: {@code {path of the .mat: {name, file, textures: {property:
     * path}, colors: {property: [r, g, b, a]}, floats: {property: value}}}}, the paths relative to {@link #root()}.
     */
    public Map<String, Map<String, Object>> materials() throws IOException {
        Map<String, Map<String, Object>> materials = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mat")).sorted().toList()) {
                String path = root.relativize(file).toString().replace(File.separatorChar, '/');
                Map<String, Object> material = UnityMaterial.parse(Files.readString(file, StandardCharsets.UTF_8), this::pathOf);
                if (material != null) {
                    material.put("file", path);
                    materials.put(path, material);
                }
            }
        }
        return materials;
    }

    /**
     * Which Unity material each material of the FBX uses, from the remapping in the FBX's {@code .meta}
     * ({@code externalObjects}): {@code {FBX material: path of the .mat}}. Empty when the FBX has no {@code .meta}; the
     * converter then matches the materials by name.
     */
    public Map<String, String> materialMap(String fbx) throws IOException {
        Map<String, String> map = new LinkedHashMap<>();
        Path meta = root.resolve(fbx + ".meta");
        if (!Files.isRegularFile(meta)) {
            return map;
        }
        List<String> lines = Files.readAllLines(meta, StandardCharsets.UTF_8);
        String name = null;
        boolean material = false;
        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.startsWith("- first:")) {
                name = null;
                material = false;
            } else if (trimmed.startsWith("type: UnityEngine:Material")) {
                material = true;
            } else if (trimmed.startsWith("name: ") && material) {
                name = trimmed.substring("name: ".length()).strip();
            } else if (trimmed.startsWith("second:") && material && name != null) {
                Matcher matcher = REF_GUID.matcher(trimmed);
                String path = matcher.find() ? pathOf(matcher.group(1)) : null;
                if (path != null) {
                    map.put(name, path);
                }
                name = null;
                material = false;
            }
        }
        return map;
    }

    /**
     * What the meshes of the FBX wear and how their shape keys stand, and the prefab or scene it was read from.
     *
     * @param hidden   the ids of the objects and renderers of the FBX that are switched off
     * @param complete whether a mesh of the FBX that is not among the meshes is not on the avatar
     */
    public record MeshMaterials(String file, List<Map<String, Object>> meshes, Set<String> hidden, boolean complete) {
    }

    /**
     * Which Unity materials the meshes of the FBX wear on the avatar its author made of it: read from the package's prefabs, else from its
     * scenes. With several, the one that tells the most slots counts, the first by its path among equals.
     *
     * @return for the converter {@code [{id, name, slots: {slot: path of the .mat}, weights: {number of the shape key: 0 to 100}, mesh, hidden}]}, a mesh by the id of its renderer or by its name
     * and the id of its mesh;
     * null when no prefab or scene has the FBX
     */
    public MeshMaterials meshMaterials(String fbx) throws IOException {
        String guid = pathsByGuid.entrySet().stream().filter(entry -> entry.getValue().equals(fbx)).map(Map.Entry::getKey).findFirst().orElse(null);
        if (guid == null) {
            return null;
        }
        for (String extension : List.of(".prefab", ".unity")) {
            String best = null;
            UnityRenderers.Avatar avatar = null;
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension)).sorted().toList()) {
                    for (UnityRenderers.Avatar candidate : UnityRenderers.read(file, guid, this::materialPath)) {
                        if (candidate.slots() > (avatar == null ? 0 : avatar.slots())) {
                            best = root.relativize(file).toString().replace(File.separatorChar, '/');
                            avatar = candidate;
                        }
                    }
                }
            }
            if (best != null) {
                List<Map<String, Object>> meshes = new ArrayList<>();
                for (UnityRenderers.MeshMaterials mesh : avatar.meshes()) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    if (mesh.id() != null) {
                        entry.put("id", mesh.id());
                    }
                    if (mesh.name() != null) {
                        entry.put("name", mesh.name());
                        entry.put("mesh", mesh.mesh());
                        entry.put("hidden", mesh.hidden());
                    }
                    entry.put("slots", mesh.slots());
                    if (mesh.name() != null || !mesh.weights().isEmpty()) {
                        entry.put("weights", mesh.weights());
                    }
                    meshes.add(entry);
                }
                return new MeshMaterials(best, meshes, avatar.hidden(), avatar.unpacked());
            }
        }
        return null;
    }

    private String materialPath(String guid) {
        String path = pathOf(guid);
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".mat") ? path : null;
    }

    /** The path when it stays inside the folder ({@code a/b.png}), null otherwise. */
    static String safe(String path) {
        if (path == null) {
            return null;
        }
        String normalized = path.replace('\\', '/').strip();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.isEmpty() || normalized.matches("^[A-Za-z]:.*")) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String part : normalized.split("/")) {
            if (part.equals("..") || part.equals(".")) {
                return null;
            }
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        return parts.isEmpty() ? null : String.join("/", parts);
    }

    private static boolean needed(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        return dot >= 0 && NEEDED.contains(lower.substring(dot + 1));
    }

    private static void copy(Path root, String path, InputStream in, long[] left) throws IOException {
        Path target = root.resolve(path).normalize();
        if (!target.startsWith(root.normalize())) {
            return;
        }
        Files.createDirectories(target.getParent());
        try (OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[1 << 16];
            int read;
            while ((read = in.read(buffer)) > 0) {
                left[0] -= read;
                if (left[0] < 0) {
                    throw new IOException("the upload is too large unpacked");
                }
                out.write(buffer, 0, read);
            }
        }
    }
}
