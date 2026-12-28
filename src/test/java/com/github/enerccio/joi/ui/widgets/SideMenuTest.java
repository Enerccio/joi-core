package com.github.enerccio.joi.ui.widgets;

import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.joi.ui.JoiJavascriptLibrary;
import com.github.enerccio.llm.commons.ui.widgets.HTabSheet;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.tabs.Tab;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The button that opens the tabs of the side in a narrow window. */
class SideMenuTest {

    @Test
    void itSaysWhereOneIsAndAChoiceClosesIt() {
        HTabSheet tabs = new HTabSheet();
        tabs.add("Models", new Div());
        Tab trash = tabs.add("Trash", new Div());
        SideMenu menu = new SideMenu(tabs);
        assertThat(menu.getText()).isEqualTo("Models");
        assertThat(menu.isOpen()).isFalse();
        menu.click();
        assertThat(menu.isOpen()).isTrue();
        assertThat(tabs.hasClassName(JoiCssStyles.SIDE_MENU_OPEN)).isTrue();
        tabs.setSelectedTab(trash);
        assertThat(menu.getText()).isEqualTo("Trash");
        assertThat(menu.isOpen()).isFalse();
        assertThat(tabs.hasClassName(JoiCssStyles.SIDE_MENU_OPEN)).isFalse();
    }

    @Test
    void itBringsTheScriptThatMakesTheTablesCards() {
        String script = SideMenu.class.getAnnotation(JsModule.class).value();
        assertThat(getClass().getResource("/META-INF/frontend/" + script.substring(2))).isNotNull();
        Grid<String> grid = new Grid<>();
        JoiJavascriptLibrary.phoneTitle(grid, "Name");
        assertThat(grid.getElement().getAttribute("phone-title")).isEqualTo("Name");
    }
}
