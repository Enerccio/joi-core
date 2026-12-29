package com.github.enerccio.joi.protocol.http;

/**
 * How a material of a body's model is coloured over its own textures (since 1.24): the renderer turns the hue, then the
 * saturation and the brightness, then multiplies with the tint.
 *
 * @param material   the material's name in the model
 * @param hue        degrees the hue is turned by, -180 to 180; 0 for as it comes
 * @param saturation 0 (grey) to 2, 1 for as it comes
 * @param brightness 0 (black) to 2, 1 for as it comes
 * @param tint       the colour it is multiplied with, {@code #rrggbb}, null for none
 * @param glow       degrees the hue of what glows is turned by, -180 to 180
 */
public record BodyColor(String material, double hue, double saturation, double brightness, String tint, double glow) {
}
