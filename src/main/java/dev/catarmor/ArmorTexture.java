package dev.catarmor;

import dev.catarmor.ArmorModel.Bone;
import dev.catarmor.ArmorModel.Cube;
import dev.catarmor.ArmorModel.Face;
import dev.catarmor.ArmorModel.Texture;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.catarmor.ArmorData.*;

/**
 * Packs one armor piece into one equipment texture. The bottom half is a normal flat armor texture, so any client that does not
 * run the shader still shows armor. The top half (head UVs, never drawn by body armor) holds the boxes and their texels.
 * The layout is documented in docs/FORMAT.md; the reader in GLSL is shaders/1_21_11/entity.fsh.
 */
public final class ArmorTexture {
    private static final int MAX_SIZE = 4096;

    private ArmorTexture() {
    }

    /** Texels of one source rectangle, all frames, laid out left to right and wrapped at the texture edge. */
    private record Tile(int texture, int x, int y, int width, int height) {
    }

    private static final class Spot {
        int x, y;
    }

    /**
     * Boxes drawn by one face of the vanilla limb: the top face draws one cluster and the bottom face the other. Each corner of
     * the face only knows the direction of the limb, not how the limb is turned around it, so it has to cover everything within
     * {@code reach} of its own vertical line.
     */
    private record Cluster(List<Cube> cubes, Vector3d low, Vector3d high, double[] reach, double cost) {
        static Cluster of(List<Cube> cubes, Piece piece, int slot, boolean top) {
            Vector3d low = new Vector3d(1e9), high = new Vector3d(-1e9);
            double[] reach = new double[4];
            if (cubes.isEmpty()) return new Cluster(cubes, new Vector3d(), new Vector3d(), reach, 0);
            double inflate = (piece == Piece.LEGGINGS ? 0.5 : 1) - (slot > 0 && piece != Piece.CHESTPLATE ? 0.1 : 0);
            boolean arm = slot > 0 && piece == Piece.CHESTPLATE, mirrored = slot == 2;
            double middle = arm ? mirrored ? -1 : 1 : 0, halfX = (slot == 0 ? 4 : 2) + inflate, halfZ = 2 + inflate;
            for (Cube c : cubes) for (int i = 0; i < 8; i++) {
                Vector3d p = c.corner(i);
                low.min(p);
                high.max(p);
                for (int k = 0; k < 4; k++) { // corner order of the vanilla face, see entity.vsh
                    double x = middle + halfX * ((k == 0 || k == 3) == mirrored ? 1 : -1);
                    double z = halfZ * (k < 2 == (top != mirrored) ? 1 : -1);
                    reach[k] = Math.max(reach[k], Math.hypot(p.x - x, p.z - z));
                }
            }
            double face = (arm ? 2 : 0) + (top ? inflate : -12 - inflate);
            double area = (reach[0] + reach[1] + reach[2] + reach[3]) / 2 * (Math.max(high.y, face) - Math.min(low.y, face));
            return new Cluster(cubes, low, high, reach, area * (cubes.size() + 6)); // filling a pixel costs about as much as six boxes
        }
    }

    /** Divides the boxes of a limb between its top and bottom face so that the GPU has the least to do. */
    private static List<Cluster> split(List<Cube> cubes, Piece piece, int slot) {
        List<Cube> order = new ArrayList<>(cubes);
        order.sort(java.util.Comparator.comparingDouble(c -> -c.center().y));
        List<Cluster> best = null;
        for (int i = 0; i <= order.size(); i++) best = cheaper(best, order.subList(0, i), order.subList(i, order.size()), piece, slot);
        for (boolean improved = true; improved; ) { // move single boxes over as long as it helps
            improved = false;
            for (Cube c : order) {
                List<Cube> top = new ArrayList<>(best.get(0).cubes), bottom = new ArrayList<>(best.get(1).cubes);
                if (top.remove(c)) bottom.add(c);
                else {
                    bottom.remove(c);
                    top.add(c);
                }
                List<Cluster> next = cheaper(best, top, bottom, piece, slot);
                improved |= next != best;
                best = next;
            }
        }
        return best;
    }

    private static List<Cluster> cheaper(List<Cluster> best, List<Cube> top, List<Cube> bottom, Piece piece, int slot) {
        List<Cluster> next = List.of(Cluster.of(top, piece, slot, true), Cluster.of(bottom, piece, slot, false));
        return best == null || next.get(0).cost + next.get(1).cost < best.get(0).cost + best.get(1).cost - 1e-6 ? next : best;
    }

