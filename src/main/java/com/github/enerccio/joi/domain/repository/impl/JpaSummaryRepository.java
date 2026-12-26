package com.github.enerccio.joi.domain.repository.impl;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.joi.domain.repository.SummaryRepository;
import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;

import jakarta.persistence.TypedQuery;

import java.util.Date;
import java.util.List;

public class JpaSummaryRepository extends JpaExtendableRepository<Summary> implements SummaryRepository {

    @Override
    protected Class<Summary> getEntityClass() {
        return Summary.class;
    }

    @Override
    public List<Summary> findOverlapping(Joi joi, Conversation conversation, Date from, Date to) throws Exception {
        return with(entityManager.createQuery("SELECT s FROM Summary s WHERE s.deleted = false AND s.joi = :joi" + in(conversation) + " AND s.coverTo > :from AND s.coverFrom < :to ORDER BY s.coverFrom ASC, s.id ASC", Summary.class), conversation)
                .setParameter("joi", joi).setParameter("from", from).setParameter("to", to).getResultList();
    }

    /** The condition on the conversation: the one given, or the only one of the character. */
    private static String in(Conversation conversation) {
        return conversation == null ? " AND s.conversation IS NULL" : " AND s.conversation = :conversation";
    }

    private static <T> TypedQuery<T> with(TypedQuery<T> query, Conversation conversation) {
        return conversation == null ? query : query.setParameter("conversation", conversation);
    }
}
