package com.github.enerccio.joi.domain.chat.turn;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import java.util.List;

/**
 * What the turn was asked for.
 *
 * @param text      what the user said, or the event as she is told it; may be empty when {@code images} has some
 * @param node      the node the words came from, null for none
 * @param speak     whether to speak the reply (when she has a voice)
 * @param pieces    speak in pieces as they are rendered instead of the whole reply at once
 * @param eventKind the kind of the event the turn answers ({@code node.first_boot}, {@code node.connected}...), null
 *                  for the user's words; stored as an event message
 * @param conversation the conversation it is said in, null for the only one of the character
 * @param images    the uuids of the images the user sent with the words (see {@code ChatImageService}), empty for none; never for an event
 * @param files     the paths of the files the user sent with the words, in her workspace ({@code JoiWorkspaceService.receive}), empty for none; never
 *                  for an event
 * @param shown     what a chat shows in place of {@code text}, when the user did something rather than wrote it or said more than one thing (stored with
 *                  the message, {@code ChatMessage.shownParts}); empty when the text is what they wrote
 */
public record TurnInput(String text, String node, boolean speak, boolean pieces, String eventKind, List<String> images, String profile,
                        Conversation conversation, List<String> files, List<SaidPart> shown) {

    public TurnInput {
        images = images == null ? List.of() : List.copyOf(images);
        files = files == null ? List.of() : List.copyOf(files);
        shown = shown == null ? List.of() : List.copyOf(shown);
    }

    public TurnInput(String text, String node, boolean speak, boolean pieces, String eventKind, List<String> images, String profile,
                     Conversation conversation, List<String> files) {
        this(text, node, speak, pieces, eventKind, images, profile, conversation, files, null);
    }

    public TurnInput(String text, String node, boolean speak, boolean pieces, String eventKind, List<String> images, String profile,
                     Conversation conversation) {
        this(text, node, speak, pieces, eventKind, images, profile, conversation, List.of());
    }

    /** The same, shown to the user as this; empty for the text. */
    public TurnInput shownAs(List<SaidPart> shown) {
        return new TurnInput(text, node, speak, pieces, eventKind, images, profile, conversation, files, shown);
    }

    /** What a chat shows of it. */
    public List<SaidPart> shownParts() {
        return shown.isEmpty() ? List.of(new SaidPart(text, false, images, files)) : shown;
    }

    /** In the only conversation of the character. */
    public TurnInput(String text, String node, boolean speak, boolean pieces, String eventKind, List<String> images, String profile) {
        this(text, node, speak, pieces, eventKind, images, profile, null);
    }

    /** The same, said in the conversation; null for the only one of the character. */
    public TurnInput in(Conversation conversation) {
        return new TurnInput(text, node, speak, pieces, eventKind, images, profile, conversation, files, shown);
    }

    /** The same, with files the user sent. */
    public TurnInput withFiles(List<String> files) {
        return new TurnInput(text, node, speak, pieces, eventKind, images, profile, conversation, files, shown);
    }

    /** What an event or a message without images asks for. */
    public TurnInput(String text, String node, boolean speak, boolean pieces, String eventKind, List<String> images) {
        this(text, node, speak, pieces, eventKind, images, null);
    }

    public TurnInput(String text, String node, boolean speak, boolean pieces, String eventKind) {
        this(text, node, speak, pieces, eventKind, List.of(), null);
    }

    /** The same, from a node in this profile (see {@code ProfileService}); null for the default one. */
    public TurnInput withProfile(String profile) {
        return new TurnInput(text, node, speak, pieces, eventKind, images, profile, conversation, files, shown);
    }

    /** The user's words. */
    public TurnInput(String text, String node, boolean speak, boolean pieces) {
        this(text, node, speak, pieces, null, List.of(), null);
    }

    /** Whether the turn answers an event rather than the user's words. */
    public boolean isEvent() {
        return eventKind != null;
    }
}
