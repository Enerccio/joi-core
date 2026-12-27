package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.BodyCamera;
import com.github.enerccio.joi.domain.service.BodyCamera.Framing;
import com.github.enerccio.joi.domain.service.BodyCamera.Shot;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.joi.domain.service.impl.BodyCameraImpl;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Photos of a body with a stand-in for the browser: a script that gets what the page would and posts what it is told. */
class BodyCameraTest extends PlatformTestBase {

    @TempDir
    private Path folder;
    @Autowired
    private BodyCameraImpl camera;
    @Autowired
    private JoiService joiService;
    @Autowired
    private ModelService modelService;
    @Autowired
    private BodyService bodyService;
    @Autowired
    private AnimationPackService packService;

    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
    }

    @AfterEach
    void tearDown() {
        camera.setPage(null);
        camera.setBrowser(null);
    }

    private void browser(String script) throws Exception {
        Files.writeString(folder.resolve("photo.html"), "the page");
        File browser = folder.resolve("browser").toFile();
        Files.writeString(browser.toPath(), "#!/bin/sh\nfor url; do :; done\nroot=\"${url%photo.html}\"\ncd '" + folder + "'\n" + script);
        assertThat(browser.setExecutable(true)).isTrue();
        camera.setPage(folder.toString());
        camera.setBrowser(browser.getPath());
    }

    private Shot shot(Body body) throws Exception {
        return new Shot(body, null, packService.findAllByName().getFirst(), "happy", Framing.HALF, 50, 0);
    }

    @Test
    void thePageGetsHerModelAndThePictureComesBack() throws Exception {
        assertThat(camera.ready()).as("no page").isFalse();
        assertThat(camera.shows(null)).isFalse();
        Body body = TestCharacter.embody(joi, modelService, bodyService, packService);
        assertThat(camera.shows(body)).isTrue();
        assertThatThrownBy(() -> camera.take(shot(body))).isInstanceOf(IllegalStateException.class);

        browser("""
                curl -s "$url" > page
                curl -s "${root}request.json" > request
                curl -s "${root}model.vrm" > model
                curl -s -o /dev/null -w '%{http_code}' --path-as-is "${root}../../../etc/hosts" > outside
                curl -s -o /dev/null -w '%{http_code}' "$(echo "$root" | sed 's#[^/]*/$##')request.json" > stranger
                printf 'a picture' | curl -s --data-binary @- "${root}photo"
                sleep 30
                """);
        assertThat(camera.ready()).isTrue();
        long start = System.currentTimeMillis();
        File photo = camera.take(shot(body));
        assertThat(System.currentTimeMillis() - start).as("the browser is ended, not waited for").isLessThan(20_000);
        assertThat(photo).hasContent("a picture");
        assertThat(photo.delete()).isTrue();
        assertThat(folder.resolve("page")).hasContent("the page");
        assertThat(folder.resolve("model")).hasSameBinaryContentAs(modelService.bodyFile(modelService.find(body.getModel().getId())).toPath());
        assertThat(folder.resolve("outside")).hasContent("404");
        assertThat(folder.resolve("stranger")).hasContent("404");
        JsonObject request = JsonParser.parseString(Files.readString(folder.resolve("request"))).getAsJsonObject();
        assertThat(request.get("expression").getAsString()).isEqualTo("happy");
        assertThat(request.getAsJsonArray("toggles")).isNotEmpty();
        assertThat(request.getAsJsonObject("photo").get("framing").getAsString()).isEqualTo("half");
        assertThat(request.getAsJsonObject("photo").get("angle").getAsInt()).isEqualTo(50);
    }

    @Test
    void whatGoesWrongIsSaid() throws Exception {
        Body body = TestCharacter.embody(joi, modelService, bodyService, packService);
        browser("printf 'no WebGL' | curl -s --data-binary @- \"${root}error\"\nsleep 30\n");
        assertThatThrownBy(() -> camera.take(shot(body))).isInstanceOf(IllegalStateException.class).hasMessageContaining("no WebGL");
        browser("echo missing library; exit 3\n");
        assertThatThrownBy(() -> camera.take(shot(body))).isInstanceOf(IllegalStateException.class).hasMessageContaining("missing library");
    }
}
