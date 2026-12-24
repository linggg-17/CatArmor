package dev.catarmor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A .bbmodel flattened to rotated boxes. Units are Blockbench units (1 = 1 pixel), north is -z, the player's right is +x. */
public record ArmorModel(List<Texture> textures, List<Cube> cubes, List<String> warnings) {

    /** Pivots of the vanilla humanoid model in Blockbench space. Cube positions are stored relative to them. */
    public enum Bone {
        HEAD(0, 24), BODY(0, 24), WAIST(0, 24), RIGHT_ARM(5, 22), LEFT_ARM(-5, 22),
        RIGHT_LEG(1.9, 12), LEFT_LEG(-1.9, 12), RIGHT_BOOT(1.9, 12), LEFT_BOOT(-1.9, 12);

        public final Vector3d pivot;

        Bone(double x, double y) {
            pivot = new Vector3d(x, y, 0);
        }
    }

    /** {@code frame*} is the size of one frame, {@code uv*} the size Blockbench uses for UVs on it. {@code glow} may be null. */
    public record Texture(String name, BufferedImage image, BufferedImage glow, int frames, int frameTime,
                          int frameWidth, int frameHeight, double uvWidth, double uvHeight) {
    }

    /** UV in pixels of one frame. {@code swap}: u runs along the vertical edge of the face (90 or 270 degree rotation). */
    public record Face(int texture, double u1, double v1, double u2, double v2, boolean swap) {
    }

    /** Faces are indexed by axis * 2 + (positive side ? 1 : 0): west, east, down, up, north, south. */
    public record Cube(String name, Bone bone, Vector3d center, Vector3d half, Quaterniond rotation, Face[] faces) {
        Vector3d corner(int i) {
            Vector3d p = new Vector3d((i & 1) == 0 ? -half.x : half.x, (i & 2) == 0 ? -half.y : half.y, (i & 4) == 0 ? -half.z : half.z);
            return rotation.transform(p).add(center);
        }
    }

    private static final List<String> SIDES = List.of("west", "east", "down", "up", "north", "south");

