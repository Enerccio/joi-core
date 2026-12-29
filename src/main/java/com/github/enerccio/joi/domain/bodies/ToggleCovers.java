package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What covers what on a model, as the user said ({@code Model.toggleCovers}): the feet are covered by the socks, the socks
 * by the boots. A part is seen only while nothing that covers it is shown, so to see it change these come off first. It
 * goes on along the chain: the boots cover the feet too. Unlike {@link ToggleTree} nothing is switched by it: the feet
 * are still there under the boots; it tells what is seen, so she knows what to take off and the close-ups are taken
 * without what is in the way.
 */
public final class ToggleCovers {

    /** The toggle's id → every toggle that covers it, along the chain. */
    private final Map<String, Set<String>> covers = new LinkedHashMap<>();
    private final List<String> order;

    private ToggleCovers(List<String> order) {
        this.order = order;
    }

    /** What covers what among the toggles the model has. */
    public static ToggleCovers of(Model model, ModelCapabilities capabilities) {
        List<String> ids = capabilities == null ? List.of() : model.kept(capabilities).toggles().stream().map(ModelCapabilities.Toggle::id).toList();
        ToggleCovers result = new ToggleCovers(ids);
        Map<String, List<String>> direct = model.toggleCoverMap();
        if (direct.isEmpty()) {
            return result;
        }
        ToggleTree tree = ToggleTree.of(model, capabilities);
        for (String id : ids) {
            Set<String> found = new LinkedHashSet<>();
            Deque<String> open = new ArrayDeque<>(direct.getOrDefault(id, List.of()));
            while (!open.isEmpty()) {
                String above = open.poll();
                if (!above.equals(id) && found.add(above)) {
                    open.addAll(direct.getOrDefault(above, List.of()));
                }
            }
            found.retainAll(ids);
            // what a part is part of is seen with it, it can't be in its way
            tree.ancestors(id).forEach(found::remove);
            if (!found.isEmpty()) {
                result.covers.put(id, found);
            }
        }
        return result;
    }

    /** The ids of the toggles that cover some of the part, along the chain, in the order of the model; its own toggles are none. */
    public List<String> above(DescribedPart part) {
        Set<String> found = new HashSet<>();
        part.toggles().forEach(toggle -> found.addAll(covers.getOrDefault(toggle.id(), Set.of())));
        part.toggles().forEach(toggle -> found.remove(toggle.id()));
        return found.isEmpty() ? List.of() : order.stream().filter(found::contains).toList();
    }

    /**
     * The ones of {@link #above} that are in the way now.
     *
     * @param seen the toggle's id → whether it is shown, with what it is part of ({@link ToggleTree#effective})
     */
    public List<String> inTheWay(DescribedPart part, Map<String, Boolean> seen) {
        return above(part).stream().filter(id -> seen.getOrDefault(id, true)).toList();
    }

    /** What she calls these toggles: the part described apart that switches it, else the toggle's name; each once. */
    public static List<String> names(Model model, ModelCapabilities capabilities, List<DescribedPart> parts, List<String> ids) {
        Set<String> names = new LinkedHashSet<>();
        for (String id : ids) {
            names.add(parts.stream().filter(part -> part.toggles().stream().anyMatch(toggle -> toggle.id().equals(id))).map(DescribedPart::name).findFirst()
                    .orElseGet(() -> capabilities.toggles().stream().filter(toggle -> toggle.id().equals(id)).map(model::toggleName).findFirst().orElse(id)));
        }
        return new ArrayList<>(names);
    }
}
