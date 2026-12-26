package com.github.enerccio.joi.domain.components;

import com.github.enerccio.llm.commons.domain.service.inference.LLMToolCall;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Calls that Gemma 4 wrote in its own notation where the model server did not recognise them, mostly after the words of a reply:
 * {@code <call:pass_to{name:<|"|>Mira<|"|>} />}, or, when it does not think, as a line of their own, {@code pass_to: Mira}, or a
 * tag, {@code <pass_to name="Mira" />}. They are taken out of the
 * words and made as the calls they were meant to be. Only a call of a function she was offered counts, as a line or a tag only one with an
 * underscore in its name, which nobody says; anything else stays in the words. A call written as code is another thing, see {@link CallTextGuard}.
 */
public final class WrittenCalls {

    private static final Gson GSON = new Gson();
    private static final String QUOTE = "<|\"|>";
    /** What opens a call, before the name. */
    private static final Pattern START = Pattern.compile("(?:<\\|?tool_call\\|?>\\s*(?:call:)?|<\\|?call:)([A-Za-z_][A-Za-z0-9_.]*)\\s*(?=\\{)");
    /** The marks a call closes with. */
    private static final Pattern END = Pattern.compile("^\\s*(?:/?>|<\\|?/?tool_call\\|?>|</call>)*");
    private static final Pattern LINE = Pattern.compile("[\\s*`]*([A-Za-z]+_[A-Za-z0-9_]+)(?:\\s*:\\s*(.*?))?[\\s*`]*");
    private static final Pattern TAG = Pattern.compile("<([A-Za-z]+_[A-Za-z0-9_]+)((?:\\s+[A-Za-z_]\\w*\\s*=\\s*(?:\"[^\"]*\"|'[^']*'))*)\\s*/?>(?:\\s*</\\1>)?");
    private static final Pattern ATTRIBUTE = Pattern.compile("([A-Za-z_]\\w*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    /** Words that may open a call are held back from here. */
    private static final List<String> MARKS = List.of("<call:", "<|call:", "<tool_call", "<|tool_call");

    /** What a round said without the calls in it, and the calls. */
    public record Read(String text, List<LLMToolCall> calls) {
    }

    private WrittenCalls() {
    }

    /** @param functions what the model was offered */
    public static Read read(String text, FunctionSet functions) {
        List<LLMToolCall> calls = new ArrayList<>();
        if (StringUtils.isBlank(text)) {
            return new Read(text, calls);
        }
        String words = marked(text, functions, calls);
        words = lines(tags(words, functions, calls), functions, calls);
        return new Read(calls.isEmpty() ? text : words.strip(), calls);
    }

    private static LLMToolCall call(String name, String arguments, List<LLMToolCall> calls) {
        LLMToolCall call = new LLMToolCall();
        call.setId("written-" + System.nanoTime() + "-" + calls.size());
        call.setName(name);
        call.setArguments(arguments);
        return call;
    }

    /** The ones written as a tag, the arguments as its attributes. */
    private static String tags(String text, FunctionSet functions, List<LLMToolCall> calls) {
        return TAG.matcher(text).replaceAll(tag -> {
            if (!functions.contains(tag.group(1))) {
                return Matcher.quoteReplacement(tag.group());
            }
            JsonObject arguments = new JsonObject();
            ATTRIBUTE.matcher(tag.group(2)).results().forEach(one -> arguments.addProperty(one.group(1), one.group(2) != null ? one.group(2) : one.group(3)));
            calls.add(call(tag.group(1), arguments.toString(), calls));
            return "";
        });
    }

    /** The ones on a line of their own: the name, and after a colon the only argument the function has. */
    private static String lines(String text, FunctionSet functions, List<LLMToolCall> calls) {
        List<String> words = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            Matcher matcher = LINE.matcher(line);
            FunctionDefinition function = !matcher.matches() ? null
                    : functions.getDefinitions().stream().filter(one -> one.getName().equals(matcher.group(1))).findFirst().orElse(null);
            String value = function == null ? null : StringUtils.trimToNull(matcher.group(2));
            JsonNode properties = function == null || function.getParametersSchema() == null ? null : function.getParametersSchema().get("properties");
            if (function == null || value != null && (properties == null || properties.size() != 1)) {
                words.add(line);
                continue;
            }
            JsonObject arguments = new JsonObject();
            if (value != null) {
                arguments.addProperty(properties.fieldNames().next(), StringUtils.strip(value, "\"'"));
            }
            calls.add(call(function.getName(), arguments.toString(), calls));
        }
        return String.join("\n", words);
    }

