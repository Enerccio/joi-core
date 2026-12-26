package com.github.enerccio.joi.ui.settings;

import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.WorkspaceSettings;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.tabs.SettingsFieldsContributor;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.IntegerField;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/** Administration → App settings: the limits of the workspaces ({@link WorkspaceSettings}). */
@Configurable
public class WorkspaceLimitFields implements SettingsFieldsContributor.AppFields {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiAppSettingsService appSettingsService;

    private IntegerField maxFileKb;
    private IntegerField maxTotalKb;
    private IntegerField maxFiles;
    private IntegerField maxImageKb;
    private IntegerField maxArchiveKb;

    @Override
    public List<Component> create() {
        H4 title = new H4(loc.getValue(J_L.LABEL_WORKSPACE_LIMITS));
        Span help = new Span(loc.getValue(J_L.HELP_WORKSPACE_LIMITS));
        help.addClassName(CssStyles.HINT_TEXT);
        maxFileKb = limit(J_L.LABEL_WORKSPACE_MAX_FILE);
        maxTotalKb = limit(J_L.LABEL_WORKSPACE_MAX_TOTAL);
        maxFiles = limit(J_L.LABEL_WORKSPACE_MAX_FILES);
        maxImageKb = limit(J_L.LABEL_WORKSPACE_MAX_IMAGE);
        maxArchiveKb = limit(J_L.LABEL_WORKSPACE_MAX_ARCHIVE);
        return List.of(title, help, maxFileKb, maxTotalKb, maxFiles, maxImageKb, maxArchiveKb);
    }

    private IntegerField limit(J_L label) {
        IntegerField field = new IntegerField(loc.getValue(label));
        field.setMin(0);
        field.setStepButtonsVisible(true);
        field.setWidth("20em");
        return field;
    }

    /** Shows the limits as they are now (the defaults for what was never set). */
    @Override
    public void refresh() throws Exception {
        WorkspaceLimits limits = appSettingsService.part(WorkspaceSettings.class, WorkspaceSettings.DEFAULT).limits();
        maxFileKb.setValue(kilobytes(limits.maxFileBytes()));
        maxTotalKb.setValue(kilobytes(limits.maxTotalBytes()));
        maxFiles.setValue(limits.maxFiles());
        maxImageKb.setValue(kilobytes(limits.maxImageBytes()));
        maxArchiveKb.setValue(kilobytes(limits.maxArchiveBytes()));
    }

    @Override
    public void save() throws Exception {
        appSettingsService.savePart(new WorkspaceSettings(bytes(maxFileKb), bytes(maxTotalKb), number(maxFiles), bytes(maxImageKb),
                bytes(maxArchiveKb)));
    }

    private static int kilobytes(long bytes) {
        return (int) Math.min(Integer.MAX_VALUE, bytes / 1024);
    }

    private static long bytes(IntegerField field) {
        return field.getValue() == null ? 0 : field.getValue() * 1024L;
    }

    private static int number(IntegerField field) {
        return field.getValue() == null ? 0 : field.getValue();
    }

    // for tests

    public IntegerField getMaxFileKb() {
        return maxFileKb;
    }

    public IntegerField getMaxFiles() {
        return maxFiles;
    }
}
