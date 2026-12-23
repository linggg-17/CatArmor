package dev.catarmor;

import dev.catarmor.ArmorModel.Cube;
import dev.catarmor.ArmorModel.Face;
import dev.catarmor.ArmorModel.Texture;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;

/** Casts a ray through the model on the CPU. Same steps as the fragment shader; used for flat textures and icons. */
final class Tracer {
    private Tracer() {
    }

    /** Alpha from which a texel counts as solid, like the vanilla armor cutout of 0.1. */
    static final int SOLID = 26;

    /** Color (ARGB) of the first solid texel in frame 0, or 0 when the ray hits nothing. Coordinates are Blockbench world units. */
    static int trace(List<Texture> textures, List<Cube> cubes, Vector3d origin, Vector3d direction) {
        double best = Double.MAX_VALUE;
        int color = 0;
        for (Cube c : cubes) {
            Quaterniond inverse = c.rotation().conjugate(new Quaterniond());
            Vector3d o = inverse.transform(new Vector3d(origin).sub(c.bone().pivot).sub(c.center()));
            Vector3d d = inverse.transform(new Vector3d(direction));
            double near = -Double.MAX_VALUE, far = Double.MAX_VALUE;
            int nearFace = 0, farFace = 0;
            for (int axis = 0; axis < 3; axis++) {
                double dir = Math.abs(d.get(axis)) < 1e-7 ? 1e-7 : d.get(axis);
                double a = (-c.half().get(axis) - o.get(axis)) / dir, b = (c.half().get(axis) - o.get(axis)) / dir;
                if (Math.min(a, b) > near) {
                    near = Math.min(a, b);
                    nearFace = axis * 2 + (dir < 0 ? 1 : 0);
                }
                if (Math.max(a, b) < far) {
                    far = Math.max(a, b);
                    farFace = axis * 2 + (dir > 0 ? 1 : 0);
                }
            }
            if (near > far || near >= best) continue;
            int hit = near > 0 ? sample(textures, c, nearFace, new Vector3d(d).mul(near).add(o)) : 0;
            double t = near;
            if (hit == 0 && far > 0 && far < best) {
                hit = sample(textures, c, farFace, new Vector3d(d).mul(far).add(o));
                t = far;
            }
            if (hit != 0) {
                best = t;
                color = hit;
            }
        }
        return color;
    }

    private static int sample(List<Texture> textures, Cube cube, int side, Vector3d p) {
        Face face = cube.faces()[side];
        if (face == null) return 0;
        double x = unit(p.x, cube.half().x), y = unit(p.y, cube.half().y), z = unit(p.z, cube.half().z);
        double s = switch (side) {
            case 0 -> z;
            case 1 -> 1 - z;
            case 4 -> 1 - x;
            default -> x;
        };
        double t = switch (side) {
            case 2 -> 1 - z;
            case 3 -> z;
            default -> 1 - y;
        };
        if (face.swap()) {
            double k = s;
            s = t;
            t = k;
        }
        Texture texture = textures.get(face.texture());
        int u = (int) Math.floor(face.u1() + (face.u2() - face.u1()) * s), v = (int) Math.floor(face.v1() + (face.v2() - face.v1()) * t);
        return texel(texture, 0, Math.clamp(u, 0, texture.frameWidth() - 1), Math.clamp(v, 0, texture.frameHeight() - 1));
    }

    private static double unit(double p, double half) {
        return half == 0 ? 0.5 : Math.clamp(p / half * 0.5 + 0.5, 0, 0.99999);
    }

    /** Base texel with its glow painted on top: alpha 255 is solid, 254 is solid and glowing, 0 is a hole. */
    static int texel(Texture t, int frame, int x, int y) {
        int base = t.image().getRGB(x, y + frame * t.frameHeight());
        int glow = t.glow() == null ? 0 : t.glow().getRGB(x, y + frame * t.frameHeight());
        int alpha = glow >>> 24;
        if (alpha >= SOLID) {
            if (base >>> 24 < SOLID) return 254 << 24 | glow & 0xFFFFFF;
            int rgb = 0;
            for (int shift = 0; shift <= 16; shift += 8) {
                int b = base >> shift & 255, g = glow >> shift & 255;
                rgb |= (b * (255 - alpha) + g * alpha + 127) / 255 << shift;
            }
            return 254 << 24 | rgb;
        }
        return base >>> 24 >= SOLID ? 255 << 24 | base & 0xFFFFFF : 0;
    }
}