    private static String marked(String text, FunctionSet functions, List<LLMToolCall> calls) {
        StringBuilder words = new StringBuilder();
        Matcher start = START.matcher(text);
        int at = 0;
        while (start.find(at)) {
            int close = functions.contains(start.group(1)) ? close(text, start.end()) : -1;
            String arguments = close < 0 ? null : json(text.substring(start.end(), close));
            if (arguments == null) {
                words.append(text, at, start.end());
                at = start.end();
                continue;
            }
            calls.add(call(start.group(1), arguments, calls));
            words.append(text, at, start.start());
            Matcher end = END.matcher(text.substring(close));
            at = close + (end.find() ? end.end() : 0);
        }
        return words.append(text.substring(at)).toString();
    }

    /** Where the arguments that open at the index are over, after their bracket; -1 when they are not. */
    private static int close(String text, int open) {
        int depth = 0;
        String quote = null;
        for (int i = open; i < text.length(); i++) {
            if (quote != null) {
                if (text.startsWith(quote, i) && (quote.length() > 1 || text.charAt(i - 1) != '\\')) {
                    i += quote.length() - 1;
                    quote = null;
                }
            } else if (text.startsWith(QUOTE, i)) {
                quote = QUOTE;
                i += QUOTE.length() - 1;
            } else if (text.charAt(i) == '"') {
                quote = "\"";
            } else if (text.charAt(i) == '{') {
                depth++;
            } else if (text.charAt(i) == '}' && --depth == 0) {
                return i + 1;
            }
        }
        return -1;
    }

    /** The arguments as JSON, null when they can't be read. */
    private static String json(String arguments) {
        String[] parts = arguments.split(Pattern.quote(QUOTE), -1);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            text.append(i % 2 == 0 ? parts[i] : GSON.toJson(parts[i]));
        }
        // the names have no quotes, which a lenient reader takes
        JsonReader reader = new JsonReader(new StringReader(text.toString()));
        reader.setLenient(true);
        try {
            JsonElement read = GSON.fromJson(reader, JsonElement.class);
            return read != null && read.isJsonObject() && reader.peek() == JsonToken.END_DOCUMENT ? read.toString() : null;
        } catch (JsonParseException | IOException e) {
            return null;
        }
    }

    /** Lets the words of a round through as they come, and holds back what may be a call, from its first mark to the end of the round. */
    public static final class Filter {

        private final StringBuilder held = new StringBuilder();
        private final List<String> names;
        private final List<String> tags;
        /** Whether what is held begins a line. */
        private boolean lineStart = true;

        public Filter(FunctionSet functions) {
            names = functions.getDefinitions().stream().map(FunctionDefinition::getName).filter(name -> name.contains("_")).toList();
            tags = names.stream().map(name -> "<" + name).toList();
        }

        /** @return what can be shown now, may be empty */
        public synchronized String pass(String chunk) {
            held.append(chunk);
            for (int i = 0; i < held.length(); i++) {
                boolean begins = i == 0 ? lineStart : held.charAt(i - 1) == '\n';
                boolean marked = held.charAt(i) == '<';
                if (begins || marked) {
                    String rest = held.substring(i);
                    if (marked && (opens(MARKS, rest) || opens(tags, rest)) || begins && opens(names, rest)) {
                        return take(i);
                    }
                }
            }
            return take(held.length());
        }

        /** What was held back, when the round is over. */
        public synchronized String rest() {
            return take(held.length());
        }

        private static boolean opens(List<String> known, String rest) {
            return known.stream().anyMatch(one -> one.startsWith(rest) || rest.startsWith(one));
        }

        private String take(int length) {
            String text = held.substring(0, length);
            if (length > 0) {
                lineStart = text.endsWith("\n");
            }
            held.delete(0, length);
            return text;
        }
    }
}
