package com.github.enerccio.joi.domain.chat.turn;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.util.List;

/**
 * One of the things the user said or did in a message, as a chat shows it: a message has more than one when the user wrote again before the reply came and
 * all of it was sent together. What the model is told is the input of the message.
 *
 * @param text   the words
 * @param action whether the user did this rather than wrote it: the text only tells what they did, and the model may be told something else
 * @param images the ids of the images that came with it
 * @param files  the paths of the files that came with it
 */
public record SaidPart(String text, boolean action, List<String> images, List<String> files) {

    private static final Gson GSON = new Gson();

    public SaidPart {
        images = images == null ? List.of() : List.copyOf(images);
        files = files == null ? List.of() : List.copyOf(files);
    }

    /** As it is stored, null for none. */
    public static String toJson(List<SaidPart> parts) {
        return parts == null || parts.isEmpty() ? null : GSON.toJson(parts);
    }

    public static List<SaidPart> fromJson(String json) {
        return json == null || json.isBlank() ? List.of() : GSON.fromJson(json, new TypeToken<List<SaidPart>>() {
        }.getType());
    }
}
