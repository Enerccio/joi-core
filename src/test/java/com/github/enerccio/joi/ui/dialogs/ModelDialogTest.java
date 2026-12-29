package com.github.enerccio.joi.ui.dialogs;

import com.github.enerccio.joi.domain.bodies.MaterialColor;
import com.github.enerccio.joi.domain.bodies.ColorGroup;
import com.github.enerccio.joi.domain.bodies.ModelFileException;
import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.bodies.UnityFixtures;
import com.github.enerccio.joi.domain.collections.ModelFormat;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.service.ResourceService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The model dialog: a new model is stored once it has a name or a file; an upload becomes a resource of the user linked
 * to the model, and a new upload replaces it; a file that is no model is refused and removed.
 */
class ModelDialogTest extends PlatformTestBase {

    @Autowired
    private ModelService modelService;
    @Autowired
    private ResourceService resourceService;

    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    private ModelDialog dialog(Model model) throws Exception {
        ModelDialog dialog = new ModelDialog(model);
        dialog.create();
        return dialog;
    }

    private File upload(String fileName, byte[] content) throws Exception {
        File file = ModelFiles.uploadFile(modelService.uploadFolder(), fileName);
        Files.write(file.toPath(), content);
        return file;
    }

    @Test
    void aNewModelIsStoredOnlyOnceItHasANameOrAFile() throws Exception {
        ModelDialog dialog = dialog(new Model());
        dialog.getNameField().setValue("  ");
        assertThat(modelService.findAllByName()).isEmpty();

        dialog.getNameField().setValue("Ryuu");
        assertThat(modelService.findAllByName()).extracting(Model::getName).containsExactly("Ryuu");
        assertThat(dialog.getModel().getFormat()).isNull();
    }

