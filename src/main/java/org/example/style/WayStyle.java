package org.example.style;

/**
 * How a way is drawn.
 *
 * @param r         Red, 0-1.
 * @param g         Green, 0-1.
 * @param b         Blue, 0-1.
 * @param layer     Draw layer; higher layers sit above lower ones (see WayStyles.LAYER_*).
 * @param lineWidth Width in world metres when the way is an open line (roads, rivers...).
 */
public record WayStyle(float r, float g, float b, int layer, float lineWidth) {

    public WayStyle withLineWidth(float width) {
        return new WayStyle(r, g, b, layer, width);
    }

    public WayStyle withLayer(int newLayer) {
        return new WayStyle(r, g, b, newLayer, lineWidth);
    }
}
