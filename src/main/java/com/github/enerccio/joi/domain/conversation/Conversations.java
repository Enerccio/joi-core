package com.github.enerccio.joi.domain.conversation;

import com.github.enerccio.joi.domain.templates.ChatTemplateData;
import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.summary.RelativeClock;
import com.github.enerccio.joi.domain.summary.StoryClock;
import com.github.enerccio.joi.domain.summary.SummaryDays;
import com.github.enerccio.joi.domain.templates.JoiTemplateData;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.utils.AppClock;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;

/** What the core asks about a conversation: the application's {@link ConversationContext}, the defaults without one. */
public class Conversations {

    private static final ConversationContext DEFAULTS = new ConversationContext() {
    };

    @Autowired
    private ObjectProvider<ConversationContext> context;
    @Autowired
    private PersonaService personaService;

    private ConversationContext context() {
        return context.getIfAvailable(() -> DEFAULTS);
    }

    /** What she calls the user in the conversation: the application's name for it, else hers, else the user's. */
    public String userName(Joi joi, Conversation conversation) throws Exception {
        String name = context().userName(joi, conversation);
        return StringUtils.isNotBlank(name) ? name.strip() : StringUtils.isNotBlank(joi.getUserName()) ? joi.getUserName().strip() : personaService.userName();
    }

    /** The data with the name behind {@code {{user}}} in the conversation. */
    public <T extends JoiTemplateData> T named(T data, Joi joi, Conversation conversation) throws Exception {
        data.talkingTo(userName(joi, conversation));
        return data;
    }

    /** See {@link ConversationContext#templateData}. */
    public ChatTemplateData templateData(Joi joi, Conversation conversation) throws Exception {
        return context().templateData(joi, conversation);
    }

    /** See {@link ConversationContext#profile}. */
    public String profile(Joi joi, Conversation conversation) throws Exception {
        return StringUtils.defaultIfBlank(context().profile(joi, conversation), null);
    }

    /** See {@link ConversationContext#body}. */
    public boolean body(Joi joi, Conversation conversation) throws Exception {
        return context().body(joi, conversation);
    }

    /** See {@link ConversationContext#seen}. */
    public boolean seen(Joi joi, Conversation conversation) throws Exception {
        return context().seen(joi, conversation);
    }

    /** See {@link ConversationContext#withheld}. */
    public Set<String> withheld(Joi joi, Conversation conversation) throws Exception {
        return context().withheld(joi, conversation);
    }

    /** The functions without those that are {@link ConversationContext#withheld}. */
    public List<FunctionDefinition> offered(Joi joi, Conversation conversation, List<FunctionDefinition> functions) throws Exception {
        Set<String> withheld = withheld(joi, conversation);
        return functions.stream().filter(function -> !withheld.contains(function.getName())).toList();
    }

    /** See {@link ConversationContext#chatModel}. */
    public AI chatModel(Joi joi, Conversation conversation) throws Exception {
        return context().chatModel(joi, conversation);
    }

    /** See {@link ConversationContext#namesSpeakers}. */
    public boolean namesSpeakers(Joi joi, Conversation conversation) throws Exception {
        return context().namesSpeakers(joi, conversation);
    }

    /** See {@link ConversationContext#memoryScope}. */
    public String memoryScope(Joi joi, Conversation conversation) throws Exception {
        return StringUtils.defaultIfBlank(context().memoryScope(joi, conversation), null);
    }

    /** See {@link ConversationContext#beforeHistory}. */
    public List<LLMChatMessage> beforeHistory(Joi joi, Conversation conversation) throws Exception {
        List<LLMChatMessage> messages = context().beforeHistory(joi, conversation);
        return messages == null ? List.of() : messages;
    }

    /** Her days: they begin at her day boundary (hers, the user's, the default) in the server's zone, on the calendar or counted from the start of her story. */
    public SummaryDays days(Joi joi) throws Exception {
        LocalTime boundary = boundary(StringUtils.defaultIfBlank(joi.getDayBoundary(), personaService.getUserSetting().getDayBoundary()));
        ZoneId zone = AppClock.INSTANCE.getZone();
        Date start = context().storyStart(joi);
        StoryClock clock = start == null ? StoryClock.CALENDAR : new RelativeClock(SummaryDays.dateOf(start.toInstant(), boundary, zone));
        return new SummaryDays(boundary, zone, clock);
    }

    private static LocalTime boundary(String text) {
        try {
            return LocalTime.parse(StringUtils.defaultIfBlank(text, JoiDefaults.DAY_BOUNDARY).strip());
        } catch (DateTimeParseException e) {
            return LocalTime.parse(JoiDefaults.DAY_BOUNDARY);
        }
    }
}
