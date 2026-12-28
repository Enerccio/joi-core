package com.github.enerccio.joi.domain.bodies;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** The converter of the command line: its arguments, the settings of a report, and its exit codes. */
class ConvertModelTest {

    @TempDir
    Path dir;

    @Test
    void theSettingsOfAReportReachTheConverter() throws Exception {
        Path blender = dir.resolve("blender.sh");
        Files.writeString(blender, "#!/bin/sh\necho no\nexit 3\n");
        blender.toFile().setExecutable(true);
        Path fbx = Files.write(dir.resolve("Mira.fbx"), new byte[16]);
        Path settings = Files.writeString(dir.resolve("settings.json"),
                "{\"name\":\"Mira\",\"maxTextureSize\":1024,\"removeMeshes\":[\"Gun\"],\"dropShapeKeyParts\":[\"Fangs\"],\"bakeShapeKeys\":{\"Body\":[\"Slim\"]}}");
        Path work = dir.resolve("work");
        // Blender fails, the config it got stays in the work folder
        assertThat(ConvertModel.run("--settings", settings.toString(), "--remove-mesh", "Hat", "--work", work.toString(),
                "--blender", blender.toString(), fbx.toString())).isEqualTo(1);
        assertThat(Files.readString(work.resolve("config.json")))
                .contains("\"maxTextureSize\":1024", "\"removeMeshes\":[\"Gun\",\"Hat\"]", "\"dropShapeKeyParts\":[\"Fangs\"]", "\"Body\":[\"Slim\"]");
    }

    @Test
    void wrongArgumentsAreToldApart() throws Exception {
        assertThat(ConvertModel.run()).isEqualTo(2);
        assertThat(ConvertModel.run("--nothing", "x")).isEqualTo(2);
        assertThat(ConvertModel.run(dir.resolve("missing.fbx").toString())).isEqualTo(2);
        assertThat(ConvertModel.run(Files.write(dir.resolve("a.txt"), new byte[1]).toString())).isEqualTo(1);
    }
}
