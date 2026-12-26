package com.github.enerccio.joi.domain.repository;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;

import java.util.List;

/** The conversations of the characters that have several. */
public interface ConversationRepository extends ExtendableRepository<Conversation> {

    /** The conversations of the character, the oldest first; none for one that has only the conversation without a row. */
    List<Conversation> findAllOf(Joi joi) throws Exception;
}
