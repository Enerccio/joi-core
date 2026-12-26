package com.github.enerccio.joi.domain.repository.impl;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.repository.ConversationRepository;
import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;

import java.util.List;

public class JpaConversationRepository extends JpaExtendableRepository<Conversation> implements ConversationRepository {

    @Override
    protected Class<Conversation> getEntityClass() {
        return Conversation.class;
    }

    @Override
    public List<Conversation> findAllOf(Joi joi) throws Exception {
        return entityManager.createQuery("SELECT c FROM Conversation c WHERE c.deleted = false AND c.joi = :joi ORDER BY c.id ASC", Conversation.class)
                .setParameter("joi", joi).getResultList();
    }
}
