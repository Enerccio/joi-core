package com.github.enerccio.joi.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.github.enerccio.joi.protocol.http.*;
import com.github.enerccio.llm.commons.protocol.auth.AuthInfo;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.protocol.auth.OAuthEndpoints;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The schemas are the source of truth: every record has its schema with the same properties, what the records serialize to (with
 * Gson, as the server does) is valid by the schemas and in the order of the record, and {@code openapi-core.yaml} names only
 * what is there.
 */
class CoreSchemaContractTest {

    private static final String BASE = "https://github.com/Enerccio/joi/protocol/v1/";
    /** The base of the platform's schemas (the login of clients), which some of these refer to. */
    private static final String PLATFORM_BASE = "https://github.com/Enerccio/llm-vaadin-commons/protocol/v1/";
    private static final String FOLDER = "/joi-protocol/";

    private static final List<Class<? extends Record>> RECORDS = List.of(ApiError.class, Audio.class, AudioChunk.class, BodyAnimation.class,
            BodyAnimations.class, BodyColor.class, BodyInfo.class, BodyModel.class, BodyOutfit.class, BodyPart.class, BodyPartState.class, BodyToggle.class,
            ChatEntry.class, ChatHistory.class, ChatReply.class, ChatRequest.class, Done.class, Download.class, ExtensionInfo.class,
            ExtensionList.class, ImageUpload.class, JoiAnimations.class, JoiInfo.class, JoiList.class, JoiSummary.class, Me.class,
            Personality.class, ServerInfo.class, TextDelta.class, UpdateStatus.class, Usage.class, Voice.class);

