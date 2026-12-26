package com.github.enerccio.joi;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.collections.MemoryImportance;
import com.github.enerccio.joi.domain.collections.SummaryType;
import com.github.enerccio.joi.domain.conversation.ConversationContext;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.ConversationService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.service.MemoryService;
import com.github.enerccio.joi.domain.service.SummarizerService;
import com.github.enerccio.joi.domain.service.SummaryService;
import com.github.enerccio.joi.domain.settings.FeaturesProvider;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.service.inference.LLMRole;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMRequest;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A character with several conversations: what is said in one stays in it, her memories go by their scope, her days are those of a story. */
@SpringJUnitWebConfig(locations = "classpath:META-INF/spring/conversations-application-config.xml", inheritLocations = false)
@DirtiesContext
@ExtendWith(CoreApplicationTest.JvmWideState.class)
class ConversationsTest extends PlatformTestBase {

    /** The kind of a conversation is the name of who she talks with. */
    static class Several implements ConversationContext {

        @Override
        public String userName(Joi joi, Conversation conversation) {
            return conversation == null ? null : conversation.getKind();
        }

        @Override
        public String profile(Joi joi, Conversation conversation) {
            return conversation == null ? null : "{{user}} is a neighbour called " + conversation.getKind() + ".";
        }

        @Override
        public boolean body(Joi joi, Conversation conversation) {
            return conversation == null;
        }

        @Override
        public String memoryScope(Joi joi, Conversation conversation) {
            return conversation == null ? null : conversation.getKind();
        }

        @Override
        public List<LLMChatMessage> beforeHistory(Joi joi, Conversation conversation) {
            return conversation == null ? List.of() : List.of(LLMChatMessage.of(LLMRole.USER, "[A block of " + conversation.getKind() + "]"));
        }

        @Override
        public Date storyStart(Joi joi) {
            return joi.getCreation();
        }
    }

    static class Keeps implements FeaturesProvider {

        @Override
        public boolean keepsSentMessages() {
            return true;
        }
    }

    @Autowired
    private ChatService chatService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private ConversationService conversationService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private SummaryService summaryService;
    @Autowired
    private SummarizerService summarizerService;
    @Autowired
    private MemoryService memoryService;
    @Autowired
    private JoiWorkspaceService workspaceService;

