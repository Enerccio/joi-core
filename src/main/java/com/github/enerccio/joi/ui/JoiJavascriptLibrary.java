package com.github.enerccio.joi.ui;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.splitlayout.SplitLayout;

/**
 * The JavaScript Joi runs in the browser from the server side (the platform's own is its {@code JavascriptLibrary}).
 * Every method wraps one script.
 */
public final class JoiJavascriptLibrary {

    private JoiJavascriptLibrary() {
    }

    /**
     * Names the column that is the title of a row where the table is shown as cards, in a window as narrow as a phone ({@code joi-phone.js} reads the
     * attribute). Without it the title is the first column that has a header.
     */
    public static void phoneTitle(Grid<?> grid, String header) {
        grid.getElement().setAttribute("phone-title", header);
    }

    /**
     * Keeps where the user left the divider of a split in the browser ({@code localStorage}, under the key) and puts
     * it back there when the split is shown again. A position kept that is out of range is ignored.
     */
    public static void rememberSplit(SplitLayout split, String storageKey) {
        split.getElement().executeJs("try { return localStorage.getItem($0) || ''; } catch (e) { return ''; }", storageKey)
                .then(String.class, kept -> {
                    try {
                        double position = Double.parseDouble(kept);
                        if (position >= 10 && position <= 90) {
                            split.setSplitterPosition(position);
                        }
                    } catch (NumberFormatException e) {
                        // nothing kept yet
                    }
                });
        split.addSplitterDragEndListener(e -> {
            Double position = split.getSplitterPosition();
            if (position != null) {
                split.getElement().executeJs("try { localStorage.setItem($0, $1); } catch (e) {}", storageKey,
                        String.valueOf(Math.round(position * 10) / 10.0));
            }
        });
    }

    /**
     * Images pasted into the field (from the clipboard) or dropped on it go to the upload component, as if they were chosen: it uploads them.
     * A paste of text is left alone.
     */
    public static void takeImages(Component field, Component upload) {
        field.getElement().executeJs("""
                const upload = $0;
                const take = (files, event) => {
                    const images = Array.from(files || []).filter(f => f.type && f.type.startsWith('image/'));
                    if (images.length > 0) {
                        event.preventDefault();
                        upload.uploadFiles(images);
                    }
                };
                this.addEventListener('paste', e => take(e.clipboardData && e.clipboardData.files, e), true);
                this.addEventListener('dragover', e => { if (e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files')) { e.preventDefault(); } });
                this.addEventListener('drop', e => take(e.dataTransfer && e.dataTransfer.files, e), true);
                """, upload.getElement());
    }

    /**
     * Files dropped on the field go to the upload, and pasted ones: with words in the clipboard only the images (a copied part of a table comes as
     * words, too), unless the words are just the names or paths of the files, which a file manager adds.
     */
    public static void takeFiles(Component field, Component upload) {
        field.getElement().executeJs("""
                const upload = $0;
                const take = (files, event) => {
                    if (files.length > 0) {
                        event.preventDefault();
                        upload.uploadFiles(files);
                    }
                };
                this.addEventListener('paste', e => {
                    const data = e.clipboardData;
                    const files = Array.from((data && data.files) || []);
                    const lines = ((data && data.getData('text/plain')) || '').split(/[\\r\\n]+/).map(l => l.trim()).filter(l => l);
                    const last = line => { const name = line.split('/').pop().split('\\\\').pop(); try { return decodeURIComponent(name); } catch (x) { return name; } };
                    const words = lines.some(line => !files.some(f => f.name === line || f.name === last(line)));
                    take(words ? files.filter(f => f.type && f.type.startsWith('image/')) : files, e);
                }, true);
                this.addEventListener('dragover', e => { if (e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files')) { e.preventDefault(); } });
                this.addEventListener('drop', e => take(Array.from((e.dataTransfer && e.dataTransfer.files) || []), e), true);
                """, upload.getElement());
    }

    /** A shift-click on the component doesn't select the page's text (it checks a range of messages instead). */
    public static void noShiftSelect(Component component) {
        component.getElement().executeJs("this.addEventListener('mousedown', e => { if (e.shiftKey) { e.preventDefault(); } });");
    }
}
