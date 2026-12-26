package com.github.enerccio.joi.domain.components;

import com.github.enerccio.joi.domain.components.WrittenCalls.Filter;
import com.github.enerccio.joi.domain.components.WrittenCalls.Read;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMToolCall;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls in the notation of Gemma 4 among the words of a reply. */
class WrittenCallsTest {

    private static FunctionDefinition function(String name, String... arguments) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        for (String argument : arguments) {
            properties.putObject(argument).put("type", "string");
        }
        return FunctionDefinition.dynamic(name, "", schema, (continuation, _) -> continuation.complete("OK"));
    }

    private static final FunctionSet FUNCTIONS = FunctionSet.bind(List.of(function("pass_to", "name"), function("stay_silent"), function("write_file", "path", "content"),
            function("wave")), new Object());

    private static Read read(String text) {
        return WrittenCalls.read(text, FUNCTIONS);
    }

    @Test
    void aCallCanBeALineOfItsOwn() {
        Read read = read("*looks up*\n\nAsk her, she knows.\n\npass_to: \"Mira\"");
        assertThat(read.text()).isEqualTo("*looks up*\n\nAsk her, she knows.");
        assertThat(read.calls()).singleElement().satisfies(call -> assertThat(call.getArguments()).isEqualTo("{\"name\":\"Mira\"}"));
        assertThat(read("stay_silent").calls()).hasSize(1);
        assertThat(read("`stay_silent`").text()).isEmpty();
        for (String text : new String[]{"I would pass_to: Mira", "wave", "some_thing: else", "write_file: a.txt", "stay_silent: now"}) {
            assertThat(read(text).calls()).as(text).isEmpty();
        }
    }

    @Test
    void aCallIsTakenOutOfTheWords() {
        Read read = read("Ask her.\n\n<call:pass_to{name:<|\"|>Mira \"the {tall}\"<|\"|>,times:2} />");
        assertThat(read.text()).isEqualTo("Ask her.");
        assertThat(read.calls()).singleElement().satisfies(call -> {
            assertThat(call.getName()).isEqualTo("pass_to");
            assertThat(call.getArguments()).isEqualTo("{\"name\":\"Mira \\\"the {tall}\\\"\",\"times\":2}");
        });
        assertThat(read("<call:stay_silent{} />").text()).isEmpty();
        assertThat(read("<|tool_call>call:stay_silent{}<tool_call|>").calls()).hasSize(1);
        assertThat(read("Hm.<|tool_call>call:stay_silent{}<tool_call|> <call:pass_to{\"name\":\"Bram\"}>").calls()).extracting(LLMToolCall::getName).containsExactly("stay_silent", "pass_to");
    }

    @Test
    void aCallCanBeATag() {
        Read read = read("Bye.\n\n<write_file path=\"a.txt\" content='He said \"no\"' />");
        assertThat(read.text()).isEqualTo("Bye.");
        assertThat(read.calls()).singleElement().satisfies(call -> assertThat(call.getArguments()).isEqualTo("{\"path\":\"a.txt\",\"content\":\"He said \\\"no\\\"\"}"));
        assertThat(read("<stay_silent></stay_silent>").calls()).hasSize(1);
        assertThat(read("<wave/> <some_tag a=\"b\">").calls()).isEmpty();
        assertThat(new Filter(FUNCTIONS).pass("Bye. <stay_silent />")).isEqualTo("Bye. ");
    }

    @Test
    void whatIsNoCallStays() {
        for (String text : new String[]{"I <3 you", "<call:unknown{} />", "<call:pass_to{name:", "call:pass_to{}", "<call:pass_to>", ""}) {
            assertThat(read(text).text()).isEqualTo(text);
            assertThat(read(text).calls()).isEmpty();
        }
        assertThat(read(null).text()).isNull();
    }

    @Test
    void theWordsComeThroughAndACallIsHeld() {
        Filter filter = new Filter(FUNCTIONS);
        assertThat(filter.pass("I <3 ")).isEqualTo("I <3 ");
        assertThat(filter.pass("you <")).isEqualTo("you ");
        assertThat(filter.pass("b>so</b> <ca")).isEqualTo("<b>so</b> ");
        assertThat(filter.pass("ll:pass_to{} />")).isEmpty();
        assertThat(filter.rest()).isEqualTo("<call:pass_to{} />");

        Filter lines = new Filter(FUNCTIONS);
        assertThat(lines.pass("stay")).isEmpty();
        assertThat(lines.pass(" here, stay_silent\npass")).isEqualTo("stay here, stay_silent\n");
        assertThat(lines.pass("_to: Mira")).isEmpty();
        assertThat(lines.rest()).isEqualTo("pass_to: Mira");
    }
}
