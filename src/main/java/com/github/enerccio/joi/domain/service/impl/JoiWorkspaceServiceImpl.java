package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.documents.DocumentLimit;
import com.github.enerccio.joi.domain.documents.PdfDocuments;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.WorkspaceSettings;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService.Access;
import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.service.InferenceServices;
import com.github.enerccio.llm.commons.domain.service.agent.AgentFileTools;
import com.github.enerccio.llm.commons.domain.service.agent.AgentFileToolsImpl;
import com.github.enerccio.llm.commons.domain.service.agent.ImageFiles;
import com.github.enerccio.llm.commons.domain.service.agent.ImageTools;
import com.github.enerccio.llm.commons.domain.service.agent.ImageToolsImpl;
import com.github.enerccio.llm.commons.domain.service.agent.ShownImages;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualEntry;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.service.inference.LLMRole;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * {@link JoiWorkspaceService}: {@code <data>/joi-workspaces/<uuid of the assistant>}, with a name made
 * from the scope behind it for the workspace of a scope; the limits from the administrator's settings, the
 * private marks in {@code <uuid>.private.json} next to it ({@link PrivateFiles}).
 */
public class JoiWorkspaceServiceImpl implements JoiWorkspaceService {

    /** The folder of the workspaces in the data folder. */
    public static final String FOLDER = "joi-workspaces";
    /** The folder of the texts of her documents (PDFs), one folder per assistant, in the data folder. */
    public static final String DOCUMENTS = "joi-documents";

    /** The file functions that need the results of commands, which an assistant has none of. */
    private static final Set<String> NOT_OFFERED = Set.of("list_command_results", "save_command_result");

    /** The longest name a file the user sends keeps. */
    private static final int MAX_NAME = 80;

    @Autowired
    private Configuration configuration;

    @Autowired
    private JoiAppSettingsService appSettingsService;

    @Autowired
    private JoiService joiService;

    @Autowired
    private InferenceServices inferenceServices;

    @Autowired
    private ObjectProvider<DocumentLimit> documentLimit;

    /** One lock for each workspace: her turn and her tasks change the same files. */
    private final ConcurrentMap<String, Lock> locks = new ConcurrentHashMap<>();
    /** The private marks of each workspace, shared by its views. */
    private final ConcurrentMap<String, PrivateFiles> marks = new ConcurrentHashMap<>();

    /** The assistant as stored, when she is the current user's. */
    private Joi stored(Joi joi) throws Exception {
        Joi stored = joi == null || joi.getUuid() == null ? null : joiService.findForUser(joi.getUuid());
        if (stored == null) {
            throw new IllegalArgumentException("The assistant does not exist");
        }
        return stored;
    }

    /** The name of a workspace on the disk: her uuid, and one made from the scope when there is one (a scope is any text). */
    private static String key(Joi stored, String scope) {
        return scope == null ? stored.getUuid() : stored.getUuid() + "-" + UUID.nameUUIDFromBytes(scope.getBytes(StandardCharsets.UTF_8));
    }

    private PrivateFiles marks(String key) {
        return marks.computeIfAbsent(key, name -> new PrivateFiles(
                configuration.getDataFolder().toPath().resolve(FOLDER).resolve(name + ".private.json")));
    }

    @Override
    @CommonTxReadOnly
    public VirtualFileSystem open(Joi joi) throws Exception {
        return open(joi, null, Access.ALL);
    }

    @Override
    @CommonTxReadOnly
    public VirtualFileSystem open(Joi joi, String scope, Access access) throws Exception {
        Joi stored = stored(joi);
        String key = key(stored, scope);
        Path folder = configuration.getDataFolder().toPath().resolve(FOLDER).resolve(key);
        PrivateFiles privateFiles = marks(key);
        // her PDFs read as text, kept in a cache outside the workspace
        PdfDocuments documents = new PdfDocuments(configuration.getDataFolder().toPath().resolve(DOCUMENTS).resolve(key),
                () -> documentMaxChars(stored));
        VirtualFileSystem files = VirtualFileSystem.ofWorkspace(folder, limits(), locks.computeIfAbsent(key, _ -> new ReentrantLock()))
                .listening(privateFiles.listener(access == Access.PRIVATE_TURN)).listening(documents.listener()).withDocuments(documents);
        // the view asks for each path and each folder above it
        return access == Access.PUBLIC ? files.hiding(privateFiles::isMarked) : files;
    }

    @Override
    public FunctionSet fileTools(VirtualFileSystem files) {
        return fileTools(files, Set.of());
    }

    @Override
    public FunctionSet fileTools(VirtualFileSystem files, Set<String> without) {
        AgentFileToolsImpl tools = new AgentFileToolsImpl(files);
        FunctionSet all = inferenceServices.getFunctionRegistry().bind(AgentFileTools.class, tools);
        // the same functions as an agent's, without the two for the results of commands
        List<FunctionDefinition> offered = all.getDefinitions().stream().filter(definition -> !NOT_OFFERED.contains(definition.getName()) && !without.contains(definition.getName())).toList();
        return FunctionSet.bind(offered, tools);
    }

    @Override
    public FunctionSet imageTools(VirtualFileSystem files, ShownImages shown) {
        return inferenceServices.getFunctionRegistry().bind(ImageTools.class, new ImageToolsImpl(files, shown));
    }