    private Joi joi;
    private Conversation alex;
    private Conversation sam;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
        alex = conversationService.create(joi, "Alex");
        sam = conversationService.create(joi, "Sam");
    }

    private ChatMessage say(Conversation conversation, String text, String answer) throws Exception {
        llm.enqueue(MockLLMResponse.text(answer));
        return chatService.chat(joi, new TurnInput(text, null, false, false).in(conversation), null).get(30, TimeUnit.SECONDS).message();
    }

    private MockLLMRequest last() {
        return llm.getCompletionRequests().getLast();
    }

    @Test
    void eachHasItsHistoryAndItsCacheSession() throws Exception {
        assertThat(conversationService.findAllOf(joi)).extracting(Conversation::getKind).containsExactly("Alex", "Sam");
        say(alex, "I keep bees", "Bees, really?");
        String first = last().getHeader("X-Session-ID");
        say(sam, "I sail", "Where to?");
        assertThat(last().getPromptText()).contains("I sail").doesNotContain("bees", "Bees");
        assertThat(last().getHeader("X-Session-ID")).isNotBlank().isNotEqualTo(first);
        say(null, "Hello", "Hi");
        assertThat(last().getPromptText()).doesNotContain("bees", "sail", "[A block of");
        say(alex, "Twelve hives", "So many!");
        assertThat(last().getPromptText()).contains("I keep bees", "Bees, really?", "Twelve hives").doesNotContain("sail");
        assertThat(last().getHeader("X-Session-ID")).isEqualTo(first);

        assertThat(chatMessageService.findLatest(joi, alex, 10)).extracting(ChatMessage::getInput).containsExactly("I keep bees", "Twelve hives");
        assertThat(chatMessageService.findLatest(joi, 10)).extracting(ChatMessage::getInput).containsExactly("Hello");
        ChatMessage newest = chatMessageService.findLatest(joi, alex, 1).getFirst();
        assertThat(chatMessageService.findBefore(joi, newest, 10)).extracting(ChatMessage::getInput).containsExactly("I keep bees");
    }

    @Test
    void theApplicationSaysWhoSheTalksWith() throws Exception {
        say(alex, "Hello", "Hello Alex");
        List<MockLLMRequest.Message> messages = last().getMessages();
        assertThat(messages.get(1).content()).isEqualTo("[A block of Alex]");
        assertThat(messages).hasSize(3);
        assertThat(last().getBody().get("tools").toString()).contains("\"remember\"").doesNotContain("set_outfit", "play_animation", "set_stance", "set_expression");
        say(null, "Hello", "Hello");
        assertThat(last().getBody().get("tools").toString()).contains("\"remember\"", "play_animation");
    }

    @Test
    void aSummaryCoversItsOwnConversation() throws Exception {
        say(alex, "I keep bees", "Bees, really?");
        ChatMessage last = say(alex, "Twelve hives", "So many!");
        say(sam, "I sail", "Where to?");
        llm.enqueue(MockLLMResponse.text("Alex keeps bees in twelve hives."));
        summarizerService.summarize(joi, last);
        await(() -> !summaryService.findAllOf(joi, alex).isEmpty());

        assertThat(last().getPromptText()).contains("Alex", "bees", "Day 1").doesNotContain("sail");
        assertThat(summaryService.findAllOf(joi, alex)).hasSize(1);
        assertThat(summaryService.findAllOf(joi, sam)).isEmpty();
        assertThat(summaryService.findAllOf(joi)).isEmpty();
        assertThat(summarizerService.coveredUpTo(joi, alex)).isAfter(summarizerService.coveredUpTo(joi, sam));
        assertThat(summarizerService.prompt(joi, alex, false)).contains("twelve hives", "Day 1");
        assertThat(summarizerService.prompt(joi, sam, false)).isNull();

        say(sam, "To the north", "Brr");
        assertThat(last().getPromptText()).contains("I sail").doesNotContain("hives");
    }

    @Test
    void theDaysOfEveryConversationAreRolledUp() throws Exception {
        for (Conversation conversation : List.of(alex, sam)) {
            Summary part = new Summary();
            part.setJoi(joi);
            part.setConversation(conversation);
            part.setSummaryType(SummaryType.DAY);
            part.setPartial(true);
            Date from = Date.from(AppClock.now().toInstant().minus(Duration.ofDays(3)));
            part.setCoverFrom(from);
            part.setCoverTo(Date.from(from.toInstant().plusSeconds(60)));
            part.setSummary("The part of " + conversation.getKind());
            summaryService.save(part);
        }
        llm.enqueue(MockLLMResponse.text("a day"), MockLLMResponse.text("a day"));
        summarizerService.check(joi);
        await(() -> rolled(alex) && rolled(sam));
    }

    private static void await(Callable<Boolean> what) throws Exception {
        long until = System.currentTimeMillis() + 30_000;
        while (!what.call()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(until);
            Thread.sleep(25);
        }
    }

    private boolean rolled(Conversation conversation) throws Exception {
        return summaryService.findAllOf(joi, conversation).stream().anyMatch(s -> !s.isPartial());
    }

    @Test
    void aMemoryStaysWithWhomItWasMadeUnlessItIsOfNone() throws Exception {
        memoryService.remember(joi, null, "Alex is afraid of dogs", "dog", MemoryImportance.MEDIUM, false, "Alex");
        memoryService.remember(joi, null, "The dog next door is called Rex", "dog", MemoryImportance.MEDIUM);
        say(sam, "I saw a dog", "Which one?");
        assertThat(last().getLastMessage().content()).contains("Rex").doesNotContain("afraid");
        say(alex, "I saw a dog", "Oh no");
        assertThat(last().getLastMessage().content()).contains("Rex", "afraid");
        llm.enqueue(MockLLMResponse.text("").andToolCall("remember", "{\"text\":\"Sam sails\",\"keywords\":\"boat\"}"));
        say(sam, "I have a boat", "Nice");
        assertThat(memoryService.search(joi, "boat", 5, true, "Alex")).isEmpty();
        assertThat(memoryService.search(joi, "boat", 5, true, "Sam")).hasSize(1);
        assertThat(memoryService.search(joi, "boat", 5)).hasSize(1);
    }

    @Test
    void aSentMessageStaysAsItWasSent() throws Exception {
        memoryService.remember(joi, null, "The dog next door is called Rex", "dog", MemoryImportance.MEDIUM);
        say(alex, "I saw a dog", "Which one?");
        List<MockLLMRequest.Message> sent = last().getMessages();
        assertThat(sent.getLast().content()).contains("Rex");
        say(alex, "The big one", "Rex then");
        assertThat(last().getMessages().subList(0, sent.size())).isEqualTo(sent);
    }

    @Test
    void theWatchersOfAConversationHearOnlyIt() throws Exception {
        List<String> heard = new CopyOnWriteArrayList<>();
        var watching = chatService.watch(joi, alex, new ChatService.Feed() {
            @Override
            public void finished(String turn, ChatMessage message) {
                heard.add(message.getInput());
            }

            @Override
            public void logged(ChatMessage message) {
                heard.add(message.getInput());
            }
        });
        try {
            say(sam, "I sail", "Where to?");
            say(null, "Hello", "Hi");
            say(alex, "I keep bees", "Really?");
            chatService.log(joi, "note", "of none");
            chatService.log(joi, alex, "note", "of Alex");
            assertThat(heard).containsExactly("I keep bees", "of Alex");
        } finally {
            watching.unregister();
        }
    }

    @Test
    void aConversationOfAnotherCharacterIsRefused() throws Exception {
        Joi other = joiService.create("Nora");
        other.setChatModel(joi.getChatModel());
        Joi nora = joiService.save(other);
        assertThatThrownBy(() -> chatService.chat(nora, new TurnInput("Hello", null, false, false).in(alex), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void whatIsTakenBackIsForgotten() throws Exception {
        say(alex, "I keep bees", "Bees, really?");
        ChatMessage boat = say(alex, "I bought a boat", "Congratulations!");
        llm.enqueue(MockLLMResponse.text("").andToolCall("remember", "{\"text\":\"The boat is called Rosa\",\"keywords\":\"boat\"}"));
        ChatMessage name = say(alex, "She is called Rosa", "Lovely");
        assertThat(memoryService.findAll(joi)).singleElement().satisfies(memory -> assertThat(memory.getSourceMessage().getId()).isEqualTo(name.getId()));
        say(sam, "I sail", "Where to?");
        llm.enqueue(MockLLMResponse.text("Alex keeps bees and bought a boat."));
        summarizerService.summarize(joi, boat);
        await(() -> !summaryService.findAllOf(joi, alex).isEmpty());
        await(() -> summarizerService.jobs(joi).isEmpty());

        assertThat(summarizerService.takeBack(joi, boat)).extracting(ChatMessage::getInput).containsExactly("I bought a boat", "She is called Rosa");

        assertThat(memoryService.findAll(joi)).isEmpty();
        assertThat(summaryService.findAllOf(joi, alex)).isEmpty();
        say(alex, "Good evening", "Hello again");
        assertThat(last().getPromptText()).contains("I keep bees", "Good evening").doesNotContain("boat", "Rosa");
        assertThat(chatMessageService.findLatest(joi, sam, 5)).hasSize(1);
    }

    @Test
    void filesAreSentAndMadeInAConversationAndGoWithIt() throws Exception {
        java.nio.file.Path source = java.nio.file.Files.writeString(java.nio.file.Files.createTempFile("sent", ".txt"), "Queen lost in hive 7");
        String sent = workspaceService.receive(joi, "Alex", "hives.txt", source).toString();
        java.nio.file.Files.delete(source);
        VirtualFileSystem files = workspaceService.open(joi, "Alex", JoiWorkspaceService.Access.ALL);
        files.writeText(files.parse("/kept.md"), "from before", false);

        llm.enqueue(MockLLMResponse.toolCall("read_file", "{\"path\":\"/inbox/hives.txt\"}"),
                MockLLMResponse.toolCall("write_file", "{\"path\":\"/plan.md\",\"content\":\"New queen\"}").andToolCall("append_file", "{\"path\":\"/kept.md\",\"content\":\"more\"}"),
                MockLLMResponse.text("I wrote you a plan"));
        // words are not needed with a file
        ChatMessage first = chatService.chat(joi, new TurnInput("", null, false, false).in(alex).withFiles(List.of(sent)), null).get(30, TimeUnit.SECONDS).message();
        assertThat(last().getPromptText()).contains("Alex sent you a file", "/inbox/hives.txt", "Queen lost in hive 7");
        assertThat(first.sentFilePaths()).containsExactly("/inbox/hives.txt");
        assertThat(first.madeFilePaths()).containsExactlyInAnyOrder("/plan.md", "/kept.md");
        assertThat(first.ownFilePaths()).containsExactly("/inbox/hives.txt", "/plan.md");
        assertThat(files.readText(files.parse("/plan.md"))).isEqualTo("New queen");

        say(alex, "Thanks", "Any time");
        assertThat(last().getPromptText()).contains("Alex sent you a file");
        // another conversation has neither the message nor the files
        llm.enqueue(MockLLMResponse.toolCall("list_files", "{\"recursive\":true}"), MockLLMResponse.text("Nothing here"));
        chatService.chat(joi, new TurnInput("What files do you have?", null, false, false).in(sam), null).get(30, TimeUnit.SECONDS);
        assertThat(last().getPromptText()).doesNotContain("hives.txt", "plan.md");

        summarizerService.takeBack(joi, first);
        assertThat(files.stat(files.parse("/inbox/hives.txt"))).isNull();
        assertThat(files.stat(files.parse("/plan.md"))).isNull();
        assertThat(files.readText(files.parse("/kept.md"))).startsWith("from before");
    }

    @Test
    void aStoppedReplyKeepsWhatWasShown() throws Exception {
        java.util.concurrent.CountDownLatch shown = new java.util.concurrent.CountDownLatch(1);
        llm.enqueue(MockLLMResponse.split("Once upon a time there was a very long story that never came to its end", 8).chunkDelay(java.time.Duration.ofMillis(150)));
        var turn = chatService.chat(joi, new TurnInput("Tell me a story", null, false, false).in(alex), new ChatService.Listener() {
            @Override
            public void onText(String delta) {
                shown.countDown();
            }
        });
        assertThat(shown.await(20, TimeUnit.SECONDS)).isTrue();
        assertThat(chatService.busy(joi, alex)).isTrue();
        assertThat(chatService.busy(joi, sam)).isFalse();
        assertThatThrownBy(() -> summarizerService.takeBack(joi, new ChatMessage() {{
            setJoi(joi);
            setConversation(alex);
        }})).isInstanceOf(IllegalStateException.class);
        assertThat(chatService.stop(joi, sam)).isZero();
        assertThat(chatService.stop(joi, alex)).isEqualTo(1);

        ChatMessage kept = turn.get(20, TimeUnit.SECONDS).message();
        assertThat(kept.getInput()).isEqualTo("Tell me a story");
        assertThat(kept.getResponse()).startsWith("Once").doesNotContain("its end");
        assertThat(chatMessageService.findLatest(joi, alex, 5)).hasSize(1);
        await(() -> !chatService.busy(joi, alex));
    }

    @Test
    void aReplyStoppedJustAsItEndedIsKept() throws Exception {
        for (int i = 0; i < 10; i++) {
            java.util.concurrent.CountDownLatch shown = new java.util.concurrent.CountDownLatch(1);
            llm.enqueue(MockLLMResponse.text("All of it at once"));
            var turn = chatService.chat(joi, new TurnInput("Say it " + i, null, false, false).in(alex), new ChatService.Listener() {
                @Override
                public void onText(String delta) {
                    shown.countDown();
                }
            });
            assertThat(shown.await(20, TimeUnit.SECONDS)).isTrue();
            chatService.stop(joi, alex);
            assertThat(turn.get(20, TimeUnit.SECONDS).message().getResponse()).isEqualTo("All of it at once");
            assertThat(chatMessageService.findLatest(joi, alex, 50)).hasSize(i + 1);
        }
    }

    @Test
    void aTurnStoppedBeforeItShowedAnythingStoresNothing() throws Exception {
        java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
        llm.enqueue(MockLLMResponse.text("Too late").waitFor(gate));
        var turn = chatService.chat(joi, new TurnInput("Hello", null, false, false).in(alex), null);
        await(() -> !llm.getCompletionRequests().isEmpty());
        chatService.stop(joi, alex);
        assertThatThrownBy(() -> turn.get(20, TimeUnit.SECONDS)).isInstanceOf(java.util.concurrent.CancellationException.class);
        gate.countDown();
        assertThat(chatMessageService.findLatest(joi, alex, 5)).isEmpty();
    }
}
