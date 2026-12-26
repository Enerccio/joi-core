package com.github.enerccio.joi.domain.chat.turn;

/** How a turn ended. */
public enum TurnOutcome {
    /** Stored (the speech may still have failed: see {@link TurnProperties#SPEECH_ERROR}). */
    COMPLETED,
    /** Stopped: by the caller, a listener or the time limit of the model. Stored only when the user stopped it and she had shown something ({@code ChatService.stop}). */
    STOPPED,
    /** Failed before it was stored. */
    FAILED
}
