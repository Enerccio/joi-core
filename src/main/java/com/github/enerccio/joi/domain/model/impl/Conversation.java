package com.github.enerccio.joi.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import jakarta.persistence.*;

/**
 * One of several conversations of a character: its messages and summaries are its own, her memories are hers in all of them. A message or a
 * summary with no conversation belongs to her only one, which needs no row: an application that has one conversation for each character never
 * makes any. What a conversation is about (with whom, in which chat) is the application's: an entity of its own that points here, and a
 * {@code ConversationContext} that tells the core what it needs of it.
 */
@Entity
@Table(name = "conversations")
public class Conversation extends ExtendableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "joi_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Joi joi;

    /** What kind of conversation it is, a short name of the application's ({@code private}, {@code group}). */
    @Column(nullable = false, length = 32)
    private String kind;

    public Joi getJoi() {
        return joi;
    }

    public void setJoi(Joi joi) {
        this.joi = joi;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    /** The id, null for the only conversation of a character. */
    public static Long idOf(Conversation conversation) {
        return conversation == null ? null : conversation.getId();
    }
}
