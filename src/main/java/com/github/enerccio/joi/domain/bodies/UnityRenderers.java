package com.github.enerccio.joi.domain.bodies;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads from a Unity prefab or scene which materials the meshes of an FBX wear, how their shape keys stand and which are switched off: what the avatar's author set in Unity. They are
 * there in two ways: as overrides on an instance of the FBX, which name a mesh only by the id Unity gave its renderer (the converter, which
 * knows the names, finds it by hashing them), or, when the instance was unpacked, as renderers of their own, named by their game objects.
 */
final class UnityRenderers {

    private static final Pattern DOCUMENT = Pattern.compile("^--- !u!(\\d+) &(-?\\d+)");
    /** An override of one material slot; Unity breaks long lines, so any space between the parts may be a line break. */
    private static final Pattern OVERRIDE = Pattern.compile("- target:\\s*\\{fileID:\\s*(-?\\d+),\\s*guid:\\s*([0-9a-f]{32}),\\s*type:\\s*\\d+}"
            + "\\s*propertyPath:\\s*'?m_Materials\\.Array\\.data\\[(\\d{1,4})]'?\\s*value:[^\\n]*\\n"
            + "\\s*objectReference:\\s*\\{fileID:\\s*-?\\d+,\\s*guid:\\s*([0-9a-f]{32})");
    private static final Pattern SWITCH_OVERRIDE = Pattern.compile("- target:\\s*\\{fileID:\\s*(-?\\d+),\\s*guid:\\s*([0-9a-f]{32}),\\s*type:\\s*\\d+}"
            + "\\s*propertyPath:\\s*(?:m_IsActive|m_Enabled)\\s*value:\\s*([01])\\b");
    /** The components and objects an instance took away, each a reference in the list. */
    private static final Pattern REMOVED = Pattern.compile("\\n {4}m_Removed(?:Components|GameObjects):((?:\\n {4}- [^\\n]*(?:\\n {6}[^\\n]*)*)+)");
    private static final Pattern REFERENCE = Pattern.compile("\\{fileID:\\s*(-?\\d+),\\s*guid:\\s*([0-9a-f]{32})");
    private static final Pattern OFF = Pattern.compile("\\n {2}m_(?:IsActive|Enabled): 0\\b");
    private static final Pattern MESH_ID = Pattern.compile("m_Mesh:\\s*\\{fileID:\\s*(-?\\d+)");
    private static final Pattern WEIGHT_OVERRIDE = Pattern.compile("- target:\\s*\\{fileID:\\s*(-?\\d+),\\s*guid:\\s*([0-9a-f]{32}),\\s*type:\\s*\\d+}"
            + "\\s*propertyPath:\\s*'?m_BlendShapeWeights\\.Array\\.data\\[(\\d{1,5})]'?\\s*value:\\s*(-?[\\d.]+(?:[eE][-+]?\\d+)?)");
    private static final Pattern WEIGHTS = Pattern.compile("\\n {2}m_BlendShapeWeights:((?:\\n {2}- [^\\n]*)+)");
    private static final Pattern MESH = Pattern.compile("m_Mesh:\\s*\\{fileID:\\s*-?\\d+,\\s*guid:\\s*([0-9a-f]{32})");
    private static final Pattern MATERIALS = Pattern.compile("\\n {2}m_Materials:\\n((?: {2}- [^\\n]*\\n(?: {4}[^\\n]*\\n)*)+)");
    private static final Pattern MATERIAL = Pattern.compile("- \\{fileID:\\s*-?\\d+(?:,\\s*guid:\\s*([0-9a-f]{32}))?");
    private static final Pattern GAME_OBJECT = Pattern.compile("\\n {2}m_GameObject:\\s*\\{fileID:\\s*(-?\\d+)");
    private static final Pattern FATHER = Pattern.compile("\\n {2}m_Father:\\s*\\{fileID:\\s*(-?\\d+)");
    private static final Pattern NAME = Pattern.compile("\\n {2}m_Name: ([^\\n]*)");

    private static final String PREFAB_INSTANCE = "1001";
    private static final String GAME_OBJECT_TYPE = "1";
    private static final Set<String> TRANSFORMS = Set.of("4", "224");
    private static final Set<String> RENDERERS = Set.of("23", "137");
    private static final String MESH_FILTER = "33";

    /**
     * The materials of a mesh.
     *
     * @param id    the id of its renderer in the FBX, null when it is known by its name
     * @param name  the name of its object, null when it is known by its id
     * @param mesh  the id of its mesh in the FBX, which it has under any name; null when it is known by its id
     * @param hidden whether its object, one it is under or its renderer is switched off; not told with an id, see {@link Avatar#hidden}
     * @param slots the path of the {@code .mat} of each slot; a slot the source does not tell is not there
     * @param weights the weight (0 to 100) of its shape keys by their number in the FBX; with an id only those that differ from the FBX's,
     *              with a name all that are not 0
     */
    record MeshMaterials(String id, String name, String mesh, boolean hidden, Map<Integer, String> slots, Map<Integer, Double> weights) {
    }

