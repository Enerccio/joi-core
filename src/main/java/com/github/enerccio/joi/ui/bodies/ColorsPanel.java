package com.github.enerccio.joi.ui.bodies;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.domain.bodies.ColorGroup;
import com.github.enerccio.joi.domain.bodies.MaterialColor;
import com.github.enerccio.joi.domain.bodies.ModelColors;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.RangeInput;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.textfield.TextFieldVariant;
import com.vaadin.flow.data.value.ValueChangeMode;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The colours of a model's materials ({@link ModelColors}), a section of the dialogs of a model, a body and an outfit: a
 * row per group of materials and per material in no group, opened to its sliders. It edits one layer over the ones below it
 * (the model's over the author's, the body's over the model's...). The preview follows a slider while it is dragged; the
 * layer is stored when it is let go.
 */
@Configurable
public class ColorsPanel {

    /** How often a dragged slider reaches the server, in milliseconds. */
    private static final int DRAG_MILLIS = 60;

    @Autowired
    private Localization loc;

    private final J_L hint;
    private final Consumer<Map<String, MaterialColor>> preview;
    private final Consumer<Map<String, MaterialColor>> changed;
    private final Consumer<List<ColorGroup>> groupsChanged;

    private Details layout;
    private VerticalLayout rowsLayout;
    private VerticalLayout groupsLayout;
    private List<ModelColors.Material> materials = List.of();
    private List<ColorGroup> groups = List.of();
    private Map<String, MaterialColor> below = Map.of();
    private Map<String, MaterialColor> own = new LinkedHashMap<>();
    /** The row of each group and each material in none, by the group's id or the material's name. */
    private final Map<String, Row> rows = new LinkedHashMap<>();

    /** What one set of sliders colours. */
    private final class Row {
        private final String id;
        private final String title;
        private final List<ModelColors.Material> of;
        private final Details details = new Details();

        private Row(String id, String title, List<ModelColors.Material> of) {
            this.id = id;
            this.title = title;
            this.of = of;
            details.setWidthFull();
            details.addClassName(JoiCssStyles.COLOR_ROW);
            // the sliders are made when they are looked at: a model may have sixty materials
            details.addOpenedChangeListener(e -> fill());
            summary();
        }

        private MaterialColor color() {
            String first = of.getFirst().name();
            return own.getOrDefault(first, below.getOrDefault(first, MaterialColor.NONE));
        }

        private boolean set() {
            return of.stream().anyMatch(material -> own.containsKey(material.name()));
        }

        private void summary() {
            details.setSummaryText(title + (set() ? " · " + loc.getValue(J_L.LABEL_COLOR_CHANGED) : "")
                    + (of.stream().anyMatch(ModelColors.Material::adjustable) ? " · " + loc.getValue(J_L.LABEL_COLOR_ADJUSTABLE) : ""));
        }

        private void fill() {
            details.removeAll();
            if (!details.isOpened()) {
                return;
            }
            MaterialColor color = color();
            Div content = new Div();
            content.addClassName(JoiCssStyles.COLOR_SLIDERS);
            slider(content, J_L.LABEL_COLOR_HUE, JoiCssStyles.COLOR_HUE, -180, 180, 1, color.hueOrDefault(), value -> "%.0f°".formatted(value),
                    value -> now -> now.withHue(value));
            slider(content, J_L.LABEL_COLOR_SATURATION, null, 0, 2, 0.01, color.saturationOrDefault(), value -> "%.0f %%".formatted(value * 100),
                    value -> now -> now.withSaturation(value));
            slider(content, J_L.LABEL_COLOR_BRIGHTNESS, null, 0, 2, 0.01, color.brightnessOrDefault(), value -> "%.0f %%".formatted(value * 100),
                    value -> now -> now.withBrightness(value));
            if (of.stream().anyMatch(ModelColors.Material::glows)) {
                slider(content, J_L.LABEL_COLOR_GLOW, JoiCssStyles.COLOR_HUE, -180, 180, 1, color.glowOrDefault(), value -> "%.0f°".formatted(value),
                        value -> now -> now.withGlow(value));
            }
            Input tint = new Input();
            tint.setType("color");
            tint.setValue(StringUtils.defaultString(color.tint(), "#ffffff"));
            tint.getElement().setAttribute("aria-label", loc.getValue(J_L.LABEL_COLOR_TINT));
            tint.getElement().setAttribute("title", loc.getValue(J_L.MSG_COLOR_TINT_HINT));
            tint.setValueChangeMode(ValueChangeMode.TIMEOUT);
            tint.setValueChangeTimeout(DRAG_MILLIS);
            tint.addValueChangeListener(e -> {
                if (e.isFromClient()) {
                    drag(this, now -> now.withTint(e.getValue()));
                }
            });
            letGo(tint);
            Button reset = new Button(loc.getValue(J_L.LABEL_COLOR_RESET), Solid.UNDO.create(), e -> reset(id));
            reset.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY);
            reset.setTooltipText(loc.getValue(J_L.MSG_COLOR_RESET_HINT));
            content.add(new Span(loc.getValue(J_L.LABEL_COLOR_TINT)), tint, reset);
            details.add(content);
        }

