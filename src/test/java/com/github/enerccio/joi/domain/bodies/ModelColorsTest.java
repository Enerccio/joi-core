package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.protocol.http.BodyColor;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The colours of a model's materials: what is stored of one, the layers, the materials of a file, and what a Unity material says. */
class ModelColorsTest {

    private static Map<String, Object> unity(String shader, String floats, String colors, String textures) {
        return UnityMaterial.parse("%YAML 1.1\nMaterial:\n  m_Name: Hair\n  m_Shader: {fileID: 4800000, guid: " + shader + ", type: 3}\n    m_TexEnvs:\n" + textures
                + "    m_Floats:\n" + floats + "    m_Colors:\n" + colors, guid -> "a.png");
    }

    @Test
    void whatChangesNothingIsNotKeptAndValuesStayInTheirRange() {
        assertThat(new MaterialColor(0.0, 1.0, 1.0, "#FFFFFF", -0.0001)).isEqualTo(MaterialColor.NONE);
        MaterialColor color = new MaterialColor(500.0, -1.0, Double.NaN, " #FF8800 ", 10.0);
        assertThat(color).isEqualTo(new MaterialColor(180.0, 0.0, null, "#ff8800", 10.0));
        assertThat(new MaterialColor(null, null, null, "red; x", null).isNone()).isTrue();

        Map<String, MaterialColor> colors = ModelColors.fromJson("{\"Hair\": {\"hue\": 90}, \"Eyes\": {}, \"Skin\": null}");
        assertThat(colors).containsExactly(Map.entry("Hair", MaterialColor.NONE.withHue(90.0)), Map.entry("Eyes", MaterialColor.NONE));
        assertThat(ModelColors.fromJson(ModelColors.toJson(colors))).isEqualTo(colors);
        assertThat(ModelColors.fromJson("nonsense")).isEmpty();
    }

    @Test
    void theUsersColoursAreOverTheAuthorsAndAsItComesHidesThem() {
        Model model = new Model();
        model.setConversionReport("""
                {"materials": [{"name": "Hair", "color": {"hue": 40}, "adjustable": true}, {"name": "Coat", "color": {"hue": -20}}, {"name": "Skin"}]}""");
        assertThat(ModelColors.wire(ModelColors.of(model))).containsExactly(new BodyColor("Hair", 40, 1, 1, null, 0), new BodyColor("Coat", -20, 1, 1, null, 0));
        model.setColorMap(Map.of("Hair", MaterialColor.NONE, "Skin", MaterialColor.NONE.withTint("#ff0000")));
        assertThat(ModelColors.wire(ModelColors.of(model))).containsExactly(new BodyColor("Coat", -20, 1, 1, null, 0), new BodyColor("Skin", 0, 1, 1, "#ff0000", 0));
    }

    @Test
    void theMaterialsAreReadFromTheFileOfAnyModel() throws Exception {
        File file = UnityFixtures.glb(Files.createTempDirectory("vrm").resolve("m.vrm").toFile(), """
                {"materials": [{"name": "Skin"}, {"name": "Eyes", "emissiveFactor": [0, 0.5, 0]}, {"name": "Unused"}, {"name": "Hair", "emissiveFactor": [0, 0, 0]}],
                 "meshes": [{"primitives": [{"material": 0}, {"material": 1}, {}]}, {"primitives": [{"material": 3}]}]}""");
        Model model = new Model();
        assertThat(ModelColors.materials(model, file)).containsExactly(new ModelColors.Material("Eyes", true, false),
                new ModelColors.Material("Hair", false, false), new ModelColors.Material("Skin", false, false));
        // what the author made adjustable comes first
        model.setConversionReport("{\"materials\": [{\"name\": \"Skin\", \"adjustable\": true}]}");
        assertThat(ModelColors.materials(model, file)).extracting(ModelColors.Material::name).containsExactly("Skin", "Eyes", "Hair");
        assertThat(ModelColors.materials(model, null)).isEmpty();
    }

    @Test
    void theAuthorsColoursAreReadFromTheUnityMaterial() {
        String poiyomi = "0123456789abcdef0123456789abcdef";
        String shift = "    - _MainColorAdjustToggle: 1\n    - _MainHueShiftToggle: 1\n    - _MainHueShift: 0.75\n    - _Saturation: 0.5\n    - _MainBrightness: -0.2\n";
        assertThat(unity(poiyomi, shift, "", "")).containsEntry("color", new MaterialColor(-90.0, 1.5, 0.8, null, null)).containsEntry("adjustable", true);
        // switched off, or for a part of the material only
        assertThat(unity(poiyomi, shift.replace("AdjustToggle: 1", "AdjustToggle: 0"), "", "")).doesNotContainKey("color");
        assertThat(unity(poiyomi, shift, "", "    - _MainColorAdjustTexture:\n        m_Texture: {fileID: 2800000, guid: " + poiyomi + ", type: 3}\n"))
                .doesNotContainKey("color").containsEntry("adjustable", true);
        assertThat(unity(poiyomi, "    - _EmissionHueShiftEnabled: 1\n    - _EmissionHueShift: 0.25\n", "", "")).containsEntry("color", MaterialColor.NONE.withGlow(90.0));
        assertThat(unity(poiyomi, "    - _Cull: 0\n", "", "")).doesNotContainKey("color").containsEntry("adjustable", false);
        String hsvg = "    - _MainTexHSVG: {r: 0.1, g: 1.2, b: 1, a: 1}\n";
        assertThat(unity("df12117ecd77c31469c224178886498e", shift, hsvg, "")).containsEntry("color", new MaterialColor(36.0, 1.2, null, null, null));
        assertThat(unity(poiyomi, "", hsvg, "")).doesNotContainKey("color");
    }
}