    /**
     * An avatar made of the FBX.
     *
     * @param hidden   the ids of the objects and renderers in the FBX that an instance of it switched off or took away
     * @param unpacked whether it is an unpacked one: then a mesh of the FBX that is not among its meshes was deleted from it
     */
    record Avatar(List<MeshMaterials> meshes, Set<String> hidden, boolean unpacked) {

        /** How many slots the avatar tells. */
        int slots() {
            return meshes.stream().mapToInt(mesh -> mesh.slots().size()).sum();
        }
    }

    /** A renderer of an unpacked instance; its mesh is its own or, for a static one, that of the mesh filter beside it. */
    private record Renderer(String gameObject, String meshGuid, String meshId, boolean off, Map<Integer, String> slots, Map<Integer, Double> weights) {
    }

    private final String fbx;
    private final Function<String, String> pathOf;
    private final List<Avatar> instances = new ArrayList<>();
    private final List<Renderer> renderers = new ArrayList<>();
    private final Map<String, String> names = new HashMap<>();
    private final Map<String, String> filterMeshes = new HashMap<>();
    private final Map<String, String> filterMeshIds = new HashMap<>();
    /** The game objects switched off, and the one a transform is of. */
    private final Set<String> inactive = new HashSet<>();
    private final Map<String, String> objects = new HashMap<>();
    /** A transform to its father, a game object to its transform. */
    private final Map<String, String> fathers = new HashMap<>();
    private final Map<String, String> transforms = new HashMap<>();

    private UnityRenderers(String fbx, Function<String, String> pathOf) {
        this.fbx = fbx;
        this.pathOf = pathOf;
    }

