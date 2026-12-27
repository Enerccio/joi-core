package com.github.enerccio.joi.domain.model.impl;

import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import com.github.enerccio.llm.commons.domain.traits.Fulltextable;
import jakarta.persistence.*;

import java.util.Date;

/**
 * One exchange of the conversation, like a part of Marginalia: the input (what the user said, or the event that
 * happened, see {@link ChatMessageType}) and the assistant's response with her reasoning. The prompt that was sent for
 * it is a {@link MessagePrompt}, stored apart.
 * <p>
 * Columns are what the prompt building and the summaries query: the assistant, the type, when it was said (summaries
 * cover a time, not a list of messages), whether it is pinned (kept verbatim in the prompt) or private (only for local
 * models). The rest is extended attributes.
 */
@Entity
@Table(name = "chat_messages")
public class ChatMessage extends ExtendableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "joi_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Joi joi;

    /** The conversation it belongs to, null for the only one of the character. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "conversation_id")
    @CleanupReference(Policy.OWNED_BY)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ChatMessageType type = ChatMessageType.USER;

    /** When the input came: the time summaries cover. */
    @Column(nullable = false)
    private Date sentAt;

    /** Kept verbatim in the prompt (a promise, an exact instruction), never compacted into a summary. */
    @Column(nullable = false)
    private boolean pinned;

    /** Said in privacy mode: put only into prompts for local models, left out of roll-ups for external ones. */
    @Column(nullable = false)
    private boolean privateMode;

    /**
     * What stood after the words in the prompt of its turn (the state of her body, the memories that fit), when the application keeps sent
     * messages as they were ({@code FeaturesProvider.keepsSentMessages}); null when there was none or it does not.
     */
    @ExtendedAttribute
    @Transient
    private String addition;

    /** The user's words, or the event as the assistant is told it. */
    @ExtendedAttribute
    @Fulltextable
    @Transient
    private String input;

    /**
     * What a chat shows in place of {@link #input} ({@link com.github.enerccio.joi.domain.chat.turn.SaidPart}, JSON), when the user did something rather than
     * wrote it or said more than one thing; null when the input is what they wrote.
     */
    @ExtendedAttribute
    @Transient
    private String shown;

    /** The kind of the event ({@code node.connected}, {@code timer}...), null for the user's words. */
    @ExtendedAttribute
    @Transient
    private String eventKind;

    /** The node the input came from, null when it did not come from one (the UI). */
    @ExtendedAttribute
    @Transient
    private String node;

    /**
     * The device (node) that lost its connection while her reply was delivered to it, null when none did: the user may have missed the
     * end of it, and her next prompt says so before the next message ({@code JoiPromptField.DELIVERY_LOST_NOTE}).
     */
    @ExtendedAttribute
    @Transient
    private String deliveryLost;

    /**
     * The images the user sent with the words, as the uuids of their resources (JSON array, in the order sent), null for none. Each
     * resource is linked to the message and kept until it goes (see {@code ChatImageService}).
     */
    @ExtendedAttribute
    @Transient
    private String images;

    /**
     * What a model that can see wrote about each image (JSON array, one text per image in the order of {@link #images}), null when
     * nothing was written: the chat model could see them itself. It is made once, in the turn of the message, and then shown the same
     * in every prompt after, so the model's cache of the prompt keeps it.
     */
    @ExtendedAttribute
    @Transient
    private String imageNotes;

    /**
     * The pictures her tools brought in this turn (a node's {@code tool_result.images}, such as a page's screenshot), as the uuids of
     * their resources (JSON array, in the order they came), null for none. Linked to the message and kept and deleted with it like
     * {@link #images}; shown with her reply, never given to the model again (she saw them in their turn).
     */
    @ExtendedAttribute
    @Transient
    private String toolImages;

    /**
     * About how many tokens the {@link #images} take in a prompt, estimated by their pixels when the message is stored (Marginalia's
     * {@code EstimatedImageTokenizer}), null for none or for a message stored before the estimate: the summaries' count of her history
     * reads it instead of the images' files.
     */
    @ExtendedAttribute
    @Transient
    private Long imageTokens;

    /**
     * The files the user sent with the words, as their paths in her workspace (JSON array, in the order sent), null for none. She is told of them
     * after the words, in every prompt that holds the message ({@code JoiPromptField.SENT_FILES_NOTE}).
     */
    @ExtendedAttribute
    @Transient
    private String sentFiles;

    /** The files she made or changed in her workspace in this turn, as their paths (JSON array), null for none; shown with her reply. */
    @ExtendedAttribute
    @Transient
    private String madeFiles;

    /** Those of {@link #madeFiles} that were not there before: they go when the message is taken back. */
    @ExtendedAttribute
    @Transient
    private String newFiles;

    @ExtendedAttribute
    @Fulltextable
    @Transient
    private String response;

    /** The thinking of the model before the response, null when it did not think. */
    @ExtendedAttribute
    @Transient
    private String responseReasoning;

    /** The response as the model wrote it, before the user edited it; null when not edited. */
    @ExtendedAttribute
    @Transient
    private String originalResponse;

    /** The tool calls of the response and their results (JSON), null for none. */
    @ExtendedAttribute
    @Transient
    private String toolCalls;

    /** Her reply spoken, one audio file as a resource of the user; null when it was not spoken (or the speech failed). */
    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.OWNS, target = Resource.class)
    private Long clipResourceId;

    /** The mood she was in. */
    @ExtendedAttribute
    @Transient
    private String mood;

    @ExtendedAttribute
    @Transient
    private String modelUsed;

    @ExtendedAttribute
    @Transient
    private String protocolUsed;

    /** Whether the model that answered is outside the house (privacy: which provider saw the turn). */
    @ExtendedAttribute
    @Transient
    private Boolean externalModel;

    @ExtendedAttribute
    @Transient
    private Long promptTokens;

    @ExtendedAttribute
    @Transient
    private Long tokenCount;

    @ExtendedAttribute
    @Transient
    private Long tokenReasoningCount;

    @ExtendedAttribute
    @Transient
    private Date request;

    /** The first token of the response (or of the reasoning). */
    @ExtendedAttribute
    @Transient
    private Date ttft;

    @ExtendedAttribute
    @Transient
    private Date reasoningEnd;

    @ExtendedAttribute
    @Transient
    private Date responseEnd;

    public String getAddition() {
        return addition;
    }

    public void setAddition(String addition) {
        this.addition = addition;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public void setConversation(Conversation conversation) {
        this.conversation = conversation;
    }

    public Joi getJoi() {
        return joi;
    }

    public void setJoi(Joi joi) {
        this.joi = joi;
    }

    public ChatMessageType getType() {
        return type;
    }

    public void setType(ChatMessageType type) {
        this.type = type;
    }

    public Date getSentAt() {
        return sentAt;
    }

    public void setSentAt(Date sentAt) {
        this.sentAt = sentAt;
    }

    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    public boolean isPrivateMode() {
        return privateMode;
    }

    public void setPrivateMode(boolean privateMode) {
        this.privateMode = privateMode;
    }

    /** What the user said or did, as a chat shows it: the input, when nothing else is stored. */
    public java.util.List<com.github.enerccio.joi.domain.chat.turn.SaidPart> shownParts() {
        java.util.List<com.github.enerccio.joi.domain.chat.turn.SaidPart> parts = com.github.enerccio.joi.domain.chat.turn.SaidPart.fromJson(shown);
        return parts.isEmpty() ? java.util.List.of(new com.github.enerccio.joi.domain.chat.turn.SaidPart(input, false, imageUuids(), sentFilePaths())) : parts;
    }

    public String getShown() {
        return shown;
    }

    public void setShown(String shown) {
        this.shown = shown;
    }

    public String getInput() {
        return input;
    }

    public void setInput(String input) {
        this.input = input;
    }

    public String getEventKind() {
        return eventKind;
    }

    public void setEventKind(String eventKind) {
        this.eventKind = eventKind;
    }

    public String getDeliveryLost() {
        return deliveryLost;
    }

    public void setDeliveryLost(String deliveryLost) {
        this.deliveryLost = deliveryLost;
    }

    public String getNode() {
        return node;
    }

    public void setNode(String node) {
        this.node = node;
    }

    public String getImages() {
        return images;
    }

    public void setImages(String images) {
        this.images = images;
    }

    public String getImageNotes() {
        return imageNotes;
    }

    public void setImageNotes(String imageNotes) {
        this.imageNotes = imageNotes;
    }

    public Long getImageTokens() {
        return imageTokens;
    }

    public void setImageTokens(Long imageTokens) {
        this.imageTokens = imageTokens;
    }

    public String getToolImages() {
        return toolImages;
    }

    public void setToolImages(String toolImages) {
        this.toolImages = toolImages;
    }

    public String getSentFiles() {
        return sentFiles;
    }

    public void setSentFiles(String sentFiles) {
        this.sentFiles = sentFiles;
    }

    public String getMadeFiles() {
        return madeFiles;
    }

    public void setMadeFiles(String madeFiles) {
        this.madeFiles = madeFiles;
    }

    public String getNewFiles() {
        return newFiles;
    }

    public void setNewFiles(String newFiles) {
        this.newFiles = newFiles;
    }

    /** The paths of the files the user sent with the message; empty for none. */
    public java.util.List<String> sentFilePaths() {
        return jsonStrings(sentFiles);
    }

    /** The paths of the files she made or changed in the turn; empty for none. */
    public java.util.List<String> madeFilePaths() {
        return jsonStrings(madeFiles);
    }

    /** The paths of the files that came with the message: what the user sent and what she made anew. */
    public java.util.List<String> ownFilePaths() {
        java.util.List<String> own = new java.util.ArrayList<>(jsonStrings(sentFiles));
        own.addAll(jsonStrings(newFiles));
        return own;
    }

    /** The uuids of the pictures her tools brought in the turn, in the order they came; empty for none. */
    public java.util.List<String> toolImageUuids() {
        return jsonStrings(toolImages);
    }

    /** The uuids of the images of the message, in the order sent; empty for none. */
    public java.util.List<String> imageUuids() {
        return jsonStrings(images);
    }

    /** What was written about each image (see {@link #imageNotes}), empty for none. */
    public java.util.List<String> imageNoteTexts() {
        return jsonStrings(imageNotes);
    }

    /** A list of strings as the JSON array the message keeps; null for an empty list. */
    public static String toJson(java.util.List<String> strings) {
        if (strings == null || strings.isEmpty()) {
            return null;
        }
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        strings.forEach(array::add);
        return array.toString();
    }

    private static java.util.List<String> jsonStrings(String json) {
        if (json == null || json.isBlank()) {
            return java.util.List.of();
        }
        java.util.List<String> list = new java.util.ArrayList<>();
        com.google.gson.JsonParser.parseString(json).getAsJsonArray().forEach(e -> list.add(e.isJsonNull() ? "" : e.getAsString()));
        return list;
    }

    public String getResponse() {
        return response;
    }

    public void setResponse(String response) {
        this.response = response;
    }

    public String getResponseReasoning() {
        return responseReasoning;
    }

    public void setResponseReasoning(String responseReasoning) {
        this.responseReasoning = responseReasoning;
    }

    public String getOriginalResponse() {
        return originalResponse;
    }

    public void setOriginalResponse(String originalResponse) {
        this.originalResponse = originalResponse;
    }

    public String getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(String toolCalls) {
        this.toolCalls = toolCalls;
    }

    public Long getClipResourceId() {
        return clipResourceId;
    }

    public void setClipResourceId(Long clipResourceId) {
        this.clipResourceId = clipResourceId;
    }

    public String getMood() {
        return mood;
    }

    public void setMood(String mood) {
        this.mood = mood;
    }

    public String getModelUsed() {
        return modelUsed;
    }

    public void setModelUsed(String modelUsed) {
        this.modelUsed = modelUsed;
    }

    public String getProtocolUsed() {
        return protocolUsed;
    }

    public void setProtocolUsed(String protocolUsed) {
        this.protocolUsed = protocolUsed;
    }

    public Boolean getExternalModel() {
        return externalModel;
    }

    public void setExternalModel(Boolean externalModel) {
        this.externalModel = externalModel;
    }

    public Long getPromptTokens() {
        return promptTokens;
    }

    public void setPromptTokens(Long promptTokens) {
        this.promptTokens = promptTokens;
    }

    public Long getTokenCount() {
        return tokenCount;
    }

    public void setTokenCount(Long tokenCount) {
        this.tokenCount = tokenCount;
    }

    public Long getTokenReasoningCount() {
        return tokenReasoningCount;
    }

    public void setTokenReasoningCount(Long tokenReasoningCount) {
        this.tokenReasoningCount = tokenReasoningCount;
    }

    public Date getRequest() {
        return request;
    }

    public void setRequest(Date request) {
        this.request = request;
    }

    public Date getTtft() {
        return ttft;
    }

    public void setTtft(Date ttft) {
        this.ttft = ttft;
    }

    public Date getReasoningEnd() {
        return reasoningEnd;
    }

    public void setReasoningEnd(Date reasoningEnd) {
        this.reasoningEnd = reasoningEnd;
    }

    public Date getResponseEnd() {
        return responseEnd;
    }

    public void setResponseEnd(Date responseEnd) {
        this.responseEnd = responseEnd;
    }
}
