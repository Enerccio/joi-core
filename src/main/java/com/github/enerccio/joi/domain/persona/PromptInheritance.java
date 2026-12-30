package com.github.enerccio.joi.domain.persona;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.loc.LocalizationKey;

/**
 * More links in the chain of a prompt template, between the character's own text and the user setting: such as the groups a character is in. A bean of
 * this type of the application; without one the chain is the character, the user setting, the built-in default.
 */
public interface PromptInheritance {

    /**
     * What the links between the character and the user setting set for the template, the nearest one that sets it.
     *
     * @param joi a stored character
     * @return null or blank when none sets it: the user setting is asked next
     */
    String inherited(Joi joi, PromptField field) throws Exception;

    /** What the Templates tab of a character says about an empty template. */
    LocalizationKey hint();
}
