package com.github.enerccio.joi.domain.persona;

import com.github.enerccio.joi.domain.model.impl.Joi;

import java.util.Map;

/**
 * What the application says of the roll of a mood. A bean it registers when it wants something else than the defaults here: one roll a day, by the
 * weights of the moods. Asked at the beginning of every turn, in the request scope of her user.
 */
public interface MoodRules {

    /** Whether her mood is rolled anew for the turn that begins, although she has one of today. */
    default boolean rollsAgain(Joi joi) throws Exception {
        return false;
    }

    /**
     * The weights of a roll now, by the key of the mood; a mood that is not in it is not rolled. Null for those of the moods, which also count when none
     * of these can be rolled.
     */
    default Map<String, Integer> weights(Joi joi) throws Exception {
        return null;
    }
}
