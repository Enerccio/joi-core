package com.github.enerccio.joi.ui.widgets;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.joi.ui.JoiJavascriptLibrary;
import com.github.enerccio.llm.commons.ui.widgets.HTabSheet;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.dom.DomListenerRegistration;

/**
 * The tabs at the side as a menu in a window as narrow as a phone, where they would leave no room for what they show: this button stands above, says which tab is
 * shown, and opens the tabs over the content; a choice closes them. In a wider window the button is not there and the tabs stand at the side (the stylesheet
 * decides, {@link JoiCssStyles#SIDE_MENU}).
 * <p>
 * It brings {@code joi-phone.js} with it, with which the tables under the tabs are cards in such a window ({@link JoiJavascriptLibrary#phoneTitle}).
 */
@JsModule("./joi-phone.js")
public class SideMenu extends Button {

    private final HTabSheet tabs;
    private boolean open;

    /** The button for these tabs, to be put above them. */
    public SideMenu(HTabSheet tabs) {
        super(Solid.BARS.create());
        this.tabs = tabs;
        addClassName(JoiCssStyles.SIDE_MENU);
        addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        tabs.addClassName(JoiCssStyles.SIDE_MENU_TABS);
        addClickListener(e -> setOpen(!open));
        tabs.addSelectedChangeListener(e -> {
            showCaption();
            setOpen(false);
        });
        // also the tab that is shown already, which changes nothing, and the buttons under the tabs
        DomListenerRegistration chosen = tabs.getElement().getChild(0).addEventListener("click", e -> setOpen(false));
        chosen.setFilter("event.target.closest('vaadin-tab, vaadin-button') != null");
        showCaption();
        setOpen(false);
    }

    /** The caption of the selected tab; what is shown without a tab names itself with {@code setText}. */
    public void showCaption() {
        Tab tab = tabs.getSelectedTab();
        setText(tab == null ? "" : tab.getElement().getTextRecursively().strip());
    }

    /** Whether the tabs lie over the content, which only a narrow window shows. */
    public boolean isOpen() {
        return open;
    }

    private void setOpen(boolean open) {
        this.open = open;
        tabs.setClassName(JoiCssStyles.SIDE_MENU_OPEN, open);
        getElement().setAttribute("aria-expanded", String.valueOf(open));
    }
}