    public static BufferedImage encode(ArmorModel model, Piece piece, BufferedImage flat) throws IOException {
        List<Cluster> clusters = new ArrayList<>(); // center top, center bottom, right top, ...
        int cubes = 0;
        Map<Tile, Spot> tiles = new HashMap<>();
        for (int slot = 0; slot < 3; slot++) {
            List<Cube> list = piece.bones[slot] == null ? List.of() : model.cubes(piece.bones[slot]);
            clusters.addAll(split(list, piece, slot));
            cubes += list.size();
            for (Cube c : list) for (Face f : c.faces()) if (f != null) tiles.put(tile(model, c, f), new Spot());
        }
        int[] size = size(model, tiles, HEADER + cubes * CUBE);
        if (size == null) throw new IOException(piece.id + ": textures are too large, use smaller images or fewer animation frames");
        int width = size[0], height = size[1];
        pack(model, tiles, HEADER + cubes * CUBE, width, height / 2);

        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = height / 2; y < height; y++) {
            for (int x = 0; x < width; x++) out.setRGB(x, y, flat.getRGB(x * flat.getWidth() / width, y * flat.getHeight() / height));
        }
        Writer w = new Writer(out);
        w.put24(MAGIC_A);
        w.put24(MAGIC_B);
        w.put24(VERSION << 8 | piece.ordinal());
        int first = HEADER;
        for (Cluster c : clusters) {
            w.put24(first);
            w.put24(c.cubes.size());
            for (int axis = 0; axis < 3; axis++) w.put24(coarse(Math.floor(c.low.get(axis) * 16)) << 12 | coarse(Math.ceil(c.high.get(axis) * 16)));
            for (int k = 0; k < 4; k += 2) w.put24((int) Math.ceil(c.reach[k] * 16) << 12 | (int) Math.ceil(c.reach[k + 1] * 16));
            first += c.cubes.size() * CUBE;
        }
        for (Cluster cluster : clusters) {
            // The box the shader decodes, slightly larger than the real one
            Vector3d low = new Vector3d(cluster.low).mul(16).floor().div(16), range = new Vector3d(cluster.high).mul(16).ceil().div(16).sub(low);
            for (Cube c : cluster.cubes) {
                Vector3d boxLow = new Vector3d(1e9), boxHigh = new Vector3d(-1e9);
                for (int i = 0; i < 8; i++) {
                    boxLow.min(c.corner(i));
                    boxHigh.max(c.corner(i));
                }
                int[] b = new int[6];
                for (int axis = 0; axis < 3; axis++) {
                    double unit = Math.max(range.get(axis), 1e-6) / 255;
                    b[axis] = (int) Math.max(0, Math.floor((boxLow.get(axis) - low.get(axis)) / unit - 0.2));
                    b[axis + 3] = (int) Math.min(255, Math.ceil((boxHigh.get(axis) - low.get(axis)) / unit + 0.2));
                }
                w.put24(b[0] << 16 | b[1] << 8 | b[2]);
                w.put24(b[3] << 16 | b[4] << 8 | b[5]);
                Quaterniond q = c.rotation().w < 0 ? new Quaterniond(-c.rotation().x, -c.rotation().y, -c.rotation().z, -c.rotation().w) : c.rotation();
                w.put16(position(c, c.center().x), position(c, c.center().y), position(c, c.center().z));
                w.put16(size(c, c.half().x), size(c, c.half().y), size(c, c.half().z));
                w.put16(unit(q.x), unit(q.y), unit(q.z));
                for (Face f : c.faces()) {
                    if (f == null) {
                        for (int i = 0; i < 4; i++) w.put24(0);
                        continue;
                    }
                    Tile tile = tile(model, c, f);
                    Spot spot = tiles.get(tile);
                    Texture t = model.textures().get(f.texture());
                    w.put24(spot.x << 12 | spot.y);
                    w.put24(sixteenth(f.u1()) - tile.x * 16 << 12 | sixteenth(f.v1()) - tile.y * 16);
                    w.put24(sixteenth(f.u2()) - tile.x * 16 << 12 | sixteenth(f.v2()) - tile.y * 16);
                    w.put24(t.frames() << 9 | Math.min(t.frameTime(), 255) << 1 | (f.swap() ? 1 : 0));
                }
            }
        }
        tiles.forEach((tile, spot) -> {
            Texture t = model.textures().get(tile.texture);
            int columns = Math.min(t.frames(), (width - spot.x) / tile.width);
            for (int frame = 0; frame < t.frames(); frame++) {
                for (int y = 0; y < tile.height; y++) {
                    for (int x = 0; x < tile.width; x++) {
                        out.setRGB(spot.x + frame % columns * tile.width + x, spot.y + frame / columns * tile.height + y, Tracer.texel(t, frame, tile.x + x, tile.y + y));
                    }
                }
            }
        });
        return out;
    }

    /** Reads the boxes back. Face textures all point at index 0: frame 0 of the whole image. */
    static ArmorModel decode(BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        ArmorData data = ArmorData.read(width, height, i -> image.getRGB(i % width, i / width));
        if (data == null) throw new IllegalArgumentException("not a CatArmor texture");
        List<Cube> cubes = new ArrayList<>();
        for (ArmorData.Box box : data.boxes()) {
            Face[] faces = new Face[6];
            for (int side = 0; side < 6; side++) {
                ArmorData.Side s = box.sides()[side];
                if (s != null) faces[side] = new Face(0, s.x() + s.u1(), s.y() + s.v1(), s.x() + s.u2(), s.y() + s.v2(), s.swap());
            }
            cubes.add(new Cube("cube" + cubes.size(), Piece.values()[data.piece()].bones[box.slot()], box.center(), box.half(), box.rotation(), faces));
        }
        Texture whole = new Texture("decoded", image, null, 1, 1, width, height, width, height);
        return new ArmorModel(List.of(whole), cubes, List.of());
    }

    private static Tile tile(ArmorModel model, Cube cube, Face f) {
        Texture t = model.textures().get(f.texture());
        int x = Math.floorDiv(Math.min(sixteenth(f.u1()), sixteenth(f.u2())), 16), y = Math.floorDiv(Math.min(sixteenth(f.v1()), sixteenth(f.v2())), 16);
        int x2 = Math.ceilDiv(Math.max(sixteenth(f.u1()), sixteenth(f.u2())), 16), y2 = Math.ceilDiv(Math.max(sixteenth(f.v1()), sixteenth(f.v2())), 16);
        if (x < 0 || y < 0 || x2 > t.frameWidth() || y2 > t.frameHeight())
            throw new IllegalArgumentException("cube '" + cube.name() + "' has a UV outside texture '" + t.name() + "'");
        if (x2 - x > 255 || y2 - y > 255) throw new IllegalArgumentException("cube '" + cube.name() + "' has a face larger than 255 texture pixels");
        if (t.frames() > 4095) throw new IllegalArgumentException("texture '" + t.name() + "' has more than 4095 frames");
        return new Tile(f.texture(), x, y, Math.max(1, x2 - x), Math.max(1, y2 - y));
    }

    /** Smallest texture that fits everything. The width is a power of two so the shader can address texels with shifts. */
    private static int[] size(ArmorModel model, Map<Tile, Spot> tiles, int data) {
        int[] best = null;
        for (int width = 128; width <= MAX_SIZE; width *= 2) {
            for (int height = 64; height <= MAX_SIZE; height += 32) {
                if (best != null && width * height >= best[0] * best[1]) break;
                if (pack(model, tiles, data, width, height / 2)) best = new int[]{width, height};
            }
        }
        return best;
    }

    /** Shelf packing, tallest first, below the data rows. Returns false when it does not fit. */
    private static boolean pack(ArmorModel model, Map<Tile, Spot> tiles, int data, int width, int height) {
        int x = 0, y = (data + width - 1) / width, shelf = 0;
        List<Map.Entry<Tile, Spot>> order = new ArrayList<>(tiles.entrySet());
        order.sort(java.util.Comparator.comparingInt((Map.Entry<Tile, Spot> e) -> -e.getKey().height).thenComparing(e -> e.getKey().toString()));
        for (Map.Entry<Tile, Spot> e : order) {
            Tile t = e.getKey();
            int frames = model.textures().get(t.texture).frames();
            if (t.width > width) return false;
            boolean wraps = t.width * frames > width;
            if (x + (wraps ? width : t.width * frames) > width) {
                y += shelf;
                x = shelf = 0;
            }
            int rows = wraps ? (frames + width / t.width - 1) / (width / t.width) : 1;
            e.getValue().x = x;
            e.getValue().y = y;
            shelf = Math.max(shelf, rows * t.height);
            x += wraps ? width : t.width * frames;
            if (y + shelf > height) return false;
        }
        return y <= height;
    }

    /** 1/16 px steps, 12 bits. */
    private static int coarse(double sixteenths) {
        int v = (int) sixteenths + 2048;
        if (v < 0 || v > 4095) throw new IllegalArgumentException("a cube is more than 128 units away from its bone");
        return v;
    }

    private static int position(Cube c, double v) {
        return checked(c, (v + 128) * 256);
    }

    private static int size(Cube c, double v) {
        return checked(c, v * 512);
    }

    private static int checked(Cube c, double v) {
        long r = Math.round(v);
        if (r < 0 || r > 65535) throw new IllegalArgumentException("cube '" + c.name() + "' is too far from its bone or too large");
        return (int) r;
    }

    private static int unit(double v) {
        return (int) Math.round((v + 1) * 32767);
    }

    private static int sixteenth(double v) {
        return (int) Math.round(v * 16);
    }

    private static final class Writer {
        final BufferedImage image;
        int at;

        Writer(BufferedImage image) {
            this.image = image;
        }

        /** Alpha stays 255: PNG optimizers may drop the color of transparent pixels. */
        void put24(int v) {
            image.setRGB(at % image.getWidth(), at / image.getWidth(), 0xFF000000 | v);
            at++;
        }

        void put16(int x, int y, int z) {
            put24(x << 8 | y >> 8);
            put24((y & 255) << 16 | z);
        }
    }
}
