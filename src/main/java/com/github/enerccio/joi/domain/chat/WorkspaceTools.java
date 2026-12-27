package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.chat.turn.CoreToolOrder;
import com.github.enerccio.joi.domain.chat.turn.TurnController;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.chat.turn.TurnProperties;
import com.github.enerccio.joi.domain.chat.turn.TurnToolProvider;
import com.github.enerccio.joi.domain.conversation.Conversations;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Conversation;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.ChatImageService;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService.Access;
import com.github.enerccio.joi.domain.summary.StoryClock;
import com.github.enerccio.joi.domain.summary.SummaryDays;
import com.github.enerccio.joi.domain.summary.SummaryText;
import com.github.enerccio.llm.commons.domain.service.agent.ShownImages;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.function.FunctionContinuation;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.file.Files;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Her files: her own workspace ({@link JoiWorkspaceService}), a folder of files she keeps between her turns, one for each scope of her
 * conversations. The platform's file functions (list, read, write, append, replace, grep, move, copy, unzip, merge, delete; paths are virtual,
 * {@code /notes/plot.md}) work on it, and the application adds its own ({@link WorkspaceFunctions}). All of it is offered in every turn, with or
 * without a file: the model renders the functions before the history, so one that comes and goes makes the server's cache of the prompt start over.
 * <p>
 * The files she writes in a turn are noted ({@link MadeFiles}) and stored with its message, which shows them to the user.
 */
