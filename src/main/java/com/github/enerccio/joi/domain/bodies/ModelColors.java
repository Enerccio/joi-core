package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.protocol.http.BodyColor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The colours of a model's materials (see {@code DESIGN.md} → Bodies → Colours): the name of the material in the VRM →
 * its {@link MaterialColor}. They come in layers, each over the one before, material by material: what the avatar's
 * author set (read at the conversion, {@link #author}), the model's, the body's, the worn outfit's. A layer may hold
 * {@link MaterialColor#NONE}: there the material is as it comes, whatever the layers below say.
 */
public final class ModelColors {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /**
     * A material of a model's file.
     *
     * @param name       its name, unique in the list
     * @param glows      whether something of it glows (so the hue of the glow can be turned)
     * @param adjustable whether the avatar's author made its colour adjustable
     */
    public record Material(String name, boolean glows, boolean adjustable) {
    }

    private ModelColors() {
    }

    /** The material's name → its colour; empty for none or for JSON that can't be read. */
    public static Map<String, MaterialColor> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, MaterialColor> read = GSON.fromJson(json, new TypeToken<LinkedHashMap<String, MaterialColor>>() {
            }.getType());
            Map<String, MaterialColor> colors = read == null ? new LinkedHashMap<>() : new LinkedHashMap<>(read);
            colors.values().removeIf(java.util.Objects::isNull);
            return colors;
        } catch (JsonParseException e) {
            return new LinkedHashMap<>();
        }
    }

    /** As stored, null for none. */
    public static String toJson(Map<String, MaterialColor> colors) {
        return colors == null || colors.isEmpty() ? null : GSON.toJson(colors);
    }

    /** The colours the avatar's author set on the materials, as the last conversion read them; empty when it was converted without. */
    public static Map<String, MaterialColor> author(Model model) {
        Map<String, MaterialColor> colors = new LinkedHashMap<>();
        ConversionReport report = ConversionReport.parse(model.getConversionReport());
        if (report != null) {
            for (ConversionReport.Material material : report.materials()) {
                if (material.name() != null && material.color() != null && !material.color().isNone()) {
                    colors.put(material.name(), material.color());
                }
            }
        }
        return colors;
    }

    /** The colours of the model as it comes: the author's under the user's. */
    public static Map<String, MaterialColor> of(Model model) {
        return over(author(model), model.colorMap());
    }

    /** The layer over the ones below it. */
    public static Map<String, MaterialColor> over(Map<String, MaterialColor> below, Map<String, MaterialColor> layer) {
        Map<String, MaterialColor> colors = new LinkedHashMap<>(below);
        colors.putAll(layer);
        return colors;
    }

    /** The colours as the renderers get them: only the materials that are not as they come. */
    public static List<BodyColor> wire(Map<String, MaterialColor> colors) {
        return colors.entrySet().stream().filter(entry -> !entry.getValue().isNone()).map(entry -> {
            MaterialColor color = entry.getValue();
            return new BodyColor(entry.getKey(), color.hueOrDefault(), color.saturationOrDefault(), color.brightnessOrDefault(), color.tint(),
                    color.glowOrDefault());
        }).toList();
    }

    /**
     * The materials of the model's file that a mesh wears, the ones the author made adjustable first. Read from the file
     * (the JSON chunk only), so a model converted long ago has them too.
     *
     * @param file the model's VRM or GLB, null for none
     * @return empty when the file is no binary glTF
     */
    public static List<Material> materials(Model model, File file) {
        if (file == null) {
            return List.of();
        }
        JsonObject gltf;
        try {
            gltf = ModelCapabilities.json(file);
        } catch (IOException e) {
            return List.of();
        }
        Set<String> adjustable = new LinkedHashSet<>();
        ConversionReport report = ConversionReport.parse(model.getConversionReport());
        if (report != null) {
            report.materials().stream().filter(ConversionReport.Material::adjustable).forEach(material -> adjustable.add(material.name()));
        }
        Set<Integer> worn = new LinkedHashSet<>();
        for (JsonElement mesh : array(gltf, "meshes")) {
            for (JsonElement primitive : array(mesh.getAsJsonObject(), "primitives")) {
                JsonElement index = primitive.getAsJsonObject().get("material");
                if (index != null && index.isJsonPrimitive()) {
                    worn.add(index.getAsInt());
                }
            }
        }
        Map<String, Material> materials = new LinkedHashMap<>();
        JsonArray all = array(gltf, "materials");
        for (int i = 0; i < all.size(); i++) {
            JsonObject material = all.get(i).getAsJsonObject();
            JsonElement name = material.get("name");
            if (worn.contains(i) && name != null && name.isJsonPrimitive() && !name.getAsString().isBlank()) {
                materials.merge(name.getAsString(), new Material(name.getAsString(), glows(material), adjustable.contains(name.getAsString())),
                        (one, other) -> new Material(one.name(), one.glows() || other.glows(), one.adjustable()));
            }
        }
        return materials.values().stream().sorted(java.util.Comparator.comparing((Material material) -> !material.adjustable())
                .thenComparing(Material::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** Whether the material has a glow: its emissive factor (black when it is not said) is not black. */
    private static boolean glows(JsonObject material) {
        for (JsonElement part : array(material, "emissiveFactor")) {
            if (part.getAsDouble() > 0) {
                return true;
            }
        }
        return false;
    }

    private static JsonArray array(JsonObject parent, String name) {
        JsonElement element = parent.get(name);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }
}
