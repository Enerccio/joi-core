package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.collections.MemoryImportance;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Memory;
import com.github.enerccio.joi.domain.repository.MemoryRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;

import java.util.Collection;
import java.util.List;

/** The memories of the assistants. */
public interface MemoryService extends ExtendableService<Memory, MemoryRepository> {

    /** The memories of the importance. */
    List<Memory> findByImportance(Joi joi, MemoryImportance importance) throws Exception;

    /** All her memories, the newest first. */
    List<Memory> findAll(Joi joi) throws Exception;

    /** A memory the user writes for her: approved, of medium importance, empty until filled in. */
    Memory create(Joi joi) throws Exception;

    /**
     * Stores what the user changed on one of her memories: its name, importance, keywords and text.
     *
     * @return the memory as stored, null when it isn't hers (or is gone)
     */
    Memory update(Joi joi, Memory memory) throws Exception;

    /**
     * What she writes down herself ({@code remember}): an unapproved memory, the user reviews it in the Memories tab.
     *
     * @param importance null for medium
     */
    Memory remember(Joi joi, String name, String text, String keywords, MemoryImportance importance) throws Exception;

    /**
     * {@link #remember(Joi, String, String, String, MemoryImportance)}, private when she writes it down in privacy mode: it is recalled
     * only into prompts for a private model.
     */
    Memory remember(Joi joi, String name, String text, String keywords, MemoryImportance importance, boolean privateMode) throws Exception;

    /** The same, made in conversations of the scope, which alone recall it; null for a memory every conversation recalls. */
    Memory remember(Joi joi, String name, String text, String keywords, MemoryImportance importance, boolean privateMode, String scope)
            throws Exception;

    /**
     * Her memories that fit the words, the best first ({@code recall}): a memory scores by the words of the query found
     * in its keywords, its name and its text, the keywords counting most.
     *
     * @param limit at most this many
     */
    List<Memory> search(Joi joi, String query, int limit) throws Exception;

    /** {@link #search(Joi, String, int)}; the private memories left out unless {@code withPrivate} (the model is private). */
    List<Memory> search(Joi joi, String query, int limit, boolean withPrivate) throws Exception;

    /** The same for a conversation of the scope ({@link Memory#seenIn}), null for all her memories. */
    List<Memory> search(Joi joi, String query, int limit, boolean withPrivate, String scope) throws Exception;

    /**
     * The memories in her system prompt ({@code {{#memories}}}): the important ones, always, at most {@code limit}, one
     * line each. They do not depend on what was said, so the system prompt is the same from turn to turn (the model's
     * cache of it keeps). Null when there is none.
     */
    String important(Joi joi, int limit) throws Exception;

    /** {@link #important(Joi, int)}; the private memories left out unless {@code withPrivate} (the model is private). */
    String important(Joi joi, int limit, boolean withPrivate) throws Exception;

    /** The same for a conversation of the scope ({@link Memory#seenIn}), null for all her memories. */
    String important(Joi joi, int limit, boolean withPrivate, String scope) throws Exception;

    /**
     * The memories that fit what was said, for the message ({@code RECALLED_MEMORIES}): the ones with a keyword in the
     * words said, the important ones left out (they are in her system prompt), at most {@code limit}, one line each.
     * Null when there is none.
     */
    String recalled(Joi joi, String said, int limit) throws Exception;

    /** {@link #recalled(Joi, String, int)}; the private memories left out unless {@code withPrivate} (the model is private). */
    String recalled(Joi joi, String said, int limit, boolean withPrivate) throws Exception;

    /** The same for a conversation of the scope ({@link Memory#seenIn}), null for all her memories. */
    String recalled(Joi joi, String said, int limit, boolean withPrivate, String scope) throws Exception;

    /** Sets the message the memories come from: the turn she wrote them down in was stored. */
    void madeIn(ChatMessage message, Collection<Long> ids) throws Exception;

    /** Deletes the memories (soft) that come from one of the messages: these are taken back, so she does not remember them. */
    int deleteOf(Joi joi, Collection<ChatMessage> messages) throws Exception;

    /**
     * Deletes her memories (soft); an id that isn't one of hers is skipped.
     *
     * @return how many were deleted
     */
    int deleteMemories(Joi joi, Collection<Long> ids) throws Exception;
}
