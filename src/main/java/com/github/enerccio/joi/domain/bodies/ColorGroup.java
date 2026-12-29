package com.github.enerccio.joi.domain.bodies;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/**
 * Materials of a model coloured together, by one set of sliders ("Hair": the hair, the tail and the ears). Only the
 * dialogs know the groups: a colour is stored for each material ({@link ModelColors}).
 *
 * @param id        a uuid
 * @param name      what the user calls it
 * @param materials the names of its materials
 */
public record ColorGroup(String id, String name, List<String> materials) {

    private static final Gson GSON = new Gson();

    public ColorGroup {
        materials = materials == null ? List.of() : List.copyOf(new LinkedHashSet<>(materials));
    }

    /** A new group with a new id. */
    public static ColorGroup create(String name, List<String> materials) {
        return new ColorGroup(UUID.randomUUID().toString(), name, materials);
    }

    public ColorGroup named(String name) {
        return new ColorGroup(id, name, materials);
    }

    public ColorGroup of(List<String> materials) {
        return new ColorGroup(id, name, materials);
    }

    /** The groups stored; empty for none or for JSON that can't be read. */
    public static List<ColorGroup> listFromJson(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<ColorGroup> read = GSON.fromJson(json, new TypeToken<List<ColorGroup>>() {
            }.getType());
            List<ColorGroup> groups = new ArrayList<>(read == null ? List.of() : read);
            groups.removeIf(group -> group == null || group.id() == null);
            return groups;
        } catch (JsonParseException e) {
            return new ArrayList<>();
        }
    }

    /** As stored, null for none. */
    public static String toJson(List<ColorGroup> groups) {
        return groups == null || groups.isEmpty() ? null : GSON.toJson(groups);
    }
}
