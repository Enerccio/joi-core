package com.github.enerccio.joi.domain.bodies;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Unity material ({@code .mat}, Unity's YAML) for the converter: its name, the textures of its properties
 * (resolved from GUIDs to paths), and the few colors and numbers MToon can use. Works for Poiyomi and lilToon as well
 * as the standard shader, since they share the property names that matter ({@code _MainTex}, {@code _BumpMap},
 * {@code _EmissionMap}, {@code _Mode}, {@code _Cutoff}, {@code _Cull}).
 */
final class UnityMaterial {

    /** The numbers the converter reads; a Poiyomi material has hundreds. */
    private static final Set<String> FLOATS = Set.of("_Mode", "_Cutoff", "_EnableEmission", "_EmissionStrength", "_Cull",
            "_AlphaForceOpaque", "_MainAlphaMaskMode", "_AlphaMaskBlendStrength", "_AlphaMaskValue", "_AlphaMaskInvert", "_AlphaMaskMode",
            "_AlphaMaskScale", "_TransparentMode", "_MainColorAdjustToggle", "_MainHueShiftToggle", "_MainHueShift", "_Saturation",
            "_MainBrightness", "_EmissionHueShiftEnabled", "_EmissionHueShift");
    private static final Set<String> COLORS = Set.of("_Color", "_EmissionColor", "_MainTexHSVG");

    /**
     * lilToon is a shader for each kind of transparency, so a material tells it by the GUID of its shader (the .meta files of its repository),
     * and what it has in {@code _Mode} is left from another shader: opaque, cut-out, transparent. The last is the one with a property for it.
     */
    private static final Set<String> LILTOON_OPAQUE = Set.of("df12117ecd77c31469c224178886498e",
            "efa77a80ca0344749b4f19fdd5891cbe",
            "fba17785d6b2c594ab6c0303c834da65",
            "3eef4aee6ba0de047b0d40409ea2891c",
            "c6d605ee23b18fc46903f38c67db701f",
            "381af8ba8e1740a41b9768ccfb0416c2",
            "583a88005abb81a4ebbce757b4851a0d");
    private static final Set<String> LILTOON_CUTOUT = Set.of("85d6126cae43b6847aff4b13f4adb8ec",
            "3b4aa19949601f046a20ca8bdaee929f",
            "3b3957e6c393b114bab6f835b4ed8f5d",
            "bbfffd5515b843c41a85067191cbf687",
            "5ba517885727277409feada18effa4a6",
            "b957dce3d03ff5445ac989f8de643c7f",
            "8cf5267d397b04846856f6d3d9561da0",
            "544c75f56e9af8048b29a6ace5f52091");
    private static final Set<String> LILTOON_TRANSPARENT = Set.of("165365ab7100a044ca85fc8c33548a62",
            "3c79b10c7e0b2784aaa4c2f8dd17d55e",
            "0c762f24b85918a49812fc5690619178",
            "b269573b9937b8340b3e9e191a3ba5a8",
            "7171688840c632447b22ec14e2bdef7e",
            "6a77405f7dfdc1447af58854c7f43f39",
            "9cf054060007d784394b8b0bb703e441",
            "afa1a194f5a2fd243bda3a17bca1b36e",
            "9b0c2630b12933248922527d4507cfa9",
            "90f83c35b0769a748abba5d0880f36d5",
            "67ed0252d63362a4ab23707a720508b7",
            "7e398ea50f9b70045b1774e05b46a39f",
            "7e61dbad981ad4f43a03722155db1c6a",
            "0e3ece1bd59542743bccadb21f68318e",
            "1c12a37046f07ac4486881deaf0187ea",
            "34c2907eba944ed45a43970e0c11bcfd",
            "701268c07d37f5441b25b2cb99fae4b3",
            "82226adb1a0b8c4418f574cfdcf523da",
            "62df797f407281640a224388953448cc");
    private static final Set<String> LILTOON_MULTI = Set.of("9294844b15dca184d914a632279b24e1", "51b2dee0ab07bd84d8147601ff89e511");

    private static final Pattern SHADER = Pattern.compile("^ {2}m_Shader: \\{fileID: -?\\d+, guid: ([0-9a-f]{32})", Pattern.MULTILINE);
    private static final Pattern NAME = Pattern.compile("^ {2}m_Name: (.*)$");
    private static final Pattern PROPERTY = Pattern.compile("^ {4}- (\\w+):\\s*(.*)$");
    private static final Pattern TEXTURE = Pattern.compile("m_Texture: \\{fileID: (-?\\d+)(?:, guid: ([0-9a-f]{32}))?");
    private static final Pattern COLOR = Pattern.compile("\\{r: ([-\\d.eE]+), g: ([-\\d.eE]+), b: ([-\\d.eE]+), a: ([-\\d.eE]+)}");

    private UnityMaterial() {
    }

    /**
     * @param text    the content of the {@code .mat}
     * @param pathOf  the path of the file with a GUID, null when it is not in the source
     * @return {@code {name, textures, colors, floats, color, adjustable}} ({@code color} a {@link MaterialColor}, only when the author
     * coloured it), null when the text is not a material
     */
    static Map<String, Object> parse(String text, Function<String, String> pathOf) {
        if (!text.contains("\nMaterial:")) {
            return null;
        }
        String name = null;
        Map<String, String> textures = new LinkedHashMap<>();
        Map<String, List<Double>> colors = new LinkedHashMap<>();
        Map<String, Double> floats = new LinkedHashMap<>();
        String section = null;
        String textureProperty = null;
        for (String line : text.split("\r?\n")) {
            Matcher matcher = NAME.matcher(line);
            if (matcher.matches() && name == null) {
                name = matcher.group(1).strip();
                continue;
            }
            String trimmed = line.strip();
            if (line.startsWith("    m_") && !line.startsWith("     ")) {
                int colon = trimmed.indexOf(':');
                section = colon < 0 ? trimmed : trimmed.substring(0, colon);
                textureProperty = null;
                continue;
            }
            matcher = PROPERTY.matcher(line);
            if (matcher.matches()) {
                String property = matcher.group(1);
                String value = matcher.group(2).strip();
                textureProperty = null;
                if ("m_TexEnvs".equals(section)) {
                    textureProperty = property;
                } else if ("m_Floats".equals(section) && FLOATS.contains(property)) {
                    try {
                        floats.put(property, Double.parseDouble(value));
                    } catch (NumberFormatException e) {
                        // not a number: left out
                    }
                } else if ("m_Colors".equals(section) && COLORS.contains(property)) {
                    Matcher color = COLOR.matcher(value);
                    if (color.find()) {
                        try {
                            List<Double> rgba = new ArrayList<>();
                            for (int i = 1; i <= 4; i++) {
                                rgba.add(Double.parseDouble(color.group(i)));
                            }
                            colors.put(property, rgba);
                        } catch (NumberFormatException e) {
                            // not numbers ("1e"): left out, like a float that is not one
                        }
                    }
                }
                continue;
            }
            if (textureProperty != null) {
                matcher = TEXTURE.matcher(trimmed);
                if (matcher.find()) {
                    String path = matcher.group(2) == null || "0".equals(matcher.group(1)) ? null : pathOf.apply(matcher.group(2));
                    if (path != null) {
                        textures.put(textureProperty, path);
                    }
                    textureProperty = null;
                }
            }
        }
        if (name == null) {
            return null;
        }
        Matcher shader = SHADER.matcher(text);
        boolean lilToon = shader.find() && isLilToon(shader.group(1));
        if (lilToon) {
            asPoiyomi(shader.group(1), floats);
        }
        Map<String, Object> material = new LinkedHashMap<>();
        material.put("name", name);
        material.put("textures", textures);
        material.put("colors", colors);
        material.put("floats", floats);
        MaterialColor color = lilToon ? lilToonColor(colors.get("_MainTexHSVG")) : poiyomiColor(floats, textures);
        if (!color.isNone()) {
            material.put("color", color);
        }
        material.put("adjustable", lilToon ? !color.isNone() : on(floats, "_MainHueShiftToggle") || on(floats, "_EmissionHueShiftEnabled"));
        return material;
    }

    private static boolean isLilToon(String shader) {
        return LILTOON_OPAQUE.contains(shader) || LILTOON_CUTOUT.contains(shader) || LILTOON_TRANSPARENT.contains(shader) || LILTOON_MULTI.contains(shader);
    }

    private static boolean on(Map<String, Double> floats, String property) {
        return floats.getOrDefault(property, 0.0) != 0;
    }

    /** lilToon's colour correction, a vector: the hue in turns, the saturation, the brightness (and a gamma, left out). */
    private static MaterialColor lilToonColor(List<Double> hsvg) {
        return hsvg == null ? MaterialColor.NONE : new MaterialColor(degrees(hsvg.get(0)), hsvg.get(1), hsvg.get(2), null, null);
    }

    /**
     * Poiyomi's colour adjustments: the hue shift in turns, the saturation and the brightness counted from 0. With a mask they are for
     * a part of the material only, so the whole of it is left as it comes.
     */
    private static MaterialColor poiyomiColor(Map<String, Double> floats, Map<String, String> textures) {
        boolean masked = textures.containsKey("_MainColorAdjustTexture");
        // the older versions have the hue shift without the switch of the whole section
        boolean adjusts = !masked && floats.getOrDefault("_MainColorAdjustToggle", 1.0) != 0;
        boolean values = adjusts && floats.containsKey("_MainColorAdjustToggle");
        return new MaterialColor(adjusts && on(floats, "_MainHueShiftToggle") ? degrees(floats.getOrDefault("_MainHueShift", 0.0)) : null,
                values ? 1 + floats.getOrDefault("_Saturation", 0.0) : null, values ? 1 + floats.getOrDefault("_MainBrightness", 0.0) : null, null,
                on(floats, "_EmissionHueShiftEnabled") ? degrees(floats.getOrDefault("_EmissionHueShift", 0.0)) : null);
    }

    /** Turns in degrees, the shorter way round. */
    private static double degrees(double turns) {
        double degrees = (turns - Math.floor(turns)) * 360;
        return degrees > 180 ? degrees - 360 : degrees;
    }

    /** Says the transparency of a lilToon material in the properties of Poiyomi, which the converter reads. */
    private static void asPoiyomi(String shader, Map<String, Double> floats) {
        double mode;
        if (LILTOON_OPAQUE.contains(shader)) {
            mode = 0;
        } else if (LILTOON_CUTOUT.contains(shader)) {
            mode = 1;
        } else if (LILTOON_TRANSPARENT.contains(shader)) {
            mode = 2;
        } else if (LILTOON_MULTI.contains(shader)) {
            mode = Math.min(floats.getOrDefault("_TransparentMode", 0.0), 2);
        } else {
            return;
        }
        floats.put("_Mode", mode);
        floats.put("_MainAlphaMaskMode", floats.getOrDefault("_AlphaMaskMode", 0.0));
        floats.put("_AlphaMaskBlendStrength", floats.getOrDefault("_AlphaMaskScale", 1.0));
        floats.remove("_AlphaMaskInvert");
        floats.remove("_AlphaForceOpaque");
    }
}
