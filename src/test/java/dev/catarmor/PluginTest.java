package dev.catarmor;

import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class PluginTest {
    @Test
    void verdictNamesTheRealCause() {
        List<Status> loaded = List.of(Status.ACCEPTED, Status.SUCCESSFULLY_LOADED);
        assertTrue(PlayerCheck.verdict(true, 774, loaded).startsWith("Bedrock"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.DECLINED)).contains("refused"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.FAILED_DOWNLOAD)).contains("did not load"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.ACCEPTED)).contains("still downloading"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of()).contains("no word"));
        assertTrue(PlayerCheck.verdict(false, 767, loaded).contains("older than 1.21.4"));
        for (int flat : new int[]{770, 778}) assertTrue(PlayerCheck.verdict(false, flat, loaded).contains("flat version"));
        for (int protocol = 771; protocol <= 777; protocol++) assertTrue(PlayerCheck.verdict(false, protocol, loaded).contains("should see 3D"));
    }

    @Test
    void mixedAnswersStayOpen() {
        // Checked in the client: a pack that was replaced or removed gets no last word, and the old pack may answer after a new one that failed
        for (List<Status> mixed : List.of(List.of(Status.FAILED_DOWNLOAD, Status.SUCCESSFULLY_LOADED), List.of(Status.SUCCESSFULLY_LOADED, Status.FAILED_RELOAD),
                List.of(Status.DECLINED, Status.SUCCESSFULLY_LOADED), List.of(Status.SUCCESSFULLY_LOADED, Status.DISCARDED))) {
            String verdict = PlayerCheck.verdict(false, 774, mixed);
            assertTrue(verdict.contains("cannot tell which one") && verdict.contains("should see 3D"), verdict);
            assertTrue(PlayerCheck.verdict(false, 770, mixed).contains("flat version"));
            assertTrue(PlayerCheck.verdict(true, 774, mixed).startsWith("Bedrock"));
        }
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.FAILED_DOWNLOAD, Status.ACCEPTED)).contains("still downloading"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.SUCCESSFULLY_LOADED, Status.DOWNLOADED)).contains("still downloading"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.ACCEPTED, Status.FAILED_DOWNLOAD)).contains("did not load on this client"));
        assertTrue(PlayerCheck.verdict(false, 774, List.of(Status.FAILED_DOWNLOAD, Status.DECLINED)).contains("refused"));
    }

    @Test
    void keepsTheLastAnswerOfEachPack() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        Map<UUID, Status> first = PlayerCheck.answered(null, a, Status.FAILED_DOWNLOAD), both = PlayerCheck.answered(first, b, Status.SUCCESSFULLY_LOADED);
        assertEquals(List.of(Status.SUCCESSFULLY_LOADED, Status.ACCEPTED), List.copyOf(PlayerCheck.answered(both, a, Status.ACCEPTED).values()));
        assertEquals(Map.of(a, Status.FAILED_DOWNLOAD), first, "a command may be reading it on another thread");
    }

    /** One cube in one group. */
    private static String model(String group) throws Exception {
        String texture = Base64.getEncoder().encodeToString(PackBuilder.png(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)));
        return """
                {"resolution":{"width":16,"height":16},"textures":[{"name":"t.png","source":"data:image/png;base64,%s"}],
                "elements":[{"uuid":"c","from":[-4,12,-2],"to":[4,24,2],"faces":{"north":{"uv":[0,0,8,8],"texture":0}}}],
                "outliner":[{"uuid":"g","name":"%s","children":["c"]},{"uuid":"h","name":"camera","children":[]}]}""".formatted(texture, group);
    }

    @Test
    void brokenModelKeepsItsLastVersion(@TempDir Path folder) throws Exception {
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        Path models = Files.createDirectories(folder.resolve("models")), bat = models.resolve("bat.bbmodel"), saved = folder.resolve("last-working/bat.bbmodel");
        Files.writeString(bat, model("body"));
        Files.writeString(models.resolve("cat.bbmodel"), model("head"));
        ArmorSets good = ArmorSets.read(folder, log);
        assertEquals(Map.of("bat", List.of("chestplate"), "cat", List.of("helmet")), good.pieces());
        assertEquals(List.of(), good.failed());
        assertEquals(2, good.warnings().size(), "each model has a group that is no armor bone");

        String nested = "{\"uuid\":\"n\",\"children\":[".repeat(20_000) + "]}".repeat(20_000); // a StackOverflowError, no exception
        for (String broken : List.of("", "{", "[]", model("tail"), model("body").replace("\"c\"]", nested + "]"))) {
            Files.writeString(bat, broken);
            ArmorSets now = ArmorSets.read(folder, log); // reads everything from disk, as after a restart
            assertEquals(good.pieces(), now.pieces());
            assertEquals(good.pack().files().keySet(), now.pack().files().keySet());
            for (String f : good.pack().files().keySet()) assertArrayEquals(good.pack().files().get(f), now.pack().files().get(f), f);
            assertEquals(1, now.failed().size());
            assertEquals(1, now.failed().getFirst().lines().count(), "one line in the chat");
            assertTrue(now.failed().getFirst().startsWith("bat.bbmodel: ") && now.failed().getFirst().endsWith("stays in use."), now.failed().getFirst());
        }

        Files.writeString(bat, model("left_boot"));
        assertEquals(List.of("boots"), ArmorSets.read(folder, log).pieces().get("bat"));
        Files.writeString(bat, "");
        assertEquals(List.of("boots"), ArmorSets.read(folder, log).pieces().get("bat"), "the newest version that worked");

        Files.delete(bat);
        ArmorSets removed = ArmorSets.read(folder, log);
        assertEquals(Set.of("cat"), removed.pieces().keySet());
        assertTrue(removed.failed().isEmpty() && removed.pack().files().keySet().stream().noneMatch(f -> f.contains("bat")));
        assertFalse(Files.exists(saved));

        Files.writeString(bat, "");
        Files.writeString(models.resolve("Cat 2.bbmodel"), model("body"));
        ArmorSets never = ArmorSets.read(folder, log);
        assertEquals(Set.of("cat"), never.pieces().keySet());
        assertEquals(2, never.failed().size());
        assertTrue(never.failed().stream().allMatch(f -> f.endsWith("It is not in the pack.")));
    }

    @Test
    void lockedFileLeavesNoHoleInThePack(@TempDir Path plugins) throws Exception {
        Files.createDirectories(plugins.resolve("CatArmor"));
        Map<String, byte[]> files = new TreeMap<>(new PackBuilder().files());
        files.put("assets/catarmor/old.json", new byte[0]);
        PackFiles.write(plugins, files, p -> true);
        files.remove("assets/catarmor/old.json");
        Path folder = plugins.resolve("ItemsAdder/contents/catarmor/resourcepack");
        try (FileInputStream open = new FileInputStream(folder.resolve("assets/catarmor/old.json").toFile())) {
            PackFiles.write(plugins, files, p -> true);
        } catch (IOException e) {
            // only Windows refuses to delete an open file
        }
        for (String f : files.keySet()) assertArrayEquals(files.get(f), Files.readAllBytes(folder.resolve(f)), f);
    }

    @Test
    void writesForEveryPluginAndDropsOldFiles(@TempDir Path plugins) throws Exception {
        Files.createDirectories(plugins.resolve("CatArmor"));
        Map<String, byte[]> files = new TreeMap<>(new PackBuilder().files());
        files.put("assets/catarmor/old.json", new byte[0]);
        PackFiles.write(plugins, files, p -> true);
        files.remove("assets/catarmor/old.json");
        PackFiles.write(plugins, files, p -> true);
        for (String root : List.of("ItemsAdder/contents/catarmor/resourcepack/", "CraftEngine/resources/catarmor/resourcepack/")) {
            for (PackBuilder.Shader s : PackBuilder.SHADERS) assertTrue(Files.exists(plugins.resolve(root + s.overlay() + "/assets/minecraft/shaders/core/entity.vsh")));
            assertFalse(Files.exists(plugins.resolve(root + "assets/catarmor/old.json")));
        }
        Path zip = plugins.resolve("Nexo/pack/external_packs/CatArmor.zip");
        assertNull(PackFiles.problem(zip));
        assertEquals(4, PackFiles.problems(plugins, p -> true).size(), "three packs not built yet, and three plugins sending one");
        assertEquals(1, PackFiles.problems(plugins, p -> p.equals("Nexo")).size());

        // Overlays only for new clients, but in the old spelling: the game would drop them all
        files.put("pack.mcmeta", PackBuilder.mcmeta().replaceFirst("\\{\"directory\": \"catarmor_1_21_6\".*?\\},", "").getBytes());
        PackFiles.write(plugins, files, p -> true);
        assertTrue(PackFiles.problem(zip).contains("ignore all overlays"));

        // Another pack with the same shader: harmless below CatArmor, a problem above it
        String mcmeta = PackBuilder.mcmeta(), entry = "{\"directory\":\"ia_overlay_x\",\"formats\":[63,64],\"min_format\":63,\"max_format\":[87,0]}";
        files.put("ia_overlay_x/assets/minecraft/shaders/core/entity.fsh", new byte[0]);
        files.put("pack.mcmeta", mcmeta.replace("\"entries\": [", "\"entries\": [" + entry + ",").getBytes());
        PackFiles.write(plugins, files, p -> true);
        assertNull(PackFiles.problem(zip));
        files.put("pack.mcmeta", mcmeta.replaceFirst("(?s)\\}\\s*\\]\\s*\\}\\s*\\}\\s*$", "}," + entry + "]}}").getBytes());
        PackFiles.write(plugins, files, p -> true);
        assertTrue(PackFiles.problem(zip).startsWith("players on 1.21.6-1.21.8, 1.21.9-1.21.11, 26.1 see flat armor") && PackFiles.problem(zip).contains("ia_overlay_x"));
        files.keySet().removeIf(f -> f.startsWith("catarmor_"));
        PackFiles.write(plugins, files, p -> true);
        assertTrue(PackFiles.problem(zip).contains("lacks"));
    }
}
