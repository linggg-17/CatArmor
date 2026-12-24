package dev.catarmor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.catarmor.ArmorModel.Bone;
import dev.catarmor.ArmorModel.Texture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Collects the resource pack as path -> bytes. */
public final class PackBuilder {
    public static final String NAMESPACE = "catarmor";

    /**
     * One overlay with the shader for each group of game versions. Clients on any other version load none and show the flat texture.
     *
     * @param folder   where the vanilla part of the shader lies in shaders/
     * @param min      first resource pack format of these versions, max the last
     * @param reversed depth is 1 at the camera and falls with the distance, as the game does since 26.2
     */
    record Shader(String versions, String folder, int min, int max, boolean reversed) {
        String overlay() {
            return NAMESPACE + "_" + versions.split("-")[0].replace('.', '_');
        }

        private String read(String file) throws IOException {
            String armor = resource("armor." + file.substring(file.length() - 3));
            return resource(folder + "/" + file).replace("//#armor", (reversed ? "#define CA_REVERSED\n" : "") + armor);
        }

        private static String resource(String path) throws IOException {
            try (InputStream in = PackBuilder.class.getResourceAsStream("/shaders/" + path)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }

    static final List<Shader> SHADERS = List.of(
            new Shader("1.21.6-1.21.8", "1_21_6", 63, 64, false),
            new Shader("1.21.9-1.21.11", "1_21_9", 69, 75, false),
            new Shader("26.1", "26_1", 84, 84, false),
            new Shader("26.2", "26_1", 88, 88, true),
            new Shader("26.3", "26_3", 97, 97, true));

    private final Map<String, byte[]> files = new TreeMap<>();

    public PackBuilder() throws IOException {
        for (Shader s : SHADERS) for (String f : new String[]{"entity.vsh", "entity.fsh"}) {
            files.put(s.overlay() + "/assets/minecraft/shaders/core/" + f, s.read(f).getBytes(StandardCharsets.UTF_8));
        }
        files.put("pack.mcmeta", mcmeta().getBytes(StandardCharsets.UTF_8));
    }

    public Map<String, byte[]> files() {
        return files;
    }

    /** Adds one armor set. Returns the item ids that exist for it: helmet, chestplate, leggings, boots. */
    public List<String> add(String set, ArmorModel model) throws IOException {
        List<String> items = new ArrayList<>();
        Map<String, byte[]> added = new TreeMap<>(); // a set that fails half way must not leave files behind
        if (!model.cubes(Bone.HEAD).isEmpty()) {
            helmet(set, model, added);
            items.add("helmet");
        }
        for (Piece piece : Piece.values()) {
            if (model.cubes(piece.bones).isEmpty()) continue;
            String id = set + "_" + piece.id;
            added.put(asset("textures/entity/equipment/" + piece.layer + "/" + id + ".png"), png(ArmorTexture.encode(model, piece, FlatArmor.layer(model, piece))));
            JsonObject texture = new JsonObject(), layers = new JsonObject(), equipment = new JsonObject();
            texture.addProperty("texture", NAMESPACE + ":" + id);
            JsonArray list = new JsonArray();
            list.add(texture);
            layers.add(piece.layer, list);
            equipment.add("layers", layers);
            added.put(asset("equipment/" + id + ".json"), json(equipment));

            BufferedImage icon = model.image("_" + piece.id);
            added.put(asset("textures/item/" + id + ".png"), png(icon != null ? icon : FlatArmor.icon(model, piece, 64)));
            JsonObject item = new JsonObject(), textures = new JsonObject();
            item.addProperty("parent", "minecraft:item/generated");
            textures.addProperty("layer0", NAMESPACE + ":item/" + id);
            item.add("textures", textures);
            item(id, item, added);
            items.add(piece.id);
        }
        files.putAll(added);
        return items;
    }

    private static void helmet(String set, ArmorModel model, Map<String, byte[]> out) throws IOException {
        TreeSet<Integer> used = new TreeSet<>();
        item(set + "_helmet", HelmetModel.build(model, NAMESPACE + ":item/" + set + "/", used), out);
        int n = model.textures().size();
        for (int i : used) {
            Texture t = model.textures().get(i % n);
            String path = asset("textures/item/" + set + "/" + HelmetModel.textureName(model, i) + ".png");
            out.put(path, png(i < n ? t.image() : t.glow()));
            if (t.frames() == 1) continue;
            JsonObject animation = new JsonObject(), meta = new JsonObject();
            animation.addProperty("frametime", t.frameTime());
            animation.addProperty("width", t.frameWidth());
            animation.addProperty("height", t.frameHeight());
            meta.add("animation", animation);
            out.put(path + ".mcmeta", json(meta));
        }
    }

    private static void item(String id, JsonObject model, Map<String, byte[]> out) {
        out.put(asset("models/item/" + id + ".json"), json(model));
        JsonObject inner = new JsonObject(), item = new JsonObject();
        inner.addProperty("type", "minecraft:model");
        inner.addProperty("model", NAMESPACE + ":item/" + id);
        item.add("model", inner);
        out.put(asset("items/" + id + ".json"), json(item));
    }

    private static String asset(String path) {
        return "assets/" + NAMESPACE + "/" + path;
    }

    private static byte[] json(JsonObject o) {
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /**
     * Old and new spelling of the version range side by side: clients before and after format 65 read different fields. New clients
     * only accept the old spelling, which old clients and pack plugins need, when some overlay is for an old client, like the first one.
     */
    static String mcmeta() {
        return """
                {
                  "pack": {
                    "description": "CatArmor 3D armor",
                    "pack_format": 46,
                    "supported_formats": [46, 65535],
                    "min_format": 46,
                    "max_format": 65535
                  },
                  "overlays": {
                    "entries": [
                      %s
                    ]
                  }
                }
                """.formatted(SHADERS.stream().map(s -> "{\"directory\": \"%s\", \"formats\": [%d, %d], \"min_format\": %d, \"max_format\": %d}"
                .formatted(s.overlay(), s.min, s.max, s.min, s.max)).collect(Collectors.joining(",\n      ")));
    }
}
