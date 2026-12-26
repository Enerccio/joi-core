package com.github.enerccio.joi.domain.bodies;

/** An uploaded file that can't be a model's, with the reason to tell the user. */
public class ModelFileException extends IllegalArgumentException {

    public enum Reason {
        /** No kind of file a model comes in. */
        NOT_A_MODEL,
        /** A zip or a Unity package that was read whole and has no model file. */
        NO_MODEL_INSIDE,
        /** A zip or a Unity package that can't be read: cut off (an upload or a download that did not finish) or damaged. */
        UNREADABLE
    }

    private final Reason reason;

    public ModelFileException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
