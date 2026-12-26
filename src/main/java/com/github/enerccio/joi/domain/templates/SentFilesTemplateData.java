package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.J_L;

/**
 * The data of {@code JoiPromptField.SENT_FILES_NOTE}: the note after the words of a message the user sent files with ({@code ChatMessage.sentFiles}).
 */
public class SentFilesTemplateData extends JoiTemplateData {

    /** The paths of the files in her workspace, with commas between them. {@code {{files}}}. */
    @JoiTemplateDescription(loc = J_L.DESC_TEMPLATE_SENT_FILES)
    private String files;

    public String getFiles() {
        return files;
    }

    public void setFiles(String files) {
        this.files = files;
    }
}
