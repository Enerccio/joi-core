package com.github.enerccio.joi.domain.chat.turn.impl;

import com.github.enerccio.joi.domain.summary.SummaryText;
import com.github.enerccio.joi.domain.conversation.Conversations;
import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.chat.ToolUsage;
import com.github.enerccio.joi.domain.chat.ResultBlocks;
import com.github.enerccio.joi.domain.chat.PrivacyNotes;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.llm.commons.domain.service.inference.LLMToolCall;
import com.github.enerccio.joi.domain.summary.MessageTokens;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.joi.domain.chat.MessageStamps;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.templates.DeliveryLostTemplateData;
import com.github.enerccio.joi.domain.service.MemoryService;
import com.github.enerccio.joi.domain.service.SummarizerService;
import com.github.enerccio.joi.domain.templates.RecalledMemoriesTemplateData;
import com.github.enerccio.joi.domain.templates.SentFilesTemplateData;
import com.github.enerccio.joi.domain.chat.turn.TurnController;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.chat.turn.TurnStepBase;
import com.github.enerccio.joi.domain.chat.turn.TurnStepType;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.service.ChatImageService;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.templates.ImageNoteTemplateData;
import com.github.enerccio.joi.domain.chat.turn.TurnProperties;
import com.github.enerccio.llm.commons.domain.service.inference.LLMAttachment;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.service.inference.LLMRole;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Her system prompt, every message no summary covers and what the user said. Her history has no count: when the prompt would pass
 * {@link JoiDefaults#HISTORY_PROMPT_PERCENT} of her chat model's context, the turn has the oldest messages summarized first
 * ({@code SummarizerService.makeRoom}), waits for it and builds the prompt again, and she is told of the summaries with the words.
 */
public class PayloadStep extends TurnStepBase {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PayloadStep.class);

    @Autowired
    private PersonaService personaService;

    @Autowired
    private ChatImageService chatImageService;

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private MemoryService memoryService;

    @Autowired
    private SummarizerService summarizerService;
    @Autowired
    private Conversations conversations;

    /** How many memories that fit what was said are added to it at most. */
    private static final int RECALLED = 10;

    @Override
    protected void onStep(TurnController controller) throws Exception {
        Joi joi = controller.getJoi();
        Conversation conversation = controller.getInput().conversation();
        String user = conversations.userName(joi, conversation);
        SummaryText words = new SummaryText(conversations.days(joi));
        String system = personaService.renderChatSystemPrompt(controller.getJoi(), null, controller.getMood().key(),
                controller.getTemplateData());
        List<LLMChatMessage> payload = new ArrayList<>();
        payload.add(LLMChatMessage.of(LLMRole.SYSTEM, system));
        List<LLMChatMessage> before = conversations.beforeHistory(joi, conversation);
        payload.addAll(before);
        // what a summary covers is in her system prompt instead, so the history starts where the summaries end; it has no count, so it
        // stays the same from turn to turn (the cache of the prompt keeps it) until a summary is made
        List<ChatMessage> window = chatMessageService.findLatestExchangesSince(joi, conversation, summarizerService.coveredUpTo(joi, conversation),
                Integer.MAX_VALUE);
        if (!Boolean.TRUE.equals(controller.getProperties().get(TurnProperties.ROOM_ASKED)) && overfills(controller, system, before, window)) {
            // it would not fit her chat model's context: the oldest are summarized now, then the prompt is made again (once)
            controller.getProperties().put(TurnProperties.ROOM_ASKED, Boolean.TRUE);
            summarizerService.makeRoom(joi, conversation).whenComplete((events, error) -> controller.wrapCallback(() -> {
                if (error != null) {
                    log.warn("Her history could not be summarized to fit the context: {}", error.getMessage(), error);
                } else if (!events.isEmpty()) {
                    controller.getProperties().put(TurnProperties.SUMMARY_EVENTS, List.copyOf(events));
                }
                controller.jumpTo(TurnStepType.PAYLOAD);
            }).run());
            return;
        }
        Date previous = null;
        // the first message of the prompt always has its time line, so she knows the day; the others when a pause was
        // before them, see MessageStamps
        boolean first = true;
        boolean sees = controller.getAi().isMultimodal();
        // only a private turn gets the private messages; any other (a model outside the house, or a private one with privacy mode off,
        // whose reply is public) gets notes that privacy mode was entered and left for each run of them, before the next words of the user
        boolean local = Boolean.TRUE.equals(controller.getProperties().get(TurnProperties.PRIVATE)) && PrivateModel.is(controller.getAi());
        String hiddenNotes = null;
        for (PrivacyNotes.Piece piece : local ? window.stream().<PrivacyNotes.Piece>map(PrivacyNotes.Said::new).toList()
                : PrivacyNotes.publicView(window, joi.isPrivacyMode())) {
            if (piece instanceof PrivacyNotes.Hidden hidden) {
                hiddenNotes = join(hiddenNotes, PrivacyNotes.notes(personaService, joi, hidden));
                continue;
            }
            ChatMessage earlier = ((PrivacyNotes.Said) piece).message();
            if (StringUtils.isNotBlank(earlier.getInput()) || !earlier.imageUuids().isEmpty() || !earlier.sentFilePaths().isEmpty() || hiddenNotes != null) {
                // an image is in the message the same way in every prompt that holds it: the file as it was kept, or the note written once
                // a long web result she was told (a task's event) is a note after its turn: ResultBlocks.brief, the same note every time
                String sent = MessageStamps.stamped(personaService, joi, join(hiddenNotes, join(ResultBlocks.brief(StringUtils.defaultString(earlier.getInput())), sentFiles(joi, user, earlier.sentFilePaths()))),
                        earlier.getSentAt(), previous, first, user, words);
                // what stood after the words when it was sent, where the application keeps it
                payload.add(withImages(LLMChatMessage.of(LLMRole.USER, StringUtils.isBlank(earlier.getAddition()) ? sent : sent + "\n" + earlier.getAddition()),
                        joi, user, earlier.imageUuids(), earlier.imageNoteTexts(), sees));
                first = false;
                hiddenNotes = null;
            }
            payload.addAll(keptCalls(earlier));
            if (StringUtils.isNotBlank(earlier.getResponse())) {
                payload.add(LLMChatMessage.of(LLMRole.ASSISTANT, earlier.getResponse()));
                if (earlier.getDeliveryLost() != null) {
                    // a device lost its connection while the reply was delivered: a note before the next message, the same in every prompt
                    hiddenNotes = join(hiddenNotes, deliveryLost(joi, user, earlier.getDeliveryLost()));
                }
            }
            previous = earlier.getSentAt();
        }
        // what was said now: its time line, and the memories that fit it after it (in the later prompts
        // only when the application keeps sent messages as they were; the always recalled ones are in the system prompt)
        String said = inputText(controller);
        StringBuilder text = new StringBuilder(MessageStamps.stamped(personaService, joi, join(hiddenNotes, join(said, sentFiles(joi, user, controller.getInput().files()))), controller.getSent(), previous, first,
                user, words));
        List<String> images = controller.getInput().images();
        List<String> notes = List.of();
        if (!images.isEmpty() && !sees) {
            // the chat model cannot see: a model that can writes what the image shows, once, and the note is stored with the message
            notes = new ArrayList<>();
            for (String image : images) {
                try {
                    notes.add(chatImageService.describe(joi, image, said, Boolean.TRUE.equals(controller.getProperties().get(TurnProperties.PRIVATE))));
                } catch (Exception e) {
                    throw new IllegalStateException("The image could not be described for her: " + e.getMessage(), e);
                }
            }
            controller.getProperties().put(TurnProperties.IMAGE_NOTES, notes);
        }
        // the state of her body now: in this message and not in the system prompt, so a change of it leaves what stands before it to the cache
        StringBuilder addition = new StringBuilder();
        Object state = controller.getProperties().get(TurnProperties.BODY_STATE);
        if (state instanceof String body && StringUtils.isNotBlank(body)) {
            addition.append(body);
        }
        String recalled = memoryService.recalled(joi, said, RECALLED, local, conversations.memoryScope(joi, conversation));
        if (recalled != null) {
            RecalledMemoriesTemplateData data = new RecalledMemoriesTemplateData();
            data.setMemories(recalled);
            data.talkingTo(user);
            String block = personaService.render(joi, JoiPromptField.RECALLED_MEMORIES, data);
            if (StringUtils.isNotBlank(block)) {
                addition.append(addition.isEmpty() ? "" : "\n").append(block);
            }
        }
        if (!addition.isEmpty()) {
            text.append('\n').append(addition);
            controller.getProperties().put(TurnProperties.ADDITION, addition.toString());
        }
        payload.add(withImages(LLMChatMessage.of(LLMRole.USER, text.toString()), joi, user, images, notes, sees));
        controller.setPayload(payload);
        controller.emitEvent(TurnEvents.AFTER_PREPARE_PAYLOAD, controller::next);
    }

    /** One text, then the other, such as the notes of the private messages left out and the words; either alone when the other is null or blank. */
    private static String join(String notes, String text) {
        if (StringUtils.isBlank(notes)) {
            return StringUtils.isBlank(text) ? StringUtils.defaultString(notes, text) : text;
        }
        return StringUtils.isBlank(text) ? notes : notes + "\n" + text;
    }

    /**
     * The calls of an earlier exchange whose results stay in her history ({@code ToolUsage.kept}), as they happened: her call, then what
     * each answered, before her reply. Built from what was stored, with ids made from the message and the call's place, so it reads the
     * same in every prompt and the cache keeps it. Empty when none was kept: the calls that only did something leave no trace.
     */
    static List<LLMChatMessage> keptCalls(ChatMessage earlier) {
        List<ToolUsage> kept = ToolUsage.fromJson(earlier.getToolCalls()).stream().filter(ToolUsage::kept).toList();
        if (kept.isEmpty()) {
            return List.of();
        }
        List<LLMToolCall> calls = new ArrayList<>();
        List<LLMChatMessage> results = new ArrayList<>();
        for (int i = 0; i < kept.size(); i++) {
            ToolUsage usage = kept.get(i);
            String id = "kept_" + earlier.getId() + "_" + i;
            calls.add(LLMToolCall.of(id, usage.name(), StringUtils.defaultIfBlank(usage.arguments(), "{}")));
            // a long web result is a note in the later prompts; it was read in full in its own turn
            results.add(LLMChatMessage.ofToolResult(id, ResultBlocks.brief(StringUtils.defaultString(usage.result()))));
        }
        List<LLMChatMessage> messages = new ArrayList<>();
        messages.add(LLMChatMessage.ofToolCalls("", calls));
        messages.addAll(results);
        return messages;
    }

    /**
     * The words of the turn as she gets them and as they are stored: what she is told of the summaries the turn made first, if any,
     * then the input.
     */
    public static String inputText(TurnController controller) {
        @SuppressWarnings("unchecked")
        List<String> events = (List<String>) controller.getProperties().get(TurnProperties.SUMMARY_EVENTS);
        String input = controller.getInput().text();
        if (events == null || events.isEmpty()) {
            return input;
        }
        String told = String.join("\n\n", events);
        return StringUtils.isBlank(input) ? told : told + "\n\n" + input;
    }

    /**
     * Whether the prompt (her system prompt, what stands before the history, the history, the words and images of the turn; about, see {@link MessageTokens}) would pass
     * {@link JoiDefaults#HISTORY_PROMPT_PERCENT} of her chat model's context; never when the model does not say how long it is, or
     * with no history to summarize.
     */
    private boolean overfills(TurnController controller, String system, List<LLMChatMessage> before, List<ChatMessage> window) throws Exception {
        AI ai = controller.getAi();
        if (ai == null || ai.getMaxContext() == null || ai.getMaxContext() <= 0 || window.size() < 2) {
            return false;
        }
        long budget = (long) ai.getMaxContext() * JoiDefaults.HISTORY_PROMPT_PERCENT / 100;
        long tokens = (StringUtils.length(system) + StringUtils.length(controller.getInput().text()) + MessageTokens.CHARS_PER_TOKEN - 1)
                / MessageTokens.CHARS_PER_TOKEN + MessageTokens.of(window) + chatImageService.tokens(controller.getInput().images());
        for (LLMChatMessage message : before) {
            tokens += MessageTokens.of(message.getContent());
        }
        return tokens > budget;
    }

    /**
     * The images of a message: as attachments when the chat model can see, else as the notes written about them, put after the words.
     * A message of the history whose note was never written (the model was changed since) says so, as it says it in every prompt.
     */
    private LLMChatMessage withImages(LLMChatMessage message, Joi joi, String user, List<String> images, List<String> notes, boolean sees)
            throws Exception {
        if (images.isEmpty()) {
            return message;
        }
        if (sees) {
            for (String image : images) {
                LLMAttachment attachment = chatImageService.attachment(image);
                if (attachment != null) {
                    message.addAttachment(attachment);
                }
            }
            return message;
        }
        StringBuilder text = new StringBuilder(StringUtils.defaultString(message.getContent()));
        for (int i = 0; i < images.size(); i++) {
            ImageNoteTemplateData data = new ImageNoteTemplateData();
            data.talkingTo(user);
            data.setShows(i < notes.size() && StringUtils.isNotBlank(notes.get(i)) ? notes.get(i) : "(it was not described)");
            String note = personaService.render(joi, JoiPromptField.IMAGE_NOTE, data);
            if (StringUtils.isNotBlank(note)) {
                text.append(text.isEmpty() ? "" : "\n").append(note);
            }
        }
        message.setContent(text.toString());
        return message;
    }

    @Override
    public TurnStepType getType() {
        return TurnStepType.PAYLOAD;
    }

    /** What she is told of the files the user sent with a message, null for none: where they are in her workspace, the same in every prompt. */
    private String sentFiles(Joi joi, String user, List<String> paths) throws Exception {
        if (paths.isEmpty()) {
            return null;
        }
        SentFilesTemplateData data = new SentFilesTemplateData();
        data.talkingTo(user);
        data.setFiles(String.join(", ", paths));
        return StringUtils.trimToNull(personaService.render(joi, JoiPromptField.SENT_FILES_NOTE, data));
    }

    private String deliveryLost(Joi joi, String user, String node) throws Exception {
        DeliveryLostTemplateData data = new DeliveryLostTemplateData();
        data.talkingTo(user);
        data.setNode(node);
        String note = personaService.render(joi, JoiPromptField.DELIVERY_LOST_NOTE, data).strip();
        return note.isEmpty() ? null : note;
    }
}