    @Test
    void anUploadBecomesTheModelsResourceAndANewOneReplacesIt() throws Exception {
        ModelDialog dialog = dialog(new Model());
        File first = upload("Ryuu.vrm", "glTF-first".getBytes());
        dialog.uploadedForTest(first, "Ryuu.vrm");

        Model model = modelService.find(dialog.getModel().getId());
        assertThat(model.getName()).isEqualTo("Ryuu");
        assertThat(model.getFormat()).isEqualTo(ModelFormat.VRM);
        assertThat(model.getMainFile()).isNull();
        assertThat(model.getFileName()).isEqualTo("Ryuu.vrm");
        assertThat(model.getFileSize()).isEqualTo(10L);
        assertThat(modelService.file(model)).hasContent("glTF-first");
        Resource firstResource = resourceService.find(model.getResource().getId());
        assertThat(firstResource.getClazz()).isEqualTo(Model.class.getName());
        assertThat(firstResource.getObjectId()).isEqualTo(model.getId());
        assertThat(firstResource.getMimeType()).isEqualTo("model/gltf-binary");

        File zip = ModelFiles.uploadFile(modelService.uploadFolder(), "pack.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            for (String name : new String[]{"pack/body.fbx", "pack/textures/T_Body.png"}) {
                out.putNextEntry(new ZipEntry(name));
                out.write(1);
                out.closeEntry();
            }
        }
        dialog.uploadedForTest(zip, "pack.zip");
        model = modelService.find(model.getId());
        assertThat(model.getName()).isEqualTo("Ryuu");
        assertThat(model.getFormat()).isEqualTo(ModelFormat.FBX);
        assertThat(model.getMainFile()).isEqualTo("pack/body.fbx");
        assertThat(model.getFileCount()).isEqualTo(2);
        assertThat(resourceService.find(firstResource.getId()).isDeleted()).isTrue();
    }

    @Test
    void aRefusedFileSaysWhyAndIsRemoved() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("packages");
        byte[] noise = new byte[200_000];
        new java.util.Random(1).nextBytes(noise);
        String guid = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1";
        byte[] avatar = Files.readAllBytes(UnityFixtures.unityPackage(dir.resolve("a").toFile(),
                new UnityFixtures.Asset(guid, "Assets/Avatar.fbx", noise, UnityFixtures.meta(guid))).toPath());
        byte[] shader = Files.readAllBytes(UnityFixtures.unityPackage(dir.resolve("b").toFile(),
                new UnityFixtures.Asset(guid, "Assets/Toon.shader", new byte[5], UnityFixtures.meta(guid))).toPath());

        assertThat(modelService.attach(new Model(), upload("Avatar.unitypackage", avatar), "Avatar.unitypackage").getMainFile()).isEqualTo("Assets/Avatar.fbx");
        // an upload of a file that was still being downloaded
        refused("Avatar.unitypackage", java.util.Arrays.copyOf(avatar, avatar.length / 2), ModelFileException.Reason.UNREADABLE);
        refused("Avatar.unitypackage", new byte[0], ModelFileException.Reason.UNREADABLE);
        refused("Avatar.zip", "not a zip".getBytes(), ModelFileException.Reason.UNREADABLE);
        refused("Toon.unitypackage", shader, ModelFileException.Reason.NO_MODEL_INSIDE);
        refused("notes.txt", "x".getBytes(), ModelFileException.Reason.NOT_A_MODEL);
    }

    private void refused(String name, byte[] content, ModelFileException.Reason reason) throws Exception {
        File file = upload(name, content);
        assertThatThrownBy(() -> modelService.attach(new Model(), file, name))
                .isInstanceOfSatisfying(ModelFileException.class, e -> assertThat(e.reason()).isEqualTo(reason));
        assertThat(file).doesNotExist();
    }

    @Test
    void anUploadedVrmShowsWhatItCanDoAndItsTogglesAreNamed() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("vrm");
        File source = com.github.enerccio.joi.domain.bodies.UnityFixtures.glb(dir.resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Headgear", "mesh": 0}],
                 "meshes": [{"extras": {"targetNames": ["Hide Halo"]}, "primitives": [{}]}],
                 "extensions": {"VRMC_vrm": {"humanoid": {"humanBones": {"hips": {}}},
                   "expressions": {"preset": {"happy": {"morphTargetBinds": [{}]}}}}}}
                """);
        File file = upload("Mira.vrm", Files.readAllBytes(source.toPath()));
        ModelDialog dialog = dialog(new Model());
        dialog.uploadedForTest(file, "Mira.vrm");

        Model model = modelService.find(dialog.getModel().getId());
        assertThat(model.getCapabilities()).contains("happy", "Hide Halo");
        assertThat(dialog.getToggleRows().getComponentCount()).isEqualTo(2);

        // the second row is the halo: renamed, it is stored; set back to its default name, it is forgotten
        com.vaadin.flow.component.textfield.TextField halo = (com.vaadin.flow.component.textfield.TextField)
                ((com.vaadin.flow.component.orderedlayout.HorizontalLayout) dialog.getToggleRows().getComponentAt(1)).getComponentAt(1);
        assertThat(halo.getValue()).isEqualTo("halo");
        halo.setValue("angel ring");
        assertThat(modelService.find(model.getId()).getCapabilityNames()).isEqualTo(java.util.Map.of("key:Headgear/Hide Halo", "angel ring"));
        halo.setValue("halo");
        assertThat(modelService.find(model.getId()).getCapabilityNames()).isEmpty();
    }

    @Test
    void aRemovedPartGoesWithItsPartsAndCanBePutBack() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("vrm");
        File source = com.github.enerccio.joi.domain.bodies.UnityFixtures.glb(dir.resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Body", "mesh": 1}, {"name": "Headgear", "mesh": 0}],
                 "meshes": [{"extras": {"targetNames": ["Hide Halo"]}, "primitives": [{}]}, {"primitives": [{}]}],
                 "extensions": {"VRMC_vrm": {}}}
                """);
        ModelDialog dialog = dialog(new Model());
        dialog.uploadedForTest(upload("Mira.vrm", Files.readAllBytes(source.toPath())), "Mira.vrm");
        assertThat(dialog.getToggleRows().getComponentCount()).isEqualTo(3);
        assertThat(dialog.getRemovedToggles().getComponentCount()).isZero();

        ((com.vaadin.flow.component.button.Button) ((com.vaadin.flow.component.orderedlayout.HorizontalLayout) dialog.getToggleRows().getComponentAt(1))
                .getComponentAt(4)).click();
        Model model = modelService.find(dialog.getModel().getId());
        assertThat(model.getRemovedToggles()).containsExactly("mesh:Headgear");
        // the halo is part of it: only the body is left, and one button puts both back
        assertThat(dialog.getToggleRows().getComponentCount()).isEqualTo(1);
        assertThat(dialog.getRemovedToggles().getComponentCount()).isEqualTo(1);

        ((com.vaadin.flow.component.button.Button) dialog.getRemovedToggles().getComponentAt(0)).click();
        assertThat(modelService.find(model.getId()).getRemovedToggles()).isEmpty();
        assertThat(dialog.getToggleRows().getComponentCount()).isEqualTo(3);
        assertThat(dialog.getRemovedToggles().getComponentCount()).isZero();
    }

    @Test
    void aFileThatIsNoModelIsRefusedAndRemoved() throws Exception {
        ModelDialog dialog = dialog(new Model());
        File file = upload("notes.txt", "hello".getBytes());
        dialog.uploadedForTest(file, "notes.txt");
        assertThat(file).doesNotExist();
        assertThat(modelService.findAllByName()).isEmpty();
    }

    @Test
    void materialsAreColouredAloneOrTogetherAndTheColoursAreStored() throws Exception {
        File source = UnityFixtures.glb(Files.createTempDirectory("vrm").resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Body", "mesh": 0}], "materials": [{"name": "Hair"}, {"name": "Tail"}, {"name": "Eyes", "emissiveFactor": [1, 1, 1]}],
                 "meshes": [{"primitives": [{"material": 0}, {"material": 1}, {"material": 2}]}], "extensions": {"VRMC_vrm": {}}}""");
        ModelDialog dialog = dialog(new Model());
        dialog.uploadedForTest(upload("Mira.vrm", Files.readAllBytes(source.toPath())), "Mira.vrm");
        var panel = dialog.getColorsPanel();
        assertThat(panel.rowIds()).containsExactly("Eyes", "Hair", "Tail");

        panel.setColor("Hair", color -> color.withHue(90.0));
        Model stored = modelService.find(dialog.getModel().getId());
        MaterialColor turned = MaterialColor.NONE.withHue(90.0);
        assertThat(stored.colorMap()).containsExactly(java.util.Map.entry("Hair", turned));

        // a group is one row, and who joins it takes its colour
        stored.setColorGroups(ColorGroup.toJson(java.util.List.of(new ColorGroup("g1", "Fur", java.util.List.of("Hair", "Tail")))));
        dialog = dialog(modelService.save(stored));
        panel = dialog.getColorsPanel();
        assertThat(panel.rowIds()).containsExactly("g1", "Eyes");
        panel.setColor("g1", color -> color.withTint("#ff0000"));
        MaterialColor both = turned.withTint("#ff0000");
        assertThat(modelService.find(stored.getId()).colorMap()).isEqualTo(java.util.Map.of("Hair", both, "Tail", both));
        panel.reset("g1");
        assertThat(modelService.find(stored.getId()).getColors()).isNull();
    }
}