    /**
     * The avatars made of the FBX in the file.
     *
     * @param file   the prefab or scene; nothing is read from one Unity saved as binary
     * @param fbx    the GUID of the FBX
     * @param pathOf the path of the material with a GUID, null when it is not in the source
     */
    static List<Avatar> read(Path file, String fbx, Function<String, String> pathOf) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            if (!Arrays.equals(in.readNBytes(5), "%YAML".getBytes(StandardCharsets.US_ASCII))) {
                return List.of();
            }
        }
        UnityRenderers reader = new UnityRenderers(fbx, pathOf);
        // a scene can have tens of megabytes: one of its objects at a time, and only those of the kinds that tell something
        try (BufferedReader in = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            String type = null;
            String id = null;
            StringBuilder text = new StringBuilder();
            for (String line; (line = in.readLine()) != null; ) {
                Matcher matcher = line.startsWith("--- ") ? DOCUMENT.matcher(line) : null;
                if (matcher != null && matcher.find()) {
                    reader.document(type, id, text.toString());
                    text.setLength(0);
                    type = matcher.group(1);
                    id = matcher.group(2);
                } else if (needed(type)) {
                    text.append(line).append('\n');
                }
            }
            reader.document(type, id, text.toString());
        }
        reader.addUnpacked();
        return reader.instances;
    }

    private static boolean needed(String type) {
        return type != null && (type.equals(PREFAB_INSTANCE) || type.equals(GAME_OBJECT_TYPE) || type.equals(MESH_FILTER) || TRANSFORMS.contains(type)
                || RENDERERS.contains(type));
    }

    private void document(String type, String id, String text) {
        if (!needed(type)) {
            return;
        }
        if (type.equals(PREFAB_INSTANCE)) {
            overrides(text);
        } else if (type.equals(GAME_OBJECT_TYPE)) {
            String name = first(NAME, text);
            if (name != null) {
                names.put(id, unquoted(name.strip()));
            }
            if (OFF.matcher(text).find()) {
                inactive.add(id);
            }
        } else if (TRANSFORMS.contains(type)) {
            String father = first(FATHER, text);
            fathers.put(id, father == null || father.equals("0") ? null : father);
            transforms.put(first(GAME_OBJECT, text), id);
            objects.put(id, first(GAME_OBJECT, text));
        } else if (type.equals(MESH_FILTER)) {
            filterMeshes.put(first(GAME_OBJECT, text), first(MESH, text));
            filterMeshIds.put(first(GAME_OBJECT, text), first(MESH_ID, text));
        } else {
            Matcher list = MATERIALS.matcher(text);
            if (list.find()) {
                Map<Integer, Double> weights = new TreeMap<>();
                String values = first(WEIGHTS, text);
                if (values != null) {
                    String[] lines = values.strip().split("\\s*\\n\\s*");
                    for (int key = 0; key < lines.length; key++) {
                        double weight = number(lines[key].substring(1).strip());
                        if (weight != 0) {
                            weights.put(key, weight);
                        }
                    }
                }
                Map<Integer, String> slots = new TreeMap<>();
                Matcher material = MATERIAL.matcher(list.group(1));
                for (int slot = 0; material.find(); slot++) {
                    put(slots, slot, material.group(1));
                }
                renderers.add(new Renderer(first(GAME_OBJECT, text), first(MESH, text), first(MESH_ID, text), OFF.matcher(text).find(), slots, weights));
            }
        }
    }

    /** The overrides of an instance of the FBX (a prefab made of another prefab overrides that one: its ids are not the FBX's). */
    private void overrides(String text) {
        Map<String, MeshMaterials> meshes = new LinkedHashMap<>();
        Matcher matcher = OVERRIDE.matcher(text);
        while (matcher.find()) {
            if (matcher.group(2).equals(fbx)) {
                put(meshes.computeIfAbsent(matcher.group(1), UnityRenderers::overridden).slots(), Integer.parseInt(matcher.group(3)),
                        matcher.group(4));
            }
        }
        matcher = WEIGHT_OVERRIDE.matcher(text);
        while (matcher.find()) {
            if (matcher.group(2).equals(fbx)) {
                meshes.computeIfAbsent(matcher.group(1), UnityRenderers::overridden).weights().put(Integer.parseInt(matcher.group(3)), number(matcher.group(4)));
            }
        }
        Set<String> hidden = new HashSet<>();
        matcher = SWITCH_OVERRIDE.matcher(text);
        while (matcher.find()) {
            if (matcher.group(2).equals(fbx) && matcher.group(3).equals("0")) {
                hidden.add(matcher.group(1));
            }
        }
        matcher = REMOVED.matcher(text);
        while (matcher.find()) {
            Matcher reference = REFERENCE.matcher(matcher.group(1));
            while (reference.find()) {
                if (reference.group(2).equals(fbx)) {
                    hidden.add(reference.group(1));
                }
            }
        }
        if (!meshes.isEmpty() || !hidden.isEmpty()) {
            instances.add(new Avatar(List.copyOf(meshes.values()), hidden, false));
        }
    }

    private void addUnpacked() {
        // several avatars can stand in one scene, each under a root of its own
        Map<String, Map<String, MeshMaterials>> byRoot = new LinkedHashMap<>();
        for (Renderer renderer : renderers) {
            boolean own = renderer.meshGuid() != null;
            String mesh = own ? renderer.meshGuid() : filterMeshes.get(renderer.gameObject());
            String meshId = own ? renderer.meshId() : filterMeshIds.get(renderer.gameObject());
            String name = names.get(renderer.gameObject());
            if (name != null && fbx.equals(mesh)) {
                byRoot.computeIfAbsent(root(renderer.gameObject()), r -> new LinkedHashMap<>()).putIfAbsent(name, new MeshMaterials(null, name, meshId,
                        renderer.off() || switchedOff(renderer.gameObject()), renderer.slots(), renderer.weights()));
            }
        }
        byRoot.values().forEach(meshes -> instances.add(new Avatar(List.copyOf(meshes.values()), Set.of(), true)));
    }

    /** Whether the object or one it is under is switched off, but for the root: a scene keeps its other avatars switched off. */
    private boolean switchedOff(String gameObject) {
        String transform = transforms.get(gameObject);
        Set<String> seen = new HashSet<>();
        while (transform != null && seen.add(transform) && fathers.get(transform) != null) {
            if (inactive.contains(objects.get(transform))) {
                return true;
            }
            transform = fathers.get(transform);
        }
        return false;
    }

    private String root(String gameObject) {
        String transform = transforms.get(gameObject);
        Set<String> seen = new HashSet<>();
        // the file is the user's: fathers that form a circle end it
        while (transform != null && seen.add(transform) && fathers.get(transform) != null) {
            transform = fathers.get(transform);
        }
        return transform;
    }

    private void put(Map<Integer, String> slots, int slot, String guid) {
        String path = guid == null ? null : pathOf.apply(guid);
        if (path != null) {
            slots.put(slot, path);
        }
    }

    private static MeshMaterials overridden(String id) {
        return new MeshMaterials(id, null, null, false, new TreeMap<>(), new TreeMap<>());
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String first(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String unquoted(String name) {
        boolean quoted = name.length() > 1 && (name.startsWith("'") && name.endsWith("'") || name.startsWith("\"") && name.endsWith("\""));
        return quoted ? name.substring(1, name.length() - 1).replace("''", "'") : name;
    }
}
