package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.repository.ConversationRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;

import java.util.List;

/** The conversations of the characters that have several, see {@link Conversation}. */
public interface ConversationService extends ExtendableService<Conversation, ConversationRepository> {

    /** A new conversation of the character. */
    Conversation create(Joi joi, String kind) throws Exception;

    /** The conversations of the character, the oldest first; the one without a row is not among them. */
    List<Conversation> findAllOf(Joi joi) throws Exception;
}
