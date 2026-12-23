package dev.catarmor;

import dev.catarmor.ArmorModel.Cube;
import org.joml.Vector3d;

import java.awt.image.BufferedImage;
import java.util.List;

/** Flat 64x32 armor texture and item icon, drawn by casting rays at the 3D model. */
final class FlatArmor {
    private FlatArmor() {
    }

    private static final double FAR = 200;

    /** The author's own layer when it covers this piece, otherwise a generated one. Never empty. */
    static BufferedImage layer(ArmorModel model, Piece piece) {
        BufferedImage own = model.image(piece.flatName);
        if (own != null && own.getWidth() == own.getHeight() * 2 && covers(own, piece)) return own;
        BufferedImage out = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        if (piece.bones[0] != null) box(model, out, model.cubes(piece.bones[0]), 16, 16, -4, 12, 8);
        if (piece == Piece.CHESTPLATE) box(model, out, model.cubes(piece.bones[1]), 40, 16, 4, 12, 4);
        else box(model, out, model.cubes(piece.bones[1]), 0, 16, 0, 0, 4);
        if (!covers(out, piece)) fill(model, out, piece);
        return out;
    }

    private static boolean covers(BufferedImage image, Piece piece) {
        int scale = image.getWidth() / 64;
        if (scale < 1) return false;
        for (int y = 16 * scale; y < 32 * scale; y++) {
            for (int x = 0; x < 56 * scale; x++) {
                if (belongs(x / scale, piece) && image.getRGB(x, y) >>> 24 >= Tracer.SOLID) return true;
            }
        }
        return false;
    }

    private static boolean belongs(int u, Piece piece) {
        return switch (piece) {
            case CHESTPLATE -> u >= 16;
            case LEGGINGS -> u < 40;
            case BOOTS -> u < 16;
        };
    }

    /** Vanilla unwrap of a box standing at (x0, y0, -2), w wide, 12 high, 4 deep. Each texel looks from outside at what covers it. */
    private static void box(ArmorModel model, BufferedImage out, List<Cube> cubes, int u, int v, double x0, double y0, int w) {
        double x1 = x0 + w, y1 = y0 + 12, z0 = -2, z1 = 2;
        for (int r = 0; r < 12; r++) {
            double y = y1 - r - 0.5;
            for (int c = 0; c < 4; c++) {
                put(model, cubes, out, u + c, v + 4 + r, x1 + FAR, y, z1 - c - 0.5, -1, 0, 0);
                put(model, cubes, out, u + 4 + w + c, v + 4 + r, x0 - FAR, y, z0 + c + 0.5, 1, 0, 0);
            }
            for (int c = 0; c < w; c++) {
                put(model, cubes, out, u + 4 + c, v + 4 + r, x1 - c - 0.5, y, z0 - FAR, 0, 0, 1);
                put(model, cubes, out, u + 8 + w + c, v + 4 + r, x0 + c + 0.5, y, z1 + FAR, 0, 0, -1);
            }
        }
        // A cap without walls next to it would float: the bottom of a short sleeve hovers below the hand
        boolean top = false, bottom = false;
        for (int x = u; x < u + 8 + 2 * w; x++) {
            top |= out.getRGB(x, v + 4) != 0;
            bottom |= out.getRGB(x, v + 15) != 0;
        }
        for (int r = 0; r < 4; r++) for (int c = 0; c < w; c++) {
            if (top) put(model, cubes, out, u + 4 + c, v + r, x1 - c - 0.5, y1 + FAR, z1 - r - 0.5, 0, -1, 0);
            if (bottom) put(model, cubes, out, u + 4 + w + c, v + r, x1 - c - 0.5, y0 - FAR, z1 - r - 0.5, 0, 1, 0);
        }
    }

    private static void put(ArmorModel model, List<Cube> cubes, BufferedImage out, int u, int v, double x, double y, double z, double dx, double dy, double dz) {
        int color = Tracer.trace(model.textures(), cubes, new Vector3d(x, y, z), new Vector3d(dx, dy, dz));
        if (color != 0) out.setRGB(u, v, 0xFF000000 | color);
    }

    /** The model misses the body everywhere (horns only, for example): paint the piece in the average color of the model. */
    private static void fill(ArmorModel model, BufferedImage out, Piece piece) {
        BufferedImage seen = icon(model, piece, 64);
        long r = 0, g = 0, b = 0, n = 0;
        for (int i = 0; i < 64 * 64; i++) {
            int c = seen.getRGB(i % 64, i / 64);
            if (c >>> 24 == 0) continue;
            r += c >> 16 & 255;
            g += c >> 8 & 255;
            b += c & 255;
            n++;
        }
        int color = n == 0 ? 0xFF808080 : (int) (0xFF000000L | r / n << 16 | g / n << 8 | b / n);
        for (int y = 16; y < 32; y++) for (int x = 0; x < 56; x++) if (belongs(x, piece)) out.setRGB(x, y, color);
    }

    /** Front view of the piece, fitted to a square. */
    static BufferedImage icon(ArmorModel model, Piece piece, int size) {
        List<Cube> cubes = model.cubes(piece.bones);
        double left = 1e9, right = -1e9, bottom = 1e9, top = -1e9;
        for (Cube c : cubes) for (int i = 0; i < 8; i++) {
            Vector3d p = c.corner(i).add(c.bone().pivot);
            left = Math.min(left, p.x);
            right = Math.max(right, p.x);
            bottom = Math.min(bottom, p.y);
            top = Math.max(top, p.y);
        }
        double step = Math.max(right - left, top - bottom) / size;
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            put(model, cubes, out, x, y, (left + right) / 2 - (x + 0.5 - size / 2.0) * step, (top + bottom) / 2 - (y + 0.5 - size / 2.0) * step, -FAR, 0, 0, 1);
        }
        return out;
    }
}
