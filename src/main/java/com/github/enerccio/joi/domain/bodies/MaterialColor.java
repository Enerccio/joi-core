package com.github.enerccio.joi.domain.bodies;

import org.apache.commons.lang3.StringUtils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * How a material of a model is coloured over its own textures: what the sliders of a model, a body or an outfit say. The
 * viewer turns the hue, then the saturation and the brightness, then multiplies with the tint.
 * <p>
 * A value that changes nothing is null, so two colours that look the same are equal and little is stored.
 *
 * @param hue        degrees the hue is turned by, -180 to 180; null for 0
 * @param saturation 0 (grey) to 2, null for 1
 * @param brightness 0 (black) to 2, null for 1
 * @param tint       the colour it is multiplied with, {@code #rrggbb}; null for none (white). It colours white and grey,
 *                   which have no hue to turn
 * @param glow       degrees the hue of what glows is turned by, -180 to 180; null for 0
 */
public record MaterialColor(Double hue, Double saturation, Double brightness, String tint, Double glow) {

    private static final Pattern TINT = Pattern.compile("#[0-9a-f]{6}");

    /** The material as it comes. */
    public static final MaterialColor NONE = new MaterialColor(null, null, null, null, null);

    public MaterialColor {
        hue = value(hue, -180, 180, 0);
        saturation = value(saturation, 0, 2, 1);
        brightness = value(brightness, 0, 2, 1);
        tint = StringUtils.strip(StringUtils.defaultString(tint)).toLowerCase(Locale.ROOT);
        tint = !TINT.matcher(tint).matches() || tint.equals("#ffffff") ? null : tint;
        glow = value(glow, -180, 180, 0);
    }

    /** The value in its range, null for the one that changes nothing. */
    private static Double value(Double value, double min, double max, double neutral) {
        if (value == null || !Double.isFinite(value)) {
            return null;
        }
        double in = Math.max(min, Math.min(max, Math.round(value * 1000) / 1000.0));
        return in == neutral ? null : in;
    }

    /** Whether the material is as it comes. */
    public boolean isNone() {
        return equals(NONE);
    }

    public double hueOrDefault() {
        return hue == null ? 0 : hue;
    }

    public double saturationOrDefault() {
        return saturation == null ? 1 : saturation;
    }

    public double brightnessOrDefault() {
        return brightness == null ? 1 : brightness;
    }

    public double glowOrDefault() {
        return glow == null ? 0 : glow;
    }

    public MaterialColor withHue(Double hue) {
        return new MaterialColor(hue, saturation, brightness, tint, glow);
    }

    public MaterialColor withSaturation(Double saturation) {
        return new MaterialColor(hue, saturation, brightness, tint, glow);
    }

    public MaterialColor withBrightness(Double brightness) {
        return new MaterialColor(hue, saturation, brightness, tint, glow);
    }

    public MaterialColor withTint(String tint) {
        return new MaterialColor(hue, saturation, brightness, tint, glow);
    }

    public MaterialColor withGlow(Double glow) {
        return new MaterialColor(hue, saturation, brightness, tint, glow);
    }
}
