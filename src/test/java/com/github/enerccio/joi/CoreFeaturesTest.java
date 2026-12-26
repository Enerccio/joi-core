package com.github.enerccio.joi;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.components.TextModelTypes;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.persona.PromptFields;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.SummaryService;
import com.github.enerccio.joi.domain.collections.SummaryType;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.joi.domain.service.PrivacyService;
import com.github.enerccio.joi.domain.settings.FeaturesProvider;
import com.github.enerccio.joi.ui.dialogs.JoiAIDialog;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.dialogs.joi.JoiAboutPart;
import com.github.enerccio.joi.ui.workspace.parts.UserSettingsPart;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.Text;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.tabs.TabSheet;
import com.vaadin.flow.component.textfield.TextArea;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** An application that has no privacy mode and one model for everything ({@link FeaturesProvider}). */
@SpringJUnitWebConfig(locations = "classpath:META-INF/spring/one-model-application-config.xml", inheritLocations = false)
@DirtiesContext
@ExtendWith(CoreApplicationTest.JvmWideState.class)
class CoreFeaturesTest extends PlatformTestBase {

    static class OneModel implements FeaturesProvider {

        @Override
        public boolean privacy() {
            return false;
        }

        @Override
        public boolean singleModel() {
            return true;
        }
    }

    @Autowired
    private ChatService chatService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private SummaryService summaryService;
    @Autowired
    private PrivacyService privacyService;
    @Autowired
    private PromptFields promptFields;

    /** Held here: the current UI is only weakly referenced. */
    private UI ui;

    @AfterEach
    void tearDown() {
        ui = null;
        UI.setCurrent(null);
    }

    @Test
    void thereIsNoPrivacyMode() throws Exception {
        login();
        Joi mira = joiService.create("Mira");
        mira.setChatModel(createAI().getId());
        mira = joiService.save(mira);
        llm.enqueue(MockLLMResponse.text("Good evening."));

        chatService.chat(mira, new TurnInput("Hello", null, false, false), null).get(30, TimeUnit.SECONDS);

        assertThat(llm.getCompletionRequests().getFirst().getRawBody()).contains("\"remember\"").doesNotContain("set_privacy_mode");
        Joi her = mira;
        assertThatThrownBy(() -> privacyService.set(her, true, PrivacyService.By.USER, null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no privacy mode");
        assertThat(promptFields.all()).contains(JoiPromptField.MASTER_TEMPLATE)
                .doesNotContain(JoiPromptField.PRIVACY_PROMPT, JoiPromptField.PRIVACY_ENTERED, JoiPromptField.PRIVACY_LEFT);
    }

    /** The component and all below it that are shown (a hidden one hides what is in it), of a tab sheet the first tab: the others are lazy. */
    private static Stream<Component> shown(Component root) {
        // a Text has no visibility of its own
        if (root instanceof Text || !root.isVisible()) {
            return Stream.empty();
        }
        Stream<Component> inside = root instanceof TabSheet sheet ? Stream.of(sheet.getComponent(sheet.getTabAt(0))) : root.getChildren();
        return Stream.concat(Stream.of(root), inside.flatMap(CoreFeaturesTest::shown));
    }

    private static List<String> labels(Component root) {
        return shown(root).map(component -> component.getElement().getProperty("label")).filter(label -> label != null).toList();
    }

    @Test
    void thePagesAskForOneModel() throws Exception {
        loginAdmin();
        ui = new UI();
        UI.setCurrent(ui);
        JoiDialog dialog = new JoiDialog(joiService.create("Mira"));
        dialog.create();
        JoiAboutPart about = new JoiAboutPart(dialog);
        for (Component page : List.of(about.create(), new UserSettingsPart().create())) {
            assertThat(labels(page)).contains("Chat model").noneMatch(label -> label.toLowerCase().contains("priva"))
                    .doesNotContain("Deep reasoning model", "Auxiliary model", "Summary model");
        }
    }

    @Test
    void aSummaryHasOneText() throws Exception {
        loginAdmin();
        ui = new UI();
        UI.setCurrent(ui);
        Joi mira = joiService.create("Mira");
        Summary summary = new Summary();
        summary.setJoi(mira);
        summary.setSummaryType(SummaryType.DAY);
        summary.setCoverFrom(new Date(1_000_000_000L));
        summary.setCoverTo(new Date(1_086_400_000L));
        summary.setSummary("A walk.");
        summaryService.save(summary);
        JoiDialog dialog = new JoiDialog(mira);
        dialog.create();
        Component list = dialog.getSummariesPart().getList();

        Button edit = shown(list).filter(Button.class::isInstance).map(Button.class::cast).findFirst().orElseThrow();
        ComponentUtil.fireEvent(edit, new ClickEvent<>(edit));

        assertThat(shown(list).filter(TextArea.class::isInstance).map(TextArea.class::cast)).singleElement().satisfies(text -> {
            assertThat(text.getLabel()).isEqualTo("Summary");
            assertThat(text.getValue()).isEqualTo("A walk.");
            assertThat(text.getHelperText()).isNullOrEmpty();
        });
    }

    @Test
    void everyModelIsAChatModel() throws Exception {
        loginAdmin();
        ui = new UI();
        UI.setCurrent(ui);
        AI ai = createAI();
        TextModelTypes.set(ai, List.of());
        JoiAIDialog dialog = new JoiAIDialog(ai);
        dialog.create();
        assertThat(dialog.getTypesBox().isVisible()).isFalse();
        assertThat(dialog.getPrivateBox().isVisible()).isFalse();
        assertThat(dialog.getTypesBox().getValue()).containsExactly(TextLLMType.CHAT);
    }
}
