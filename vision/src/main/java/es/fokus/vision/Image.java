package es.fokus.vision;

/**
 * Imagen RGB de 8 bits, con los canales intercalados fila a fila (r, g, b, r, g, b…).
 *
 * @param w   ancho en píxeles
 * @param h   alto en píxeles
 * @param rgb w·h·3 bytes
 */
public record Image(int w, int h, byte[] rgb) {
    public Image {
        if (rgb.length != w * h * 3) {
            throw new IllegalArgumentException("Tamaño de imagen incoherente");
        }
    }

    /** Valor (0-255) del canal c en (x, y). */
    public int at(int x, int y, int c) {
        return rgb[(y * w + x) * 3 + c] & 0xff;
    }

    /** Imagen en espejo horizontal (como se ve uno en la pantalla). */
    public Image mirrored() {
        byte[] out = new byte[rgb.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int s = (y * w + x) * 3;
                int d = (y * w + (w - 1 - x)) * 3;
                out[d] = rgb[s];
                out[d + 1] = rgb[s + 1];
                out[d + 2] = rgb[s + 2];
            }
        }
        return new Image(w, h, out);
    }

    /** Imagen redimensionada con interpolación bilineal. */
    public Image resized(int nw, int nh) {
        float[] f = ImageOps.resize(this, nw, nh);
        byte[] out = new byte[f.length];
        for (int i = 0; i < f.length; i++) {
            out[i] = (byte) Math.round(Math.max(0, Math.min(255, f[i])));
        }
        return new Image(nw, nh, out);
    }
}