        private void slider(Div content, J_L label, String style, double min, double max, double step, double value, DoubleFunction<String> shown,
                            java.util.function.Function<Double, UnaryOperator<MaterialColor>> change) {
            RangeInput slider = new RangeInput(ValueChangeMode.TIMEOUT);
            slider.setValueChangeTimeout(DRAG_MILLIS);
            slider.setMin(min);
            slider.setMax(max);
            slider.setStep(step);
            slider.setValue(value);
            slider.setAriaLabel(loc.getValue(label));
            if (style != null) {
                slider.addClassName(style);
            }
            Span number = new Span(shown.apply(value));
            slider.addValueChangeListener(e -> {
                number.setText(shown.apply(e.getValue()));
                if (e.isFromClient()) {
                    drag(this, change.apply(e.getValue()));
                }
            });
            letGo(slider);
            content.add(new Span(loc.getValue(label)), slider, number);
        }

        /** The browser's "change": the slider was let go. Its value comes with it, so what is stored is the last one. */
        private void letGo(Component input) {
            input.getElement().addEventListener("change", e -> store()).synchronizeProperty("value");
        }
    }

    /**
     * @param hint          what the section says of itself
     * @param preview       shows the colours, all layers together, on the preview
     * @param changed       stores the layer
     * @param groupsChanged stores the groups of materials (the model dialog); null where they are only used
     */
    public ColorsPanel(J_L hint, Consumer<Map<String, MaterialColor>> preview, Consumer<Map<String, MaterialColor>> changed,
                       Consumer<List<ColorGroup>> groupsChanged) {
        this.hint = hint;
        this.preview = preview;
        this.changed = changed;
        this.groupsChanged = groupsChanged;
    }

    public Component create() {
        Span hintText = new Span(loc.getValue(hint));
        hintText.addClassName(CssStyles.HINT_TEXT);
        rowsLayout = new VerticalLayout();
        rowsLayout.setPadding(false);
        rowsLayout.setSpacing(false);
        VerticalLayout content = new VerticalLayout(hintText, rowsLayout);
        content.setPadding(false);
        if (groupsChanged != null) {
            Span groupsHint = new Span(loc.getValue(J_L.MSG_COLOR_GROUPS_HINT));
            groupsHint.addClassName(CssStyles.HINT_TEXT);
            groupsLayout = new VerticalLayout();
            groupsLayout.setPadding(false);
            Button add = new Button(loc.getValue(J_L.LABEL_ADD_GROUP), Solid.PLUS.create(), e -> {
                List<ColorGroup> all = new ArrayList<>(groups);
                all.add(ColorGroup.create("", List.of()));
                setGroups(all);
            });
            add.addThemeVariants(ButtonVariant.LUMO_SMALL);
            content.add(new Span(loc.getValue(J_L.LABEL_COLOR_GROUPS)), groupsHint, groupsLayout, add);
        }
        layout = new Details(loc.getValue(J_L.LABEL_COLORS), content);
        layout.setWidthFull();
        layout.setVisible(false);
        return layout;
    }

    /**
     * Shows the colours of a layer; hidden when the model has no materials.
     *
     * @param materials the materials of the model
     * @param groups    the model's groups of them
     * @param below     the colours under the layer
     * @param own       the layer
     */
    public void show(List<ModelColors.Material> materials, List<ColorGroup> groups, Map<String, MaterialColor> below, Map<String, MaterialColor> own) {
        this.materials = materials;
        this.groups = List.copyOf(groups);
        this.below = below;
        this.own = new LinkedHashMap<>(own);
        layout.setVisible(!materials.isEmpty());
        showRows();
        showGroups();
    }

    private void showRows() {
        Set<String> open = rows.values().stream().filter(row -> row.details.isOpened()).map(row -> row.id).collect(Collectors.toSet());
        rows.clear();
        Map<String, ModelColors.Material> free = new LinkedHashMap<>();
        materials.forEach(material -> free.put(material.name(), material));
        for (ColorGroup group : groups) {
            List<ModelColors.Material> of = group.materials().stream().map(free::remove).filter(java.util.Objects::nonNull).toList();
            if (!of.isEmpty()) {
                rows.put(group.id(), new Row(group.id(), StringUtils.defaultIfBlank(group.name(),
                        String.join(", ", of.stream().map(ModelColors.Material::name).toList())), of));
            }
        }
        free.values().forEach(material -> rows.put(material.name(), new Row(material.name(), material.name(), List.of(material))));
        rowsLayout.removeAll();
        rows.values().forEach(row -> {
            rowsLayout.add(row.details);
            if (open.contains(row.id)) {
                row.details.setOpened(true);
                row.fill();
            }
        });
    }

    private void showGroups() {
        if (groupsLayout == null) {
            return;
        }
        groupsLayout.removeAll();
        for (ColorGroup group : groups) {
            TextField name = new TextField();
            name.addThemeVariants(TextFieldVariant.LUMO_SMALL);
            name.setPlaceholder(loc.getValue(J_L.LABEL_GROUP_NAME));
            name.setValue(StringUtils.defaultString(group.name()));
            name.addValueChangeListener(e -> replace(group.id(), now -> now.named(StringUtils.strip(e.getValue()))));
            Button delete = new Button(Solid.TRASH.create(), e -> setGroups(groups.stream().filter(other -> !other.id().equals(group.id())).toList()));
            delete.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_ICON);
            delete.setTooltipText(loc.getValue(L.LABEL_DELETE));
            HorizontalLayout header = new HorizontalLayout(name, delete);
            header.setWidthFull();
            header.setFlexGrow(1, name);
            MultiSelectComboBox<String> of = new MultiSelectComboBox<>(loc.getValue(J_L.LABEL_COLOR_GROUP_MATERIALS));
            of.setWidthFull();
            Set<String> elsewhere = groups.stream().filter(other -> !other.id().equals(group.id())).flatMap(other -> other.materials().stream())
                    .collect(Collectors.toSet());
            List<String> choices = materials.stream().map(ModelColors.Material::name).filter(material -> !elsewhere.contains(material)).toList();
            of.setItems(choices);
            of.setValue(group.materials().stream().filter(choices::contains).toList());
            of.addValueChangeListener(e -> {
                if (e.isFromClient()) {
                    setMaterials(group.id(), e.getValue());
                }
            });
            Div box = new Div(header, of);
            box.addClassName(JoiCssStyles.TOGGLE_GROUP);
            box.setWidthFull();
            groupsLayout.add(box);
        }
    }

    /** The materials of the group; one that joins takes the colour of the group, when the user gave it one. */
    void setMaterials(String groupId, java.util.Collection<String> names) {
        ColorGroup group = groups.stream().filter(candidate -> candidate.id().equals(groupId)).findFirst().orElseThrow();
        // the ones it had come first: the sliders show the first one's colour
        Set<String> ordered = new LinkedHashSet<>(group.materials());
        ordered.retainAll(names);
        ordered.addAll(names);
        MaterialColor color = group.materials().stream().map(own::get).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        replace(groupId, now -> now.of(List.copyOf(ordered)));
        if (color != null) {
            ordered.forEach(name -> put(name, color));
            showRows();
            store();
        }
    }

    private void replace(String groupId, UnaryOperator<ColorGroup> change) {
        setGroups(groups.stream().map(group -> group.id().equals(groupId) ? change.apply(group) : group).toList());
    }

    void setGroups(List<ColorGroup> all) {
        groups = List.copyOf(all);
        groupsChanged.accept(groups);
        showRows();
        showGroups();
    }

    /** All layers together. */
    public Map<String, MaterialColor> shown() {
        return ModelColors.over(below, own);
    }

    /** The layer as it is now. */
    public Map<String, MaterialColor> own() {
        return new LinkedHashMap<>(own);
    }

    private void put(String material, MaterialColor color) {
        if (color.equals(below.getOrDefault(material, MaterialColor.NONE))) {
            own.remove(material);
        } else {
            own.put(material, color);
        }
    }

    /** A slider moved: the materials of the row get the colour, on the preview only until it is let go. */
    private void drag(Row row, UnaryOperator<MaterialColor> change) {
        MaterialColor color = change.apply(row.color());
        row.of.forEach(material -> put(material.name(), color));
        row.summary();
        preview.accept(shown());
    }

    private void store() {
        preview.accept(shown());
        changed.accept(own());
    }

    /** Changes the colour of a row (a group by its id, a material by its name) and stores it, for tests. */
    public void setColor(String row, UnaryOperator<MaterialColor> change) {
        drag(rows.get(row), change);
        store();
    }

    /** Takes the layer's colours from the row: it shows what is below again. */
    public void reset(String id) {
        Row row = rows.get(id);
        row.of.forEach(material -> own.remove(material.name()));
        row.summary();
        row.fill();
        store();
    }

    /** The ids of the rows: the groups' ids, then the names of the materials in none, for tests. */
    public List<String> rowIds() {
        return List.copyOf(rows.keySet());
    }

    /** The material was clicked on the model: its row is marked, and scrolled to when the section is open. */
    public void pick(String material) {
        rows.values().forEach(row -> {
            boolean picked = row.of.stream().anyMatch(candidate -> candidate.name().equals(material));
            row.details.getElement().getClassList().set(JoiCssStyles.PICKED, picked);
            if (picked && layout.isOpened()) {
                row.details.setOpened(true);
                row.details.scrollIntoView();
            }
        });
    }

    /** Whether the user has the section open: a pick is then for a colour. */
    public boolean isOpened() {
        return layout.isOpened();
    }
}
