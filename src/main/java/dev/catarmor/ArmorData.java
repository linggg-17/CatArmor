package dev.catarmor;

import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** The 3D armor inside one texture, see docs/FORMAT.md. The client mod compiles this file too, so it only needs JOML. */
public record ArmorData(int piece, List<Box> boxes) {
    static final int MAGIC_A = 0xCA7A12, MAGIC_B = 0x3DA202, VERSION = 1;
    /** Texels: 3 for the file, then 7 per cluster; 32 per cube. */
    static final int CLUSTER = 7, HEADER = 3 + 6 * CLUSTER, CUBE = 32;

    /** {@code slot}: 0 body, 1 right limb, 2 left limb. Sides are ordered west, east, down, up, north, south; null has no texture. */
    public record Box(int slot, Vector3d center, Vector3d half, Quaterniond rotation, Side[] sides) {
    }

    /** A tile of the texture and the UV inside it. Animation frames lie next to each other, {@code columns} in a row. */
    public record Side(int x, int y, int width, int height, double u1, double v1, double u2, double v2, boolean swap,
                       int frames, int frameTime, int columns) {
    }

    /**
     * @param pixel color of the texel at x + y * width
     * @return null when this is an ordinary texture
     * @throws IllegalArgumentException when the data is damaged
     */
    public static ArmorData read(int width, int height, IntUnaryOperator pixel) {
        int size = width * height;
        if (size < HEADER || (pixel.applyAsInt(0) & 0xFFFFFF) != MAGIC_A || (pixel.applyAsInt(1) & 0xFFFFFF) != MAGIC_B) return null;
        Reader r = new Reader(pixel);
        int info = r.get24(2);
        check(info >> 8 == VERSION, "made by a newer CatArmor");
        check((info & 255) < 3, "unknown armor piece");
        List<Box> boxes = new ArrayList<>();
        for (int cluster = 0; cluster < 6; cluster++) {
            int first = r.get24(3 + cluster * CLUSTER), count = r.get24(4 + cluster * CLUSTER);
            check(first + (long) count * CUBE <= size, "cubes outside the texture");
            for (int i = 0; i < count; i++) {
                int at = first + i * CUBE + 2; // the first two texels are the rough box
                Vector3d center = r.get16(at).div(256).sub(128, 128, 128), half = r.get16(at + 2).div(512), q = r.get16(at + 4).div(32767).sub(1, 1, 1);
                Side[] sides = new Side[6];
                for (int side = 0; side < 6; side++) {
                    int p = at + 6 + side * 4, spot = r.get24(p), a = r.get24(p + 1), b = r.get24(p + 2), end = r.get24(p + 3);
                    if (end == 0) continue;
                    double u1 = (a >> 12) / 16.0, v1 = (a & 4095) / 16.0, u2 = (b >> 12) / 16.0, v2 = (b & 4095) / 16.0;
                    int x = spot >> 12, y = spot & 4095, w = (int) Math.max(1, Math.ceil(Math.max(u1, u2))), h = (int) Math.max(1, Math.ceil(Math.max(v1, v2)));
                    int frames = end >> 9, columns = Math.min(frames, (width - x) / w);
                    check(columns > 0 && y + (long) (frames + columns - 1) / columns * h <= height, "a face outside the texture");
                    sides[side] = new Side(x, y, w, h, u1, v1, u2, v2, (end & 1) == 1, frames, Math.max(end >> 1 & 255, 1), columns);
                }
                boxes.add(new Box(cluster / 2, center, half, new Quaterniond(q.x, q.y, q.z, Math.sqrt(Math.max(0, 1 - q.lengthSquared()))), sides));
            }
        }
        return new ArmorData(info & 255, boxes);
    }

    private static void check(boolean ok, String problem) {
        if (!ok) throw new IllegalArgumentException("Bad CatArmor texture: " + problem);
    }

    private record Reader(IntUnaryOperator pixel) {
        int get24(int i) {
            return pixel.applyAsInt(i) & 0xFFFFFF;
        }

        Vector3d get16(int i) {
            int a = get24(i), b = get24(i + 1);
            return new Vector3d(a >> 8, (a & 255) << 8 | b >> 16, b & 65535);
        }
    }
}
