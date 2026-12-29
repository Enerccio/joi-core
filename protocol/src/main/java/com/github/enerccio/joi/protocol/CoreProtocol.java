package com.github.enerccio.joi.protocol;

/**
 * The version and the paths of the core's API. The JSON Schemas and {@code openapi-core.yaml} in {@code joi-protocol/} (in this
 * JAR) are the source of truth; the records of {@link com.github.enerccio.joi.protocol.http} follow them (checked by a test).
 * The login of clients (the OAuth device login, the local token, the pairing link) is the platform's:
 * {@link com.github.enerccio.llm.commons.protocol.auth.AuthProtocol} and the records of its package (the JAR
 * {@code llm-vaadin-commons-protocol}).
 * <p>
 * Versioning: {@code major.minor}. A minor version only adds fields, calls and events; clients ignore what they do not
 * know. A new major version gets a new path ({@code /api/v2}). An application that adds calls or messages of its own has one
 * version with the core, this one, since {@code GET} of {@link #API} names one: what it adds raises it too.
 */
public final class CoreProtocol {

    /** The version of the API. */
    public static final String VERSION = "1.24";

    /** The calls of the API; {@code GET} of it is the {@link com.github.enerccio.joi.protocol.http.ServerInfo} and needs no auth. */
    public static final String API = "/api/v1";

    /** The media type of a streamed chat (server-sent events). */
    public static final String EVENT_STREAM = "text/event-stream";

    /** The longest she holds an expression on her face, in seconds. */
    public static final double MAX_EXPRESSION_SECONDS = 60;

    private CoreProtocol() {
    }
}