    /** As the server writes them: nulls included, so that "null" and "missing" are both checked against the schemas. */
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
            builder -> builder.schemaMappers(m -> m.mapPrefix(BASE, "classpath:joi-protocol/schemas/")
                    .mapPrefix(PLATFORM_BASE, "classpath:llm-commons-protocol/schemas/")));

    /** At least one of each record, as a server sends them. */
    private static List<Record> samples() {
        Download joim = new Download("http://h/api/v1/models/m1/joim", "a".repeat(64), 120_000_000, "2026-11-19T12:00:00Z", true);
        BodyToggle band = new BodyToggle("Band", null, false, false);
        BodyPartState bare = new BodyPartState("bare", "bare", true, List.of(band));
        BodyAnimation wave = new BodyAnimation("a1", "Wave", null, true);
        BodyAnimations animations = new BodyAnimations(false, List.of(wave), joim);
        BodyModel model = new BodyModel("m1", "Ryuu", joim);
        BodyPart eyes = new BodyPart("group:eyes", "eyes", "bare", "bare", true, List.of(bare));
        BodyOutfit outfit = new BodyOutfit("o1", "Casual", "A pink hoodie.", true);
        Audio audio = new Audio("audio/mpeg", "SUQz");
        Usage usage = new Usage(812, 64, 900, 4100, 7300);
        ChatEntry entry = new ChatEntry("m0", "2026-11-17T19:00:00Z", "user", "Hi", null, "desk", "Hello.", null, List.of("img0"), true);
        JoiSummary summary = new JoiSummary("2f0c", "Joi", "2026-11-18T19:00:00Z");
        JoiAnimations roles = new JoiAnimations("p1", null, "p2", List.of("p3", "p4"), List.of());
        Personality warm = new Personality("warm", "Warm");
        Voice voice = new Voice("Higgs", "C", "low and warm");
        ExtensionInfo extension = new ExtensionInfo("old.jar", "old", null, null, "INSTALLED", true, false, null, null);
        return List.of(joim, band, bare, wave, animations, model, eyes, new BodyPart("t1", "halo", null, null, false, null), outfit,
                new BodyInfo("b1", "Street", model, null, List.of(eyes), List.of(band), "Silver hair.", animations, List.of(outfit)),
                new BodyInfo("b1", "Street", model, null, List.of(), List.of(), null, animations, List.of(),
                        List.of(new BodyColor("Hair", 120, 0.5, 1, "#ff8800", 0), new BodyColor("Eyes", 0, 1, 1, null, -90))),
                new BodyColor("Hair", 0, 1, 1.5, null, 0),
                new BodyInfo("b1", null, null, null, List.of(), null, null, new BodyAnimations(true, List.of(), null)),
                audio, usage, new ChatReply("m1", "Hello.", null, "cheerful", "Gemma", audio, null, usage),
                new ChatReply("m1", "Hello.", "hm", null, null, null, "The speech server is down", usage),
                new TextDelta("Hel"), new AudioChunk(0, "Hello.", "audio/wav", "UklG"), new Done("m1", null), new ApiError("not_found", "No such assistant"),
                new ChatRequest("Hi!", null, null, null, null), new ChatRequest("", false, true, true, "kitchen", List.of("img1")),
                entry, new ChatHistory(List.of(entry), true), new ImageUpload("i1", "image/jpeg", 183_000, 1568, 1176),
                summary, new JoiSummary("88aa", "Kairo", null), new JoiList(List.of(summary)), warm, voice, roles,
                new JoiInfo("2f0c", "Joi", "Peter", warm, null, "Hey Joi", null, "Gemma", voice, roles, true),
                new JoiInfo("2f0c", "Joi", "Peter", null, "cheerful", "Hey Joi", null, null, null, null),
                new Me("peter", "Peter", AuthMethod.TOKEN, List.of("READ", "WRITE")),
                new ServerInfo(CoreProtocol.VERSION, "joi-server", "0.1.0", new AuthInfo(List.of(AuthMethod.OAUTH),
                        new OAuthEndpoints("http://h/oauth/device_authorization", "http://h/oauth/token", "http://h/?device="))),
                extension, new ExtensionList(List.of(extension)),
                new UpdateStatus(true, false, false, true, true, "1.0.0", "abc", "master", "origin/master", "def", false,
                        "2026-11-27T10:00:00Z", null, null));
    }

    @Test
    void everyRecordHasItsSchemaWithTheSameProperties() throws IOException {
        for (Class<? extends Record> type : RECORDS) {
            JsonObject schema = read(type.getSimpleName());
            assertThat(schema.get("title").getAsString()).isEqualTo(type.getSimpleName());
            assertThat(schema.get("$id").getAsString()).isEqualTo(BASE + type.getSimpleName() + ".schema.json");
            Set<String> properties = schema.getAsJsonObject("properties").keySet();
            assertThat(properties).as(type.getSimpleName()).containsExactlyInAnyOrderElementsOf(names(type));
            schema.getAsJsonArray("required").forEach(r -> assertThat(properties).as(type.getSimpleName()).contains(r.getAsString()));
        }
    }

    @Test
    void samplesAreValidAndInTheOrderOfTheRecord() {
        for (Record sample : samples()) {
            String json = GSON.toJson(sample);
            assertThat(errors(sample.getClass(), json)).as(sample.toString()).isEmpty();
            assertThat(JsonParser.parseString(json).getAsJsonObject().keySet()).as(json).containsExactlyElementsOf(names(sample.getClass()));
        }
        assertThat(samples().stream().map(Object::getClass).distinct()).containsExactlyInAnyOrderElementsOf(RECORDS);
    }

    @Test
    void invalidMessagesAreCaught() {
        assertThat(errors(ChatRequest.class, "{\"text\": \"\", \"images\": [3]}")).isNotEmpty();
        assertThat(errors(ChatRequest.class, "{\"speak\": true}")).isNotEmpty();
        assertThat(errors(ServerInfo.class, "{\"protocol\": \"one\", \"server\": \"s\", \"version\": \"v\", \"auth\": {\"methods\": [\"magic\"]}}"))
                .isNotEmpty();
    }

    @Test
    void theStreamEventsHaveTheirSchemas() {
        for (StreamEvent event : StreamEvent.values()) {
            assertThat(RECORDS).contains(event.dataClass());
            assertThat(StreamEvent.of(event.eventName())).isEqualTo(event);
        }
    }

    /** The document parses, says this version, and each of its references names a file of the class path or a part of itself. */
    @Test
    void theOpenApiNamesWhatIsThere() throws IOException {
        JsonNode document;
        try (InputStream in = getClass().getResourceAsStream(FOLDER + "openapi-core.yaml")) {
            document = new YAMLMapper().readTree(in);
        }
        assertThat(document.at("/info/version").asText()).isEqualTo(CoreProtocol.VERSION);
        assertThat(document.path("paths").has(CoreProtocol.API)).isTrue();
        List<String> references = document.findValuesAsText("$ref");
        assertThat(references).isNotEmpty();
        for (String reference : references) {
            if (reference.startsWith("#")) {
                assertThat(document.at(URLDecoder.decode(reference.substring(1), StandardCharsets.UTF_8)).isMissingNode()).as(reference).isFalse();
            } else {
                String file = reference.startsWith("../") ? reference.substring(2) : FOLDER + reference;
                assertThat(getClass().getResource(file)).as(reference).isNotNull();
            }
        }
    }

    private Set<ValidationMessage> errors(Class<?> type, String json) {
        return factory.getSchema(SchemaLocation.of(BASE + type.getSimpleName() + ".schema.json")).validate(json, InputFormat.JSON);
    }

    /** The JSON names of a record's components, in order. */
    private static List<String> names(Class<?> type) {
        return Arrays.stream(type.getRecordComponents()).map(component -> {
            SerializedName name = component.getAccessor().getAnnotation(SerializedName.class);
            return name != null ? name.value() : component.getName();
        }).toList();
    }

    private JsonObject read(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream(FOLDER + "schemas/" + name + ".schema.json")) {
            assertThat(in).as(name).isNotNull();
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
