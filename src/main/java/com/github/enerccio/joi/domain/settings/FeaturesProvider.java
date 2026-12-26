package com.github.enerccio.joi.domain.settings;

import com.github.enerccio.joi.ui.tabs.CoreTab;

import java.util.Set;

/**
 * Which features of the core the application has. A bean the application on the core registers when it wants something else than Joi: without
 * one, everything is as the defaults here say. The core asks {@link CoreFeatures}. The answers are the same as long as the application runs,
 * since they decide which functions stand at the start of every prompt.
 */
public interface FeaturesProvider {

    /**
     * Whether there is a privacy mode, with models marked private, private messages, memories, descriptions and animations. Without it her
     * function {@code set_privacy_mode} is not offered, no page shows a field of it, and it can't be turned on.
     */
    default boolean privacy() {
        return true;
    }

    /**
     * Whether the user chooses one model only, the chat model, and none for the other roles (deep reasoning, auxiliary, summaries): these have no
     * model of their own then and fall back to it.
     */
    default boolean singleModel() {
        return false;
    }

    /** The core's tabs the application does not show, such as those it has pages of its own for. */
    default Set<CoreTab> hiddenTabs() {
        return Set.of();
    }

    /**
     * Whether a message of the user stays in the later prompts as it was sent, with the state of her body and the memories put after the
     * words. Otherwise they are in the newest message only: the prompt is shorter, but the message changes once it is not the newest, and a
     * model server that cannot go back in its cache reads much of the prompt again.
     */
    default boolean keepsSentMessages() {
        return false;
    }
}
