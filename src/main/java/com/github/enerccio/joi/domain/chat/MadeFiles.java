package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.llm.commons.domain.service.agent.VirtualEntry;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a turn writes in her workspace: the files she made or changed, for the message of the turn, and which of them were not there before, so that
 * they go when the turn is taken back. A listener of the view of the files the turn works on. Thread safe.
 */
public final class MadeFiles implements VirtualFileSystem.Listener {

    /** How many files a message shows at most. */
    private static final int SHOWN = 20;

    private final VirtualFileSystem files;
    private final Set<String> before = new HashSet<>();
    private final Set<VirtualPath> touched = new LinkedHashSet<>();
    /** What came to be in the turn (a folder: with what is in it), and what was only moved. */
    private final Set<String> own = new HashSet<>();
    private final Set<String> moved = new HashSet<>();

    /** @param files her workspace when the turn begins */
    public MadeFiles(VirtualFileSystem files) {
        this.files = files;
        files.walk(VirtualPath.ROOT, Integer.MAX_VALUE).forEach(entry -> before.add(key(entry.path())));
    }

    private static String key(VirtualPath path) {
        return path.toString().toLowerCase(Locale.ROOT);
    }

    @Override
    public synchronized void written(VirtualPath file) {
        touched.add(file);
        if (!before.contains(key(file)) && !moved.contains(key(file))) {
            own.add(key(file));
        }
    }

    @Override
    public synchronized void created(VirtualPath folder) {
        // unpacked files come with their folder
        touched.add(folder);
        own.add(key(folder));
    }

    @Override
    public synchronized void moved(VirtualPath from, VirtualPath to) {
        touched.add(to);
        if (isOwn(from)) {
            own.add(key(to));
        } else {
            // it was there before the turn, under another name
            own.remove(key(to));
            moved.add(key(to));
        }
    }

    @Override
    public synchronized void copied(VirtualPath from, VirtualPath to) {
        touched.add(to);
        own.add(key(to));
    }

    private boolean isOwn(VirtualPath path) {
        if (before.contains(key(path))) {
            return false;
        }
        for (VirtualPath at = path; at != null && !at.isRoot(); at = at.getParent()) {
            if (moved.contains(key(at))) {
                return false;
            }
            if (own.contains(key(at))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void deleted(VirtualPath path) {
        // what is gone is left out when the files are asked for
    }

    @Override
    public void cleared() {
        // as deleted
    }

    /** The files that were made or changed and are still there, in the order they were first written; those of a folder with it. */
    public synchronized List<String> made() {
        Set<String> found = new LinkedHashSet<>();
        for (VirtualPath path : touched) {
            VirtualEntry entry = files.stat(path);
            if (entry == null) {
                continue;
            }
            if (!entry.directory()) {
                found.add(path.toString());
            } else {
                files.walk(path, Integer.MAX_VALUE).stream().filter(below -> !below.directory()).forEach(below -> found.add(below.path().toString()));
            }
        }
        return new ArrayList<>(found).subList(0, Math.min(SHOWN, found.size()));
    }

    /** Those of {@link #made} that the turn made: not the ones that were there when it began, under this name or another. */
    public synchronized List<String> created() {
        return made().stream().filter(path -> isOwn(files.parse(path))).toList();
    }
}
