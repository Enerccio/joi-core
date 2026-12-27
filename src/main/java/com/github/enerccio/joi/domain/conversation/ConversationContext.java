package com.github.enerccio.joi.domain.conversation;

import com.github.enerccio.joi.domain.templates.ChatTemplateData;
import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;

import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * What the application knows of a conversation and the core needs for its prompts. A bean the application registers when it wants something
 * else than the defaults here, which are those of one conversation with the user; the core asks {@link Conversations}. The conversation is
 * null for the only one of a character. Called in the request scope of her user, in every turn and for every summary: the same conversation
 * is answered the same until the user changes something, since the answers stand early in the prompt.
 */
public interface ConversationContext {

    /** The name behind {@code {{user}}}; null for what she calls the user along the chain of the settings. */
    default String userName(Joi joi, Conversation conversation) throws Exception {
        return null;
    }

    /** The text about the user in her system prompt ({@code {{#profile}}}); null for none. */
    default String profile(Joi joi, Conversation conversation) throws Exception {
        return null;
    }

    /**
     * Whether she has her body in the conversation. Without it her prompt says nothing of a body, and the functions that need one
     * ({@code TurnToolProvider.needsBody}) are not offered. The same in every turn of the conversation.
     */
    default boolean body(Joi joi, Conversation conversation) throws Exception {
        return true;
    }

    /**
     * Whether the user can see her body move in the conversation now, asked at the start of each turn. When not, the functions that only move her
     * ({@code TurnToolProvider.needsSight}) are not offered, and her prompt names no expressions and no stance. A change makes the model read
     * the whole prompt again: it should follow something that changes seldom, such as a video chat that is opened.
     */
    default boolean seen(Joi joi, Conversation conversation) throws Exception {
        return true;
    }

    /**
     * The names of functions of the core she does not have in the conversation: any of those of her body, her mood and her files. Her prompt
     * then names no other bodies, outfits or parts to switch. The same in every turn, but for a choice the user makes.
     */
    default Set<String> withheld(Joi joi, Conversation conversation) throws Exception {
        return Set.of();
    }

    /** The model she talks with in the conversation, one of the user's; null for her own, as everywhere else ({@code ChatService.chatModel}). */
    default AI chatModel(Joi joi, Conversation conversation) throws Exception {
        return null;
    }

    /**
     * Whether what is said to her names its speakers itself, as in a talk of several ("Anna: Good morning"): the text a summary is made of
     * then does not put the user's name before it.
     */
    default boolean namesSpeakers(Joi joi, Conversation conversation) throws Exception {
        return false;
    }

    /**
     * Which memories the conversation makes and sees: the ones of this scope and the ones of none. Null for all of them, and what she writes
     * down then has none. The files of her workspace are apart by it too: each scope has its own.
     */
    default String memoryScope(Joi joi, Conversation conversation) throws Exception {
        return null;
    }

    /**
     * The data of her system prompt, with the variables the application adds filled in; the core fills in its own. An application whose
     * master template has more variables gives a subclass and names it in {@link #templateDataClass}.
     */
    default ChatTemplateData templateData(Joi joi, Conversation conversation) throws Exception {
        return new ChatTemplateData();
    }

    /** The class of {@link #templateData}: the variables the user is told of beside the master template. */
    default Class<? extends ChatTemplateData> templateDataClass() {
        return ChatTemplateData.class;
    }

    /** Messages between her system prompt and the history, such as what she knows from another conversation; empty for none. */
    default List<LLMChatMessage> beforeHistory(Joi joi, Conversation conversation) throws Exception {
        return List.of();
    }

    /** When the story of the character began: she counts its days from it ("Day 12") and is told no real date. Null for the calendar. */
    default Date storyStart(Joi joi) throws Exception {
        return null;
    }
}
