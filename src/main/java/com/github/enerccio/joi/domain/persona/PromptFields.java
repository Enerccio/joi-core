package com.github.enerccio.joi.domain.persona;

import com.github.enerccio.llm.commons.domain.templates.TemplateData;
import com.github.enerccio.joi.domain.conversation.ConversationContext;
import com.github.enerccio.joi.domain.settings.CoreFeatures;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Every prompt template of the application: the core's ({@link JoiPromptField}) and those of each {@link PromptFieldContributor}. */
public class PromptFields implements SmartInitializingSingleton {

    private static final Set<PromptField> PRIVACY = Set.of(JoiPromptField.PRIVACY_PROMPT, JoiPromptField.PRIVACY_ENTERED, JoiPromptField.PRIVACY_LEFT);

    @Autowired
    private ObjectProvider<PromptFieldContributor> contributors;

    @Autowired
    private CoreFeatures features;

    @Autowired
    private ObjectProvider<ConversationContext> context;

    /** Two with one number would change places from start to start, two with one name write over each other: the server does not start with them. */
    @Override
    public void afterSingletonsInstantiated() {
        Map<Object, PromptField> taken = new HashMap<>();
        for (PromptField field : declared().toList()) {
            for (Object key : List.of(field.order(), field.templateName())) {
                PromptField other = taken.putIfAbsent(key, field);
                if (other != null) {
                    throw new IllegalStateException("Two prompt templates have the order or name " + key + ": " + other + " and " + field);
                }
            }
        }
    }

    /** All the application uses, by {@link PromptField#order()}: those of privacy mode only when it has one. */
    public List<PromptField> all() {
        return declared().filter(field -> features.privacy() || !PRIVACY.contains(field)).sorted(Comparator.comparingInt(PromptField::order)).toList();
    }

    /** The data of the field's template: its variables, for the master template with those the application adds ({@link ConversationContext#templateDataClass}). */
    public Class<? extends TemplateData> dataClass(PromptField field) {
        ConversationContext conversation = field == JoiPromptField.MASTER_TEMPLATE ? context.getIfAvailable() : null;
        return conversation == null ? field.dataClass() : conversation.templateDataClass();
    }

    private Stream<PromptField> declared() {
        return Stream.concat(Arrays.stream(JoiPromptField.values()), contributors.stream().flatMap(bean -> bean.promptFields().stream()));
    }
}