    @Override
    public LLMChatMessage shownImages(VirtualFileSystem files, ShownImages shown) {
        List<VirtualPath> looked = shown.take();
        if (looked.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder(looked.size() == 1 ? "The image you asked to look at: " : "The images you asked to look at, in this order: ");
        LLMChatMessage message = LLMChatMessage.of(LLMRole.USER, "");
        for (int i = 0; i < looked.size(); i++) {
            VirtualPath path = looked.get(i);
            text.append(i == 0 ? "" : ", ").append(path);
            try {
                ImageFiles.Prepared image = files.readImage(path);
                message.addAttachment(image.toAttachment(path.toString()));
            } catch (VirtualFileException e) {
                // it was there when she asked and is gone or no image now: she is told, not the turn failed
                text.append(" (cannot be shown: ").append(e.getMessage()).append(')');
            }
        }
        message.setContent(text.toString());
        return message;
    }

    @Override
    @CommonTxReadOnly
    public VirtualPath receive(Joi joi, String scope, String name, Path file) throws Exception {
        VirtualFileSystem files = open(joi, scope, Access.ALL);
        String clean = cleanName(name);
        int dot = clean.lastIndexOf('.');
        String base = dot > 0 ? clean.substring(0, dot) : clean;
        String ending = dot > 0 ? clean.substring(dot) : "";
        // two files sent at once with one name do not write over each other
        Lock lock = locks.get(key(stored(joi), scope));
        lock.lock();
        try {
            VirtualPath inbox = files.parse(INBOX);
            // names that differ only in case are one name
            Set<String> taken = files.stat(inbox) == null ? Set.of()
                    : files.list(inbox).stream().map(entry -> entry.path().getName().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
            String free = clean;
            for (int i = 2; taken.contains(free.toLowerCase(Locale.ROOT)); i++) {
                free = base + "-" + i + ending;
            }
            VirtualPath path = files.parse(INBOX + "/" + free);
            files.writeFile(path, file, files.getLimits().maxAnyFileBytes());
            return path;
        } finally {
            lock.unlock();
        }
    }

    /** The name without what a path cannot hold or a model would misread: letters, digits, spaces and a few signs stay. */
    static String cleanName(String name) {
        String last = StringUtils.defaultString(name).replace('\\', '/');
        last = last.substring(last.lastIndexOf('/') + 1);
        String clean = last.replaceAll("[^\\p{L}\\p{M}\\p{N} ._()-]", "_").replaceAll("\\s+", " ").strip();
        while (clean.startsWith(".")) {
            clean = clean.substring(1);
        }
        clean = StringUtils.stripEnd(clean, ". ");
        if (clean.length() > MAX_NAME) {
            int dot = clean.lastIndexOf('.');
            String ending = dot > 0 && clean.length() - dot <= 10 ? clean.substring(dot) : "";
            clean = clean.substring(0, MAX_NAME - ending.length()).strip() + ending;
        }
        return clean.isBlank() ? "file" : clean;
    }

    @Override
    @CommonTxReadOnly
    public void delete(Joi joi, String scope, Collection<String> paths) throws Exception {
        if (paths.isEmpty()) {
            return;
        }
        VirtualFileSystem files = open(joi, scope, Access.ALL);
        for (String text : paths) {
            VirtualPath path = files.parse(text);
            VirtualEntry entry = files.stat(path);
            if (entry != null && !entry.directory()) {
                files.delete(path, false);
            }
        }
    }

    @Override
    @CommonTxReadOnly
    public WorkspaceLimits limits() throws Exception {
        return appSettingsService.part(WorkspaceSettings.class, WorkspaceSettings.DEFAULT).limits();
    }

    @Override
    @CommonTxReadOnly
    public void clear(Joi joi, String scope) throws Exception {
        // the listener takes the marks away with the files
        open(joi, scope, Access.ALL).clearWorkspace();
        marks(key(stored(joi), scope)).clear();
    }

    @Override
    @CommonTxReadOnly
    public boolean isPrivate(Joi joi, VirtualPath path) throws Exception {
        return marks(stored(joi).getUuid()).isPrivate(path);
    }

    @Override
    @CommonTxReadOnly
    public boolean isMarkedPrivate(Joi joi, VirtualPath path) throws Exception {
        return marks(stored(joi).getUuid()).isMarked(path);
    }

    @Override
    @CommonTxReadOnly
    public void setPrivate(Joi joi, VirtualPath path, boolean on) throws Exception {
        VirtualFileSystem files = open(joi);
        if (on && files.stat(path) == null) {
            throw new IllegalArgumentException("There is nothing at " + path);
        }
        marks(stored(joi).getUuid()).mark(path, on);
    }

    @Override
    @CommonTxReadOnly
    public List<VirtualPath> privatePaths(Joi joi) throws Exception {
        return marks(stored(joi).getUuid()).marks();
    }

    /** How much of a document's text is kept: what the application says for her, the default when it says nothing or can't. */
    private long documentMaxChars(Joi joi) {
        DocumentLimit limit = documentLimit.getIfAvailable();
        try {
            return limit == null ? DocumentLimit.DEFAULT : limit.maxChars(joi);
        } catch (Exception e) {
            return DocumentLimit.DEFAULT;
        }
    }
}
