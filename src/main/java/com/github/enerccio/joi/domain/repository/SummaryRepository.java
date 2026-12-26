package com.github.enerccio.joi.domain.repository;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;

import java.util.Date;
import java.util.List;

/** The summaries of times of the conversation. */
public interface SummaryRepository extends ExtendableRepository<Summary> {

    /** The summaries whose time overlaps {@code [from, to)}, by start; a conversation of null is the only one of the character. */
    List<Summary> findOverlapping(Joi joi, Conversation conversation, Date from, Date to) throws Exception;
}
