package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Body;

import java.io.File;

/**
 * Takes photos of a character's body without a page that shows her: a browser without a window draws her on the server, as the
 * viewer of the pages does, with the processor alone. For an application whose character sends pictures of herself; one without the
 * browser or the page it opens (see the implementation) has no camera ({@link #ready}).
 */
public interface BodyCamera {

    /** How much of her is on the photo. */
    enum Framing {
        FACE, HALF, FULL
    }

    /**
     * What is on a photo. She is as she looks now: her outfit and parts of the profile.
     *
     * @param profile    the id of the profile it is for, null for the default one
     * @param pose       the animation she is in the middle of, null for how she stands at rest
     * @param expression one of her body's expressions, null for none
     * @param angle      degrees around her, 0 from where she faces, 180 from behind
     * @param elevation  degrees the camera is above her, below when negative
     */
    record Shot(Body body, String profile, AnimationPack pose, String expression, Framing framing, int angle, int elevation) {
    }

    /** Whether the server can take photos at all. */
    boolean ready();

    /** Whether the body has a model that can be drawn. */
    boolean shows(Body body) throws Exception;

    /**
     * Takes the photo, after any being taken now, and waits for it: some seconds. Not to be called in a transaction.
     *
     * @return a JPEG in the folder for temporary files, the caller's to move or delete
     * @throws IllegalStateException when it could not be taken, with a message for the user
     */
    File take(Shot shot) throws Exception;
}
