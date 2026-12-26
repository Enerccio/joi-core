package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.repository.ConversationRepository;
import com.github.enerccio.joi.domain.service.ConversationService;
import com.github.enerccio.llm.commons.domain.service.impl.ExtendableServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;

import java.util.List;

public class ConversationServiceImpl extends ExtendableServiceImpl<Conversation, ConversationRepository> implements ConversationService {

    @Override
    @CommonTx
    public Conversation create(Joi joi, String kind) throws Exception {
        Conversation conversation = new Conversation();
        conversation.setJoi(joi);
        conversation.setKind(kind);
        return save(conversation);
    }

    @Override
    @CommonTxReadOnly
    public List<Conversation> findAllOf(Joi joi) throws Exception {
        return getRepository().findAllOf(joi);
    }
}
