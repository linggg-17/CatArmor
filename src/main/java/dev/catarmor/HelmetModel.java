package dev.catarmor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.catarmor.ArmorModel.Bone;
import dev.catarmor.ArmorModel.Cube;
import dev.catarmor.ArmorModel.Face;
import dev.catarmor.ArmorModel.Texture;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** The head group as an ordinary item model: no shader involved, so every client that has the pack shows it. */
final class HelmetModel {
    private HelmetModel() {
    }

    private static final String[] SIDES = {"west", "east", "down", "up", "north", "south"};
    /** The head bone pivot (the neck) lies at (8, 4, 8) of the item; with head scale 1.6 one model unit is one player pixel. */
    private static final Vector3d OFFSET = new Vector3d(8, 4, 8);
    private static final double GLOW_OFFSET = 0.02;

    /** @param files receives the file name of every texture the model needs by index; glow textures are index + textures.size() */
    static JsonObject build(ArmorModel model, String texturePrefix, Map<Integer, String> files) throws IOException {
        TreeSet<Integer> used = new TreeSet<>();
        List<Cube> cubes = model.cubes(Bone.HEAD);
        JsonArray elements = new JsonArray();
        Map<String, String> textures = new TreeMap<>();
        for (Cube c : cubes) {
            JsonObject base = new JsonObject(), glow = new JsonObject();
            for (int side = 0; side < 6; side++) {
                Face f = c.faces()[side];
                if (f == null) continue;
                base.add(SIDES[side], face(model, f, String.valueOf(f.texture())));
                used.add(f.texture());
                if (glows(model.textures().get(f.texture()), f)) {
                    glow.add(SIDES[side], face(model, f, f.texture() + "_e"));
                    used.add(f.texture() + model.textures().size());
                }
            }
            if (base.isEmpty()) continue;
            elements.add(element(c, base, 0));
            if (!glow.isEmpty()) {
                JsonObject e = element(c, glow, GLOW_OFFSET);
                e.addProperty("light_emission", 15);
                elements.add(e);
            }
        }
        for (int i : used) {
            int n = model.textures().size();
            String name = textureName(model, i), file = name;
            for (int k = 2; files.containsValue(file); k++) file = name + "_" + k;
            files.put(i, file);
            textures.put(i < n ? String.valueOf(i) : i - n + "_e", texturePrefix + file);
        }
        JsonObject out = new JsonObject(), t = new JsonObject();
        textures.forEach(t::addProperty);
        t.addProperty("particle", textures.values().iterator().next());
        out.add("textures", t);
        out.addProperty("gui_light", "front");
        out.add("elements", elements);
        out.add("display", display(cubes));
        return out;
    }

    private static String textureName(ArmorModel model, int index) {
        int n = model.textures().size();
        return model.textures().get(index % n).name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_") + (index < n ? "" : "_e");
    }

    private static boolean glows(Texture t, Face f) {
        if (t.glow() == null) return false;
        for (int frame = 0; frame < t.frames(); frame++) {
            for (int y = (int) Math.min(f.v1(), f.v2()); y < Math.max(f.v1(), f.v2()); y++) {
                for (int x = (int) Math.min(f.u1(), f.u2()); x < Math.max(f.u1(), f.u2()); x++) {
                    if (t.glow().getRGB(x, y + frame * t.frameHeight()) >>> 24 >= Tracer.SOLID) return true;
                }
            }
        }
        return false;
    }

    private static JsonObject face(ArmorModel model, Face f, String key) {
        Texture t = model.textures().get(f.texture());
        double x = 16.0 / t.frameWidth(), y = 16.0 / t.frameHeight();
        JsonObject o = new JsonObject();
        o.add("uv", f.swap() ? array(f.u1() * x, f.v2() * y, f.u2() * x, f.v1() * y) : array(f.u1() * x, f.v1() * y, f.u2() * x, f.v2() * y));
        if (f.swap()) o.addProperty("rotation", 90);
        o.addProperty("texture", "#" + key);
        return o;
    }

    private static JsonObject element(Cube c, JsonObject faces, double grow) throws IOException {
        Vector3d center = new Vector3d(c.center()).add(OFFSET), half = new Vector3d(c.half()).add(grow, grow, grow);
        JsonObject o = new JsonObject();
        o.addProperty("name", c.name());
        for (int i = 0; i < 3; i++) {
            if (center.get(i) - half.get(i) < -16 || center.get(i) + half.get(i) > 32)
                throw new IOException("head cube '" + c.name() + "' is outside the 48 unit limit of item models");
        }
        o.add("from", array(center.x - half.x, center.y - half.y, center.z - half.z));
        o.add("to", array(center.x + half.x, center.y + half.y, center.z + half.z));
        Quaterniond q = c.rotation();
        double[] v = {q.x, q.y, q.z};
        int axis = -1;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(v[i]) < 1e-5) continue;
            if (axis >= 0) throw new IOException("head cube '" + c.name() + "' is rotated on more than one axis; item models allow one");
            axis = i;
        }
        if (axis >= 0) {
            double angle = Math.toDegrees(2 * Math.atan2(v[axis], q.w));
            if (angle > 180) angle -= 360;
            if (angle < -180) angle += 360;
            if (Math.abs(angle) > 45.001) throw new IOException("head cube '" + c.name() + "' is rotated by " + Math.round(angle) + " degrees; item models allow 45");
            JsonObject r = new JsonObject();
            r.add("origin", array(center.x, center.y, center.z));
            r.addProperty("axis", "xyz".substring(axis, axis + 1));
            r.addProperty("angle", round(angle));
            o.add("rotation", r);
        }
        o.add("faces", faces);
        return o;
    }

    private static JsonObject display(List<Cube> cubes) {
        JsonObject d = new JsonObject();
        JsonObject head = new JsonObject();
        head.add("scale", array(1.6, 1.6, 1.6));
        d.add("head", head);
        d.add("gui", fit(cubes, 18, 205, 16));
        d.add("fixed", fit(cubes, 0, 0, 15));
        d.add("ground", fit(cubes, 0, 0, 8));
        for (String hand : new String[]{"thirdperson_righthand", "thirdperson_lefthand", "firstperson_righthand", "firstperson_lefthand"}) d.add(hand, fit(cubes, 10, 200, 9));
        return d;
    }

    /** Centers the turned model and scales it to the given size. The game turns display models by x after y. */
    private static JsonObject fit(List<Cube> cubes, double pitch, double yaw, double size) {
        Quaterniond turn = new Quaterniond().rotateX(Math.toRadians(pitch)).rotateY(Math.toRadians(yaw));
        Vector3d low = new Vector3d(1e9), high = new Vector3d(-1e9);
        for (Cube c : cubes) for (int i = 0; i < 8; i++) {
            Vector3d p = turn.transform(c.corner(i).add(OFFSET).sub(8, 8, 8));
            low.min(p);
            high.max(p);
        }
        double scale = Math.min(4, size / Math.max(high.x - low.x, high.y - low.y));
        JsonObject o = new JsonObject();
        o.add("rotation", array(pitch, yaw, 0));
        o.add("translation", array(-(low.x + high.x) / 2 * scale, -(low.y + high.y) / 2 * scale, 0));
        o.add("scale", array(scale, scale, scale));
        return o;
    }

    private static JsonArray array(double... v) {
        JsonArray a = new JsonArray();
        for (double x : v) a.add(round(x));
        return a;
    }

    private static double round(double v) {
        return Math.round(v * 1e4) / 1e4;
    }
}
