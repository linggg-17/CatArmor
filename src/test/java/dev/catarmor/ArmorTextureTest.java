package dev.catarmor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.catarmor.ArmorModel.Bone;
import dev.catarmor.ArmorModel.Cube;
import dev.catarmor.ArmorModel.Face;
import dev.catarmor.ArmorModel.Texture;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ArmorTextureTest {
    /** Noise with holes and glow, two textures: 32x32 still, 16x16 with 20 frames of 3 ticks. */
    private static String model(String outliner, String elements) throws IOException {
        return """
                {"resolution":{"width":32,"height":32},"elements":[%s],"outliner":[%s],"textures":[%s,%s,%s,%s]}"""
                .formatted(elements, outliner, texture("still", 32, 32, 32, 1, 1), texture("still_e", 32, 32, 32, 1, 2),
                        texture("strip", 16, 320, 16, 3, 3), texture("strip_e", 16, 320, 16, 3, 4));
    }

    private static String texture(String name, int w, int h, int uvHeight, int time, int seed) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(seed);
        boolean glow = name.endsWith("_e");
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) image.setRGB(x, y, random.nextInt(4) == 0 == glow ? 0xFF000000 | random.nextInt(1 << 24) : 0);
        return "{\"name\":\"%s.png\",\"uv_width\":%d,\"uv_height\":%d,\"frame_time\":%d,\"source\":\"data:image/png;base64,%s\"}"
                .formatted(name, w, uvHeight, time, Base64.getEncoder().encodeToString(PackBuilder.png(image)));
    }

    private static String cube(String id, String from, String to, String origin, String rotation, int texture, int faceRotation) {
        String face = "{\"uv\":[3,2,11.5,9],\"texture\":" + texture + ",\"rotation\":" + faceRotation + "}", flipped = "{\"uv\":[16,8,4,1],\"texture\":" + texture + "}";
        return """
                {"uuid":"%s","name":"%s","type":"cube","from":[%s],"to":[%s],"origin":[%s],"rotation":[%s],
                "faces":{"north":%s,"east":%s,"south":%s,"west":%s,"up":%s,"down":{"uv":[0,0,1,1],"texture":null}}}"""
                .formatted(id, id, from, to, origin, rotation, face, flipped, face, flipped, face);
    }

    private static String sample() throws IOException {
        String elements = String.join(",",
                cube("chest", "-5,12,-3", "5,24,3", "0,24,0", "0,45,0", 0, 0), cube("plate", "-3,14,-6", "3,20,-3.5", "0,18,-4", "20,0,0", 2, 90),
                cube("cape", "-4,1,5", "4,23,5", "0,23,5", "-9,5,13", 2, 0), cube("pauldron", "4,22,-4", "10,28,4", "5,22,0", "0,0,-30", 0, 270),
                cube("horn", "-18,26,-1", "-12,28,1", "-12,27,0", "0,30,40", 0, 180), cube("belt", "-4.5,10,-2.5", "4.5,13,2.5", "0,0,0", "0,0,0", 0, 0),
                cube("sole", "0,0,-2.5", "4,3,2.5", "0,0,0", "0,0,0", 2, 0), cube("cap", "-4,24,-4", "4,32,4", "0,24,0", "0,22.5,0", 2, 0));
        String outliner = """
                {"uuid":"g1","name":"body","origin":[0,24,0],"rotation":[0,0,0],"children":["chest",{"uuid":"g2","name":"front","origin":[0,20,-2],"rotation":[-20,10,5],"children":["plate","cape"]}]},
                {"uuid":"g3","name":"right_arm","origin":[5,22,0],"children":["pauldron"]},{"uuid":"g4","name":"left_arm","origin":[-5,22,0],"children":["horn"]},
                {"uuid":"g5","name":"waist","origin":[0,24,0],"children":["belt"]},{"uuid":"g6","name":"right_boot","origin":[1.9,12,0],"children":["sole"]},
                {"uuid":"g7","name":"head","origin":[0,24,0],"children":["cap"]},{"uuid":"g8","name":"camera","children":[]}""";
        return model(outliner, elements);
    }

    @Test
    void decodedPieceMatchesTheModel() throws IOException {
        ArmorModel model = ArmorModel.read(sample());
        assertEquals(List.of("Group 'camera' is not an armor bone and was skipped"), model.warnings());
        for (Piece piece : Piece.values()) assertRoundTrip(model, piece);
    }

    static void assertRoundTrip(ArmorModel model, Piece piece) throws IOException {
        assertMatches(model, piece, ArmorTexture.encode(model, piece, FlatArmor.layer(model, piece)));
    }

    private static void assertMatches(ArmorModel model, Piece piece, BufferedImage image) throws IOException {
        ArmorModel read = ArmorTexture.decode(image);
        List<Cube> want = java.util.Arrays.stream(piece.bones).filter(b -> b != null).flatMap(b -> model.cubes(b).stream()).toList();
        assertEquals(want.size(), read.cubes().size());
        java.util.Set<Cube> matched = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Cube a : want) { // clusters change the order: pair each cube with the nearest one of the same bone
            Cube b = read.cubes().stream().filter(c -> c.bone() == a.bone() && !matched.contains(c))
                    .min(java.util.Comparator.comparingDouble(c -> distance(a, c))).orElseThrow();
            matched.add(b);
            for (int c = 0; c < 8; c++) assertTrue(a.corner(c).distance(b.corner(c)) < 0.02, a.name() + " corner " + c + ": " + a.corner(c) + " / " + b.corner(c));
            for (int side = 0; side < 6; side++) {
                Face f = a.faces()[side], g = b.faces()[side];
                assertEquals(f == null, g == null, a.name() + " side " + side);
                if (f == null) continue;
                assertEquals(f.swap(), g.swap());
                assertFrames(model.textures().get(f.texture()), f, image, g);
            }
        }
    }

    private static double distance(Cube a, Cube b) {
        double sum = 0;
        for (int i = 0; i < 8; i++) sum += a.corner(i).distance(b.corner(i));
        return sum;
    }

    /** Every frame, a grid of points on the face. Frame positions follow the rule the shader uses. */
    private static void assertFrames(Texture t, Face f, BufferedImage packed, Face g) {
        int x0 = (int) Math.floor(Math.min(g.u1(), g.u2())), y0 = (int) Math.floor(Math.min(g.v1(), g.v2()));
        int w = Math.max(1, (int) Math.ceil(Math.max(g.u1(), g.u2())) - x0), h = Math.max(1, (int) Math.ceil(Math.max(g.v1(), g.v2())) - y0);
        int columns = Math.min(t.frames(), (packed.getWidth() - x0) / w);
        for (int frame = 0; frame < t.frames(); frame++) for (double s = 0.03; s < 1; s += 0.0617) for (double r = 0.03; r < 1; r += 0.0617) {
            int want = Tracer.texel(t, frame, (int) (f.u1() + (f.u2() - f.u1()) * s), (int) (f.v1() + (f.v2() - f.v1()) * r));
            int got = packed.getRGB((int) (g.u1() + (g.u2() - g.u1()) * s) + frame % columns * w, (int) (g.v1() + (g.v2() - g.v1()) * r) + frame / columns * h);
            assertEquals(Integer.toHexString(want), Integer.toHexString(got), t.name() + " frame " + frame);
        }
    }

    /** Blockbench turns x first, then y, then z, child before parent. Values worked out by hand. */
    @Test
    void rotationsFollowBlockbench() throws IOException {
        ArmorModel m = ArmorModel.read(model("{\"uuid\":\"g\",\"name\":\"body\",\"origin\":[0,24,0],\"rotation\":[0,0,90],\"children\":[\"a\"]}",
                cube("a", "1,24,0", "3,24,0", "0,24,0", "0,90,0", 0, 0)));
        // (2,0,0) turned 90 around y is (0,0,-2); turning that 90 around z changes nothing
        assertEquals(0, m.cubes().get(0).center().distance(new Vector3d(0, 0, -2)), 1e-9);
        m = ArmorModel.read(model("{\"uuid\":\"g\",\"name\":\"body\",\"origin\":[0,24,0],\"children\":[\"a\"]}", cube("a", "-1,26,-1", "1,26,1", "0,24,0", "90,90,0", 0, 0)));
        // (0,2,0) turned 90 around x is (0,0,2); then 90 around y is (2,0,0)
        assertEquals(0, m.cubes().get(0).center().distance(new Vector3d(2, 0, 0)), 1e-9);
    }

    @Test
    void flatArmorIsNeverEmpty() throws IOException {
        // A horn far away from the body: no ray from the body reaches it
        ArmorModel m = ArmorModel.read(model("{\"uuid\":\"g\",\"name\":\"right_arm\",\"origin\":[5,22,0],\"children\":[\"a\"]}", cube("a", "9,30,-1", "11,40,1", "9,30,0", "0,0,0", 0, 0)));
        BufferedImage flat = FlatArmor.layer(m, Piece.CHESTPLATE);
        assertEquals(255, flat.getRGB(44, 22) >>> 24);
        assertEquals(0, flat.getRGB(4, 22) >>> 24, "legs do not belong to the chestplate");
        BufferedImage packed = ArmorTexture.encode(m, Piece.CHESTPLATE, flat);
        assertEquals(flat.getRGB(44, 22), packed.getRGB(44 * packed.getWidth() / 64 + 1, 22 * packed.getHeight() / 32 + 1));
    }

    @Test
    void vanillaFormatAndPack() throws IOException {
        PackBuilder pack = new PackBuilder();
        assertEquals(List.of("helmet", "chestplate", "leggings", "boots"), pack.add("test", ArmorModel.read(sample())));
        Map<String, byte[]> files = pack.files();
        JsonObject equipment = json(files, "assets/catarmor/equipment/test_leggings.json");
        String texture = equipment.getAsJsonObject("layers").getAsJsonArray("humanoid_leggings").get(0).getAsJsonObject().get("texture").getAsString();
        assertTrue(files.containsKey("assets/catarmor/textures/entity/equipment/humanoid_leggings/" + texture.split(":")[1] + ".png"));
        JsonObject helmet = json(files, "assets/catarmor/models/item/test_helmet.json");
        assertEquals("y", helmet.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation").get("axis").getAsString());
        for (var t : helmet.getAsJsonObject("textures").entrySet()) assertTrue(files.containsKey("assets/catarmor/textures/" + t.getValue().getAsString().split(":")[1] + ".png"));
        assertTrue(files.containsKey("assets/catarmor/textures/item/test/strip.png.mcmeta"));
        assertNotNull(json(files, "pack.mcmeta").getAsJsonObject("overlays"));
        for (PackBuilder.Shader s : PackBuilder.SHADERS) for (String f : List.of("vsh", "fsh")) {
            String shader = new String(files.get(s.overlay() + "/assets/minecraft/shaders/core/entity." + f), StandardCharsets.UTF_8);
            assertTrue(shader.startsWith("#version") && shader.contains("caLimb") && !shader.contains("//#armor"), s.versions());
            assertEquals(s.reversed(), shader.contains("#define CA_REVERSED"), s.versions());
            if (s.reversed() && f.equals("vsh")) assertTrue(shader.contains("#define CA_BASE gl_BaseVertexARB"), "a draw starts at any vertex: " + s.versions());
        }
    }

    @Test
    void failedSetLeavesNothingBehind() throws IOException {
        PackBuilder pack = new PackBuilder();
        int before = pack.files().size();
        ArmorModel bad = ArmorModel.read(model("{\"uuid\":\"g\",\"name\":\"body\",\"children\":[\"a\"]}", cube("a", "0,400,0", "1,401,1", "0,0,0", "0,0,0", 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> pack.add("bad", bad));
        assertEquals(before, pack.files().size());
    }

    /** One 16x16 texture of a single color. */
    private static String plain(String name, int color) throws IOException {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 256; i++) image.setRGB(i % 16, i / 16, color);
        return "{\"name\":\"%s\",\"source\":\"data:image/png;base64,%s\"}".formatted(name, Base64.getEncoder().encodeToString(PackBuilder.png(image)));
    }

    /** A head with one cube for each of the first {@code cubes} textures. */
    private static ArmorModel head(int cubes, String... textures) throws IOException {
        List<String> elements = new java.util.ArrayList<>(), ids = new java.util.ArrayList<>();
        for (int i = 0; i < cubes; i++) {
            elements.add(cube("c" + i, "0,24,0", "4,28,4", "0,0,0", "0,0,0", i, 0));
            ids.add("\"c" + i + "\"");
        }
        return ArmorModel.read("{\"resolution\":{\"width\":16,\"height\":16},\"elements\":[%s],\"outliner\":[%s],\"textures\":[%s]}"
                .formatted(String.join(",", elements), group("head", "", String.join(",", ids)), String.join(",", textures)));
    }

    private static String group(String name, String extra, String children) {
        return "{\"uuid\":\"%s\",\"name\":\"%s\",%s\"children\":[%s]}".formatted("id_" + name, name, extra, children);
    }

    /** Texture file and color for each texture key of the helmet. */
    private static Map<String, String> helmetTextures(ArmorModel model) throws IOException {
        PackBuilder pack = new PackBuilder();
        pack.add("test", model);
        Map<String, String> out = new java.util.TreeMap<>();
        for (var t : json(pack.files(), "assets/catarmor/models/item/test_helmet.json").getAsJsonObject("textures").entrySet()) {
            String path = t.getValue().getAsString().split(":")[1];
            BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(pack.files().get("assets/catarmor/textures/" + path + ".png")));
            if (!t.getKey().equals("particle")) out.put(t.getKey(), path.substring(path.lastIndexOf('/') + 1) + " " + Integer.toHexString(image.getRGB(0, 0)));
        }
        return out;
    }

    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF, GREEN = 0xFF00FF00, WHITE = 0xFFFFFFFF;

    @Test
    void texturesWithTheSameNameKeepTheirImages() throws IOException {
        ArmorModel m = head(2, plain("texture", RED), plain("texture.png", BLUE));
        assertEquals(RED, m.textures().get(0).image().getRGB(0, 0));
        assertEquals(BLUE, m.textures().get(1).image().getRGB(0, 0));
        assertEquals(List.of(), m.warnings());
        assertEquals(Map.of("0", "texture ffff0000", "1", "texture_2 ff0000ff"), helmetTextures(m));

        // One glow belongs to every texture of that name, several are dealt out in order; both are a guess
        m = head(2, plain("texture", RED), plain("texture", BLUE), plain("texture_e", GREEN));
        for (int i = 0; i < 2; i++) assertEquals(GREEN, m.textures().get(i).glow().getRGB(0, 0));
        assertEquals(1, m.warnings().size());
        m = head(2, plain("texture", RED), plain("texture", BLUE), plain("texture_e", GREEN), plain("texture_e", WHITE));
        assertEquals(GREEN, m.textures().get(0).glow().getRGB(0, 0));
        assertEquals(WHITE, m.textures().get(1).glow().getRGB(0, 0));
        assertEquals(1, m.warnings().size());
        assertEquals(List.of(), head(2, plain("a", RED), plain("b", BLUE), plain("a_e", GREEN), plain("b_e", WHITE)).warnings());
    }

    @Test
    void helmetTexturesNeverShareAFile() throws IOException {
        assertEquals(Map.of("0", "gold ffff0000", "1", "gold_2 ff0000ff"), helmetTextures(head(2, plain("Gold", RED), plain("gold", BLUE))));
        assertEquals(Map.of("0", "a_b ffff0000", "1", "a_b_2 ff0000ff", "2", "a_b_2_2 ff00ff00"),
                helmetTextures(head(3, plain("a b", RED), plain("a_b", BLUE), plain("a_b_2", GREEN))));
        // "gold E" becomes the path of the glow of "gold"
        assertEquals(Map.of("0", "gold ffff0000", "0_e", "gold_e_2 ff00ff00", "1", "gold_e ff0000ff"),
                helmetTextures(head(2, plain("gold", RED), plain("gold E", BLUE), plain("gold_e", GREEN))));
        assertEquals(Map.of("0", "gold ffff0000", "0_e", "gold_e ff00ff00"), helmetTextures(head(1, plain("gold", RED), plain("gold_e", GREEN))));
    }

    @Test
    void negativeInflateLikeBlockbench() throws IOException {
        String plate = cube("a", "-3,14,-4", "3,20,-4", "0,0,0", "0,0,0", 0, 0).replace("\"type\"", "\"inflate\":-0.1,\"type\"");
        ArmorModel m = ArmorModel.read(model(group("body", "", "\"a\""), plate));
        assertEquals(0, m.cubes().get(0).half().distance(new Vector3d(2.9, 2.9, 0.1)), 1e-9);
        assertRoundTrip(m, Piece.CHESTPLATE);
    }

    @Test
    void piecesWithoutTexturedFacesAreLeftOut() throws IOException {
        String bare = "{\"uuid\":\"%s\",\"name\":\"bare\",\"from\":[0,0,0],\"to\":[1,1,1],\"faces\":{\"north\":{\"uv\":[0,0,1,1],\"texture\":null},\"up\":{\"uv\":[0,0,1,1]}}}";
        String elements = bare.formatted("x") + "," + bare.formatted("y") + "," + cube("a", "-3,14,-6", "3,20,-3", "0,0,0", "0,0,0", 0, 0);
        ArmorModel m = ArmorModel.read(model(group("head", "", "\"x\"") + "," + group("right_boot", "", "\"y\"") + "," + group("body", "", "\"a\""), elements));
        assertEquals(List.of("No cube of the helmet has a texture, so the set gets no helmet", "No cube of the boots has a texture, so the set gets no boots"), m.warnings());
        PackBuilder pack = new PackBuilder();
        assertEquals(List.of("chestplate"), pack.add("test", m));
        assertTrue(pack.files().keySet().stream().noneMatch(f -> f.contains("helmet") || f.contains("boots")));
        assertThrows(IOException.class, () -> ArmorModel.read(model(group("head", "", "\"x\""), elements)));
    }

    @Test
    void groupsWithExportOffAreLeftOut() throws IOException {
        String off = "\"export\":false,", a = cube("a", "-3,14,-6", "3,20,-3", "0,0,0", "0,0,0", 0, 0), elements = a + "," + a.replace("\"a\"", "\"b\"");
        ArmorModel m = ArmorModel.read(model(group("body", "\"export\":true,", "\"a\"," + group("inner", off, "\"b\"")) + "," + group("head", off, "\"b\"") + "," + group("camera", off, ""), elements));
        assertEquals(List.of("a"), m.cubes().stream().map(Cube::name).toList());
        assertEquals(List.of(), m.warnings());

        // Blockbench 5: the outliner only holds ids
        String five = model("{\"uuid\":\"id_body\",\"children\":[\"a\",{\"uuid\":\"id_inner\",\"children\":[\"b\"]}]},{\"uuid\":\"id_head\",\"children\":[\"b\"]}", elements);
        m = ArmorModel.read(five.replaceFirst("\\{", "{\"groups\":[" + group("body", "", "") + "," + group("inner", off, "") + "," + group("head", off, "") + "],"));
        assertEquals(List.of("a"), m.cubes().stream().map(Cube::name).toList());
        assertEquals(List.of(), m.warnings());

        String nothing = assertThrows(IOException.class, () -> ArmorModel.read(model(group("body", off, "\"a\""), elements))).getMessage();
        assertTrue(nothing.contains("Export"), nothing);
    }

    /** mvn test -Dcatarmor.model=path/to/set.bbmodel checks a real model and writes its pack to target/pack. */
    @Test
    void realModel() throws IOException {
        String path = System.getProperty("catarmor.model");
        org.junit.jupiter.api.Assumptions.assumeTrue(path != null);
        ArmorModel model = ArmorModel.read(Files.readString(Path.of(path)));
        System.out.println(model.cubes().size() + " cubes, warnings: " + model.warnings());
        for (Piece piece : Piece.values()) if (!model.cubes(piece.bones).isEmpty()) assertRoundTrip(model, piece);
        PackBuilder pack = new PackBuilder();
        String set = Path.of(path).getFileName().toString().replace(".bbmodel", "");
        System.out.println(pack.add(set, model));
        for (var e : pack.files().entrySet()) {
            Path out = Path.of("target/pack", e.getKey());
            Files.createDirectories(out.getParent());
            Files.write(out, e.getValue());
        }
    }

    /** Adding -Dcatarmor.packs=a.zip;b.zip follows the armor through packs other plugins built and compares it with the model. */
    @Test
    void finishedPacks() throws IOException {
        String path = System.getProperty("catarmor.model"), packs = System.getProperty("catarmor.packs");
        org.junit.jupiter.api.Assumptions.assumeTrue(path != null && packs != null);
        ArmorModel model = ArmorModel.read(Files.readString(Path.of(path)));
        String set = Path.of(path).getFileName().toString().replace(".bbmodel", "");
        for (String file : packs.split(";")) {
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
                for (Piece piece : Piece.values()) {
                    if (model.cubes(piece.bones).isEmpty()) continue;
                    JsonObject equipment = JsonParser.parseString(new String(zip.getInputStream(zip.getEntry("assets/catarmor/equipment/" + set + "_" + piece.id + ".json")).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                    String[] id = equipment.getAsJsonObject("layers").getAsJsonArray(piece.layer).get(0).getAsJsonObject().get("texture").getAsString().split(":");
                    String texture = "assets/" + id[0] + "/textures/entity/equipment/" + piece.layer + "/" + id[1] + ".png";
                    assertMatches(model, piece, javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(repair(zip.getInputStream(zip.getEntry(texture)).readAllBytes()))));
                }
                for (PackBuilder.Shader s : PackBuilder.SHADERS) for (String f : new String[]{"entity.vsh", "entity.fsh"}) {
                    String shader = s.overlay() + "/assets/minecraft/shaders/core/" + f;
                    assertArrayEquals(new PackBuilder().files().get(shader), zip.getInputStream(zip.getEntry(shader)).readAllBytes(), file + " " + shader);
                }
            }
            System.out.println(file + ": armor intact, shader " + PackFiles.problem(Path.of(file)));
        }
    }

    /** ItemsAdder breaks the checksums in PNG files on purpose. The game does not look at them, Java does. */
    private static byte[] repair(byte[] png) throws IOException {
        java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(png);
        var data = new java.io.ByteArrayOutputStream();
        var out = new java.io.ByteArrayOutputStream();
        out.write(png, 0, 33); // signature and IHDR
        for (int at = 33; at < png.length; at += in.getInt(at) + 12) {
            if (in.getInt(at + 4) == 0x49444154) data.write(png, at + 8, in.getInt(at));
        }
        byte[] zlib = data.toByteArray(), pixels;
        try (var inflate = new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(zlib, 2, zlib.length - 2), new java.util.zip.Inflater(true))) {
            pixels = inflate.readAllBytes();
        }
        data.reset();
        try (var deflate = new java.util.zip.DeflaterOutputStream(data)) {
            deflate.write(pixels);
        }
        out.write(java.nio.ByteBuffer.allocate(8).putInt(data.size()).putInt(0x49444154).array());
        data.writeTo(out);
        out.write(new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 'I', 'E', 'N', 'D', 0, 0, 0, 0});
        return out.toByteArray();
    }

    private static JsonObject json(Map<String, byte[]> files, String path) {
        assertTrue(files.containsKey(path), path);
        return JsonParser.parseString(new String(files.get(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