public class WorkspaceTools implements TurnToolProvider {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceTools.class);

    public static final String LIST_IMAGES = "list_chat_images";
    public static final String SAVE_IMAGE = "save_chat_image";
    /** The function of the platform that shows her an image of her workspace; offered when her chat model sees images. */
    public static final String VIEW_IMAGE = "view_image";
    /** The file functions that look and change nothing (see {@link ToolEffects}). */
    public static final Set<String> READ_ONLY = Set.of("list_files", "read_file", "grep_files", LIST_IMAGES, VIEW_IMAGE);

    /** The property of the turn with the images she asked to look at in this round ({@link ShownImages}); there when her chat model sees images. */
    private static final String SHOWN_IMAGES = "joi.shownImages";

    /** The property of the turn with her workspace as the turn sees it ({@link VirtualFileSystem}). */
    private static final String FILES = "joi.files";

    /** How many of the latest messages are searched for images, and how many images are listed to her. */
    private static final int SEARCHED_MESSAGES = 200;
    private static final int LISTED_IMAGES = 12;

    @Autowired
    private JoiWorkspaceService workspaceService;
    @Autowired
    private ChatImageService chatImageService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private Conversations conversations;
    @Autowired
    private ObjectProvider<WorkspaceFunctions> added;

    private final ObjectMapper jackson = new ObjectMapper();

    @Override
    public int order() {
        return CoreToolOrder.WORKSPACE;
    }

    @Override
    public void collect(TurnControllerEvent event) throws Exception {
        Joi joi = event.getJoi();
        List<String> now = event.getInput() == null ? List.of() : event.getInput().images();
        // only a private turn sees her private files (outside one her reply is public); in it what she writes is private
        Access access = Access.of(event.getAi(), Boolean.TRUE.equals(event.getProperties().get(TurnProperties.PRIVATE)));
        Conversation conversation = event.getInput() == null ? null : event.getInput().conversation();
        VirtualFileSystem opened = workspaceService.open(joi, conversations.memoryScope(joi, conversation), access);
        MadeFiles made = new MadeFiles(opened);
        event.getProperties().put(TurnProperties.FILES_MADE, made);
        VirtualFileSystem files = opened.listening(made);
        event.getProperties().put(FILES, files);
        List<FunctionDefinition> more = new ArrayList<>();
        for (WorkspaceFunctions source : added.orderedStream().toList()) {
            more.addAll(source.functions(joi, access));
        }
        more.add(listImages(joi, conversation, access, now));
        more.add(saveImage(joi, conversation, files, access, now));
        FunctionSet functions = event.getFunctions().and(workspaceService.fileTools(files, conversations.withheld(joi, conversation)))
                .and(FunctionSet.bind(conversations.offered(joi, conversation, more), this));
        if (event.getAi() != null && event.getAi().isMultimodal() && !conversations.withheld(joi, conversation).contains(VIEW_IMAGE)) {
            // a model that does not see images is not offered the function, the model is known: the pictures come in a message after
            // the results of the round (afterRound)
            ShownImages shown = new ShownImages();
            event.getProperties().put(SHOWN_IMAGES, shown);
            functions = functions.and(workspaceService.imageTools(files, shown));
        }
        event.setFunctions(functions);
    }

    @Override
    public boolean readOnly(String function) {
        return READ_ONLY.contains(function);
    }

    /** The pictures she asked for with {@code view_image}: a tool result is text only, so they come in a message of their own. */
    @Override
    public LLMChatMessage afterRound(TurnController controller) throws Exception {
        return controller.getProperties().get(SHOWN_IMAGES) instanceof ShownImages shown
                && controller.getProperties().get(FILES) instanceof VirtualFileSystem files ? workspaceService.shownImages(files, shown) : null;
    }

    /**
     * An image the user sent: the words with it, when (null: with the message being answered), and what was written about it for a
     * model that does not see.
     */
    public record SentImage(String uuid, Date sentAt, String words, String note) {
    }

    private FunctionDefinition listImages(Joi joi, Conversation conversation, Access access, List<String> now) {
        ObjectNode schema = jackson.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties");
        return FunctionDefinition.dynamic(LIST_IMAGES, "Lists the images the user sent you in the chat, the newest first, each with a number, when "
                + "it was sent and the words it came with. Use it to find an image they sent earlier; save_chat_image puts one of them in your "
                + "workspace.", schema, (continuation, arguments) -> {
            try {
                List<SentImage> images = sentImages(joi, conversation, access, now);
                SummaryDays days = conversations.days(joi);
                SummaryText words = days.clock() == StoryClock.CALENDAR ? null : new SummaryText(days);
                if (images.isEmpty()) {
                    continuation.complete("The user has sent you no images.");
                    return;
                }
                StringBuilder text = new StringBuilder("The images the user sent you, newest first:");
                for (int i = 0; i < images.size(); i++) {
                    SentImage image = images.get(i);
                    text.append('\n').append(i + 1).append(". ").append(image.sentAt() == null ? "in this message" : "sent " + (words == null
                            ? STAMP.format(image.sentAt().toInstant().atZone(AppClock.INSTANCE.getZone())) : words.moment(image.sentAt().toInstant())));
                    if (StringUtils.isNotBlank(image.words())) {
                        text.append(", with the words \"").append(StringUtils.abbreviate(image.words().strip(), 120)).append('"');
                    }
                    if (StringUtils.isNotBlank(image.note())) {
                        text.append(", showing: ").append(StringUtils.abbreviate(image.note().strip(), 200));
                    }
                }
                continuation.complete(text.toString());
            } catch (Exception e) {
                fail(continuation, "She could not list the images of the user", e);
            }
        });
    }

    private FunctionDefinition saveImage(Joi joi, Conversation conversation, VirtualFileSystem files, Access access, List<String> now) {
        ObjectNode schema = jackson.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("path").put("type", "string").put("description",
                "Where to save it in your workspace, a JPEG file name, for example /images/cat.jpg.");
        properties.putObject("image").put("type", "integer").put("description",
                "The number of the image in list_chat_images; the newest one when left out.");
        schema.putArray("required").add("path");
        return FunctionDefinition.dynamic(SAVE_IMAGE, "Saves an image the user sent you in the chat (the one they just sent, or an earlier one, "
                + "see list_chat_images) as a file in your workspace, so you keep it. It is a JPEG, scaled down if it was large.", schema, (continuation, arguments) -> {
            String path = text(arguments, "path");
            if (path == null) {
                continuation.fail("Give the path of the file");
                return;
            }
            try {
                int number = arguments != null && arguments.get("image") instanceof Number n ? n.intValue() : 1;
                List<SentImage> images = sentImages(joi, conversation, access, now);
                if (images.isEmpty()) {
                    continuation.fail("The user has sent you no images");
                    return;
                }
                if (number < 1 || number > images.size()) {
                    continuation.fail("There is no image " + number + ": the numbers are 1 to " + images.size() + " (list_chat_images)");
                    return;
                }
                String lower = path.toLowerCase(java.util.Locale.ROOT);
                if (lower.indexOf('.', lower.lastIndexOf('/') + 1) < 0) {
                    path += ".jpg";
                } else if (!lower.endsWith(".jpg") && !lower.endsWith(".jpeg")) {
                    continuation.fail("The image is a JPEG: name the file .jpg");
                    return;
                }
                File file = chatImageService.file(images.get(number - 1).uuid());
                if (file == null) {
                    continuation.fail("That image is gone");
                    return;
                }
                var target = files.parse(path);
                files.writeImage(target, Files.readAllBytes(file.toPath()));
                continuation.complete("Saved the image as " + target + " (" + file.length() + " bytes).");
            } catch (VirtualFileException e) {
                continuation.fail(e.getMessage());
            } catch (Exception e) {
                fail(continuation, "She could not save an image of the user", e);
            }
        });
    }

    /**
     * The images of the user, the newest first: those of the message being answered, then those of the messages before; none that are gone,
     * and outside a private turn none of a private message; at most 12. Their numbers in {@code list_chat_images} are their places here,
     * from 1, and the extensions number them the same ({@code ExtensionTurn}). Call it in the request scope of her user.
     */
    public List<SentImage> sentImages(Joi joi, Access access, List<String> now) throws Exception {
        return sentImages(joi, null, access, now);
    }

    /** The images of the user in the conversation; null for the only one of the character. */
    public List<SentImage> sentImages(Joi joi, Conversation conversation, Access access, List<String> now) throws Exception {
        List<SentImage> found = new ArrayList<>();
        java.util.Set<String> seen = new HashSet<>();
        for (String uuid : now) {
            if (seen.add(uuid) && chatImageService.file(uuid) != null) {
                found.add(new SentImage(uuid, null, null, null));
            }
        }
        List<ChatMessage> messages = new ArrayList<>(chatMessageService.findLatest(joi, conversation, SEARCHED_MESSAGES));
        Collections.reverse(messages);
        for (ChatMessage message : messages) {
            if (access == Access.PUBLIC && message.isPrivateMode()) {
                continue;
            }
            List<String> ids = message.imageUuids();
            List<String> notes = message.imageNoteTexts();
            for (int i = 0; i < ids.size() && found.size() < LISTED_IMAGES; i++) {
                if (seen.add(ids.get(i)) && chatImageService.file(ids.get(i)) != null) {
                    found.add(new SentImage(ids.get(i), message.getSentAt(), message.getInput(), i < notes.size() ? notes.get(i) : null));
                }
            }
        }
        return found.size() > LISTED_IMAGES ? found.subList(0, LISTED_IMAGES) : found;
    }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static void fail(FunctionContinuation<?> continuation, String what, Exception e) {
        log.warn("{}: {}", what, e.getMessage(), e);
        continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        return value instanceof String string && !string.isBlank() ? string.strip() : null;
    }
}
