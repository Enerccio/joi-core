package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.agent.ShownImages;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * The workspace of an assistant: a folder of files of her own (notes, drafts, what her tasks write), kept between her turns, behind the
 * platform's {@link VirtualFileSystem} (a model sees virtual paths such as {@code /notes/plot.md}, never the disk). Each assistant has
 * her own; the limits are the administrator's ({@code WorkspaceSettings}), the same for all. Her turns and her tasks use the same files
 * through the same lock.
 * <p>
 * Files and folders can be marked <b>private</b> (see {@code DESIGN.md} → Privacy mode): only a private model ({@code PrivateModel}) in
 * privacy mode sees them. Any other look of a model (an external one, or a private one with privacy mode off) does not see them, nor
 * what is below a private folder, and can't write over them ({@link Access#PUBLIC}). The marks follow the files when they are moved
 * or copied, and what she writes in privacy mode is marked.
 */
public interface JoiWorkspaceService {

    /** The folder the files the user sends go to. */
    String INBOX = "/inbox";

    /** What a look at her files may see and does. */
    enum Access {
        /** Everything: the user (the Files tab). */
        ALL,
        /** Everything, and what is written, created, moved or copied is marked private: a private model in privacy mode. */
        PRIVATE_TURN,
        /** Everything but the private files and folders: every model outside privacy mode, and one that is not private in it. */
        PUBLIC;

        /** The access of a model: {@link #PRIVATE_TURN} for a private model in privacy mode, else {@link #PUBLIC}. */
        public static Access of(AI model, boolean privacyMode) {
            return privacyMode && PrivateModel.is(model) ? PRIVATE_TURN : PUBLIC;
        }
    }

    /** The whole workspace of the assistant, which has to be the current user's (the user's view, {@link Access#ALL}). */
    VirtualFileSystem open(Joi joi) throws Exception;

    /** The workspace as the access sees it: without the private files for {@link Access#PUBLIC}. */
    default VirtualFileSystem open(Joi joi, Access access) throws Exception {
        return open(joi, null, access);
    }

    /**
     * The files she has in the conversations of a scope ({@code ConversationContext.memoryScope}): each scope has a workspace of its own, as it
     * has memories of its own, so what she was given in one is not seen in another. Null for the one of a character without scopes.
     */
    VirtualFileSystem open(Joi joi, String scope, Access access) throws Exception;

    /** {@link #fileTools(VirtualFileSystem)} on the workspace as the access sees it. */
    default FunctionSet fileTools(Joi joi, Access access) throws Exception {
        return fileTools(open(joi, access));
    }

    /** The file functions of her turns and her tasks (list, read, write, append, replace, grep, move, copy, unzip, merge, delete). */
    FunctionSet fileTools(VirtualFileSystem files);

    /** As above without the functions of these names. */
    FunctionSet fileTools(VirtualFileSystem files, Set<String> without);

    /** {@link #imageTools(VirtualFileSystem, ShownImages)} on the workspace as the access sees it. */
    default FunctionSet imageTools(Joi joi, Access access, ShownImages shown) throws Exception {
        return imageTools(open(joi, access), shown);
    }

    /**
     * {@code view_image}, for a model that sees images: it checks an image of her workspace and notes its path in {@code shown}; the
     * pictures come to the model in a message after the results of the round ({@link #shownImages}).
     */
    FunctionSet imageTools(VirtualFileSystem files, ShownImages shown);

    /** {@link #shownImages(VirtualFileSystem, ShownImages)} on the workspace as the access sees it. */
    default LLMChatMessage shownImages(Joi joi, Access access, ShownImages shown) throws Exception {
        return shownImages(open(joi, access), shown);
    }

    /**
     * The message with the images she asked to look at since the last call (read from her workspace and scaled down for the model), null
     * when she asked for none.
     */
    LLMChatMessage shownImages(VirtualFileSystem files, ShownImages shown);

    /**
     * Puts a file the user sends into her folder {@link #INBOX}, a copy of a file of the disk, under its name or, when that is taken, with a
     * number after it.
     *
     * @param name the name the user's file has; what a path cannot hold is left out
     * @return where it is, for {@code TurnInput.files}
     * @throws com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException when it is too large or the workspace is full, with the reason
     */
    VirtualPath receive(Joi joi, String scope, String name, Path file) throws Exception;

    /** Deletes the files at the paths; one that is not there is left out. */
    void delete(Joi joi, String scope, Collection<String> paths) throws Exception;

    /** What a workspace may hold now. */
    WorkspaceLimits limits() throws Exception;

    /** Deletes every file of her workspace, and the private marks. */
    default void clear(Joi joi) throws Exception {
        clear(joi, null);
    }

    /** Deletes every file she has in the scope. */
    void clear(Joi joi, String scope) throws Exception;

    /** Whether the file or folder is private: it or a folder above it is marked. */
    boolean isPrivate(Joi joi, VirtualPath path) throws Exception;

    /** Whether the file or folder itself is marked private (not only a folder above it). */
    boolean isMarkedPrivate(Joi joi, VirtualPath path) throws Exception;

    /** Marks a file or folder of her workspace private, or takes the mark away. */
    void setPrivate(Joi joi, VirtualPath path, boolean on) throws Exception;

    /** The files and folders marked private, in lower case. */
    List<VirtualPath> privatePaths(Joi joi) throws Exception;
}
