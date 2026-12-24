package dev.catarmor;

import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