    public static ArmorModel read(String json) throws IOException {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<String> warnings = new ArrayList<>();
        List<Texture> textures = readTextures(root, warnings);

        Map<String, JsonObject> elements = byUuid(root, "elements");
        Map<String, JsonObject> groups = byUuid(root, "groups"); // Blockbench 5 keeps group data outside the outliner
        List<Cube> cubes = new ArrayList<>();
        for (JsonElement e : root.getAsJsonArray("outliner")) {
            if (!e.isJsonObject()) {
                warnings.add("A cube outside every group was skipped");
                continue;
            }
            JsonObject group = group(e.getAsJsonObject(), groups);
            if (!exported(group)) continue;
            String name = group.get("name").getAsString();
            Bone bone;
            try {
                bone = Bone.valueOf(name.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                warnings.add("Group '" + name + "' is not an armor bone and was skipped");
                continue;
            }
            walk(e.getAsJsonObject(), bone, new Matrix4d(), elements, groups, textures, cubes, warnings);
        }
        if (cubes.isEmpty()) throw new IOException("no cubes with Export turned on inside the armor groups (head, body, waist, right_arm, ...)");
        dropInvisible("helmet", cubes, warnings, Bone.HEAD);
        for (Piece piece : Piece.values()) dropInvisible(piece.id, cubes, warnings, piece.bones);
        if (cubes.isEmpty()) throw new IOException("no cube inside the armor groups has a texture");
        return new ArmorModel(textures, cubes, warnings);
    }

    /** A piece without a single textured face would be an item nobody can see. */
    private static void dropInvisible(String piece, List<Cube> cubes, List<String> warnings, Bone... bones) {
        List<Bone> wanted = java.util.Arrays.asList(bones);
        List<Cube> own = cubes.stream().filter(c -> wanted.contains(c.bone)).toList();
        if (own.isEmpty() || own.stream().flatMap(c -> java.util.Arrays.stream(c.faces)).anyMatch(java.util.Objects::nonNull)) return;
        warnings.add("No cube of the " + piece + " has a texture, so the set gets no " + piece);
        cubes.removeAll(own);
    }

    public List<Cube> cubes(Bone... bones) {
        List<Bone> wanted = java.util.Arrays.asList(bones);
        return cubes.stream().filter(c -> wanted.contains(c.bone)).toList();
    }

    /** First texture whose name ends with the suffix, or null. */
    public BufferedImage image(String suffix) {
        return textures.stream().filter(t -> t.name.endsWith(suffix)).map(Texture::image).findFirst().orElse(null);
    }

    private static void walk(JsonObject node, Bone bone, Matrix4d parent, Map<String, JsonObject> elements, Map<String, JsonObject> groups,
                             List<Texture> textures, List<Cube> out, List<String> warnings) throws IOException {
        Matrix4d matrix = rotateAround(parent, group(node, groups));
        for (JsonElement child : node.getAsJsonArray("children")) {
            if (child.isJsonObject()) {
                if (exported(group(child.getAsJsonObject(), groups))) walk(child.getAsJsonObject(), bone, matrix, elements, groups, textures, out, warnings);
                continue;
            }
            JsonObject e = elements.get(child.getAsString());
            if (e == null || !exported(e)) continue;
            String name = e.has("name") ? e.get("name").getAsString() : "cube";
            if (e.has("type") && !e.get("type").getAsString().equals("cube")) {
                warnings.add("'" + name + "' is a " + e.get("type").getAsString() + ", only cubes are supported");
                continue;
            }
            Vector3d from = vector(e, "from"), to = vector(e, "to");
            double inflate = e.has("inflate") ? e.get("inflate").getAsDouble() : 0;
            Matrix4d m = rotateAround(matrix, e);
            Vector3d center = m.transformPosition(new Vector3d(from).add(to).mul(0.5)).sub(bone.pivot);
            Vector3d half = new Vector3d(to).sub(from).mul(0.5).add(inflate, inflate, inflate).absolute(); // Blockbench turns a negative size inside out
            Face[] faces = new Face[6];
            JsonObject json = e.getAsJsonObject("faces");
            for (int i = 0; i < 6; i++) {
                if (json.has(SIDES.get(i))) faces[i] = face(json.getAsJsonObject(SIDES.get(i)), textures, name);
            }
            out.add(new Cube(name, bone, center, half, m.getUnnormalizedRotation(new Quaterniond()).normalize(), faces));
        }
    }

    private static Face face(JsonObject f, List<Texture> textures, String cube) throws IOException {
        JsonElement t = f.get("texture");
        if (t == null || t.isJsonNull()) return null;
        int id = t.getAsInt();
        if (id < 0 || id >= textures.size()) throw new IOException("cube '" + cube + "' uses texture " + id + " which does not exist");
        Texture texture = textures.get(id);
        JsonArray uv = f.getAsJsonArray("uv");
        double x = texture.frameWidth / texture.uvWidth, y = texture.frameHeight / texture.uvHeight;
        double u1 = uv.get(0).getAsDouble() * x, v1 = uv.get(1).getAsDouble() * y, u2 = uv.get(2).getAsDouble() * x, v2 = uv.get(3).getAsDouble() * y;
        return switch (f.has("rotation") ? f.get("rotation").getAsInt() : 0) {
            case 90 -> new Face(id, u1, v2, u2, v1, true);
            case 180 -> new Face(id, u2, v2, u1, v1, false);
            case 270 -> new Face(id, u2, v1, u1, v2, true);
            default -> new Face(id, u1, v1, u2, v2, false);
        };
    }

    private static List<Texture> readTextures(JsonObject root, List<String> warnings) throws IOException {
        JsonObject resolution = root.getAsJsonObject("resolution");
        Map<String, List<BufferedImage>> images = new HashMap<>(); // names may repeat
        List<JsonObject> list = new ArrayList<>();
        for (JsonElement e : root.getAsJsonArray("textures")) {
            JsonObject t = e.getAsJsonObject();
            String source = t.has("source") ? t.get("source").getAsString() : "";
            int comma = source.indexOf(',');
            if (!source.startsWith("data:") || comma < 0) throw new IOException("texture '" + t.get("name").getAsString() + "' is not embedded in the .bbmodel");
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(source.substring(comma + 1))));
            if (image == null) throw new IOException("texture '" + t.get("name").getAsString() + "' is not a readable image");
            images.computeIfAbsent(baseName(t), k -> new ArrayList<>()).add(image);
            list.add(t);
        }
        List<Texture> out = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        for (JsonObject t : list) {
            String name = baseName(t);
            int nth = seen.merge(name, 1, Integer::sum) - 1;
            List<BufferedImage> same = images.get(name), glows = images.getOrDefault(name + "_e", List.of());
            BufferedImage image = same.get(nth), glow = glows.isEmpty() ? null : glows.get(Math.min(nth, glows.size() - 1));
            if (nth == 0 && glow != null && same.size() + glows.size() > 2)
                warnings.add("Several textures are named '" + name + "' or '" + name + "_e', so CatArmor has to guess which glow belongs to which; give them different names");
            double uvWidth = number(t, "uv_width", resolution.get("width").getAsDouble());
            double uvHeight = number(t, "uv_height", resolution.get("height").getAsDouble());
            int frameHeight = Math.max(1, (int) Math.round(image.getWidth() * uvHeight / uvWidth));
            int frames = Math.max(1, image.getHeight() / frameHeight);
            if (frames == 1) frameHeight = image.getHeight();
            if (glow != null && (glow.getWidth() != image.getWidth() || glow.getHeight() != image.getHeight())) {
                warnings.add("'" + name + "_e' has a different size than '" + name + "' and was ignored");
                glow = null;
            }
            out.add(new Texture(name, image, glow, frames, Math.max(1, (int) number(t, "frame_time", 1)), image.getWidth(), frameHeight, uvWidth, uvHeight));
        }
        return out;
    }

    private static String baseName(JsonObject texture) {
        String n = texture.get("name").getAsString();
        return n.endsWith(".png") ? n.substring(0, n.length() - 4) : n;
    }

    private static Map<String, JsonObject> byUuid(JsonObject root, String key) {
        Map<String, JsonObject> map = new HashMap<>();
        if (root.has(key)) for (JsonElement e : root.getAsJsonArray(key)) map.put(e.getAsJsonObject().get("uuid").getAsString(), e.getAsJsonObject());
        return map;
    }

    private static JsonObject group(JsonObject node, Map<String, JsonObject> groups) {
        return groups.getOrDefault(node.get("uuid").getAsString(), node);
    }

    private static boolean exported(JsonObject o) {
        return !o.has("export") || o.get("export").getAsBoolean();
    }

    private static Matrix4d rotateAround(Matrix4d parent, JsonObject o) {
        Vector3d pivot = vector(o, "origin"), r = vector(o, "rotation");
        return new Matrix4d(parent).translate(pivot)
                .rotateZYX(Math.toRadians(r.z), Math.toRadians(r.y), Math.toRadians(r.x)).translate(-pivot.x, -pivot.y, -pivot.z);
    }

    private static Vector3d vector(JsonObject o, String key) {
        if (!o.has(key)) return new Vector3d();
        JsonArray a = o.getAsJsonArray(key);
        return new Vector3d(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }

    private static double number(JsonObject o, String key, double fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : fallback;
    }
}
