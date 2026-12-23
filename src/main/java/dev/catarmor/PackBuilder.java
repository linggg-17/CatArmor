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

/** Collects the resource pack as path -> bytes. */
public final class PackBuilder {
    public static final String NAMESPACE = "catarmor";
    /** Overlay with the shader for 1.21.11 only. Clients on any other version do not load it and show the flat texture. */
    static final String OVERLAY = "catarmor_1_21_11";
    static final int OVERLAY_FORMAT = 75;

    private final Map<String, byte[]> files = new TreeMap<>();

    public PackBuilder() throws IOException {
        for (String f : new String[]{"entity.vsh", "entity.fsh"}) {
            try (InputStream in = PackBuilder.class.getResourceAsStream("/shaders/1_21_11/" + f)) {
                files.put(OVERLAY + "/assets/minecraft/shaders/core/" + f, in.readAllBytes());
            }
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
     * only accept the old spelling, which old clients and pack plugins need, when some overlay is for an old client. The first one is
     * there for that alone and has no files.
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
                      {
                        "directory": "catarmor_none",
                        "formats": [46, 64],
                        "min_format": 46,
                        "max_format": 64
                      },
                      {
                        "directory": "%s",
                        "formats": [%d, %d],
                        "min_format": %d,
                        "max_format": %d
                      }
                    ]
                  }
                }
                """.formatted(OVERLAY, OVERLAY_FORMAT, OVERLAY_FORMAT, OVERLAY_FORMAT, OVERLAY_FORMAT);
    }
}
