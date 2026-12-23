package dev.catarmor.mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Takes every view twice, once drawn by the shader of the pack and once by the mod. compare.py puts them side by side. */
public class ScreenshotTest implements FabricClientGameTest {
    private static final String[] PIECES = {"chestplate", "leggings", "boots"};
    private String armor;

    @Override
    public void runTest(ClientGameTestContext context) {
        String pack = System.getProperty("catarmor.pack");
        if (pack == null) throw new IllegalStateException("start with -Ppack=<pack.zip of the plugin>");
        CompletableFuture<?>[] reload = new CompletableFuture[1];
        context.runOnClient(game -> {
            try {
                Files.copy(Path.of(pack), game.getResourcePackDirectory().resolve("catarmor.zip"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            game.getResourcePackRepository().reload();
            if (!game.getResourcePackRepository().addPack("file/catarmor.zip")) throw new IllegalStateException("the game refuses the pack");
            reload[0] = game.reloadResourcePacks();
        });
        context.waitFor(game -> reload[0].isDone() && game.getOverlay() == null, 1200);
        armor = context.computeOnClient(game -> game.getResourceManager().listResources("equipment", id -> id.getNamespace().equals("catarmor") && id.getPath().endsWith("_chestplate.json"))
                .keySet().iterator().next().getPath().replace("equipment/", "").replace("_chestplate.json", ""));

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            for (String command : List.of("time set noon", "gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false", "gamemode spectator @a", "kill @e[type=!player]",
                    stand(-2, 0, "", false), stand(0, 0, "Pose:{LeftArm:[-60f,0f,-20f],RightArm:[-90f,20f,0f],LeftLeg:[25f,0f,0f],RightLeg:[-25f,0f,0f],Body:[0f,20f,0f]},", false),
                    stand(2, 0, "Pose:{LeftArm:[0f,0f,-100f],RightArm:[0f,0f,100f]},", false),
                    stand(20, 0, "Small:1b,", false), mob("zombie", 22, "IsBaby:1b,"), mob("skeleton", 24, ""),
                    stand(40, 0, "", true))) server.runCommand(command);
            context.waitTicks(20);
            server.runCommand("tick freeze");
            context.runOnClient(game -> game.options.hideGui = true);
            world.getClientWorld().waitForChunksRender();

            view(context, server, "front", 0, 1.2, 4.2, 180, 5);
            for (int step = 1; step <= 3; step++) { // the animation: other frames, the same in both pictures
                server.runCommand("tick step 7");
                context.waitTicks(10);
                shots(context, "step" + step);
            }
            view(context, server, "back", 0, 2.2, -4.2, 0, 15);
            view(context, server, "close", 0.6, 1.3, 1.5, 160, 5);
            view(context, server, "side", -4.5, 1.2, 0.6, 262, 0);
            view(context, server, "far", 0, 3, 25, 180, 5);
            view(context, server, "mobs", 22, 1.0, 3.8, 180, 5);
            view(context, server, "foil", 40, 1.2, 2.6, 180, 5);
            server.runCommand("time set midnight");
            view(context, server, "night", 0, 1.2, 4.2, 180, 5);
            server.runCommand("time set noon");
            server.runCommand("gamemode creative @a");
            for (String[] p : new String[][]{{"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}, {"head", "helmet"}})
                server.runCommand("item replace entity @p armor." + p[0] + " with netherite_" + p[1] + "[item_model=\"catarmor:" + armor + "_" + p[1] + "\",equippable={slot:" + p[0]
                        + (p[1].equals("helmet") ? "" : ",asset_id:\"catarmor:" + armor + "_" + p[1] + "\"") + "}]");
            server.runCommand("tp @p ~ ~ ~20 200 10");
            context.waitTicks(60); // the player is not frozen: let him land and stop swinging
            context.runOnClient(game -> game.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            shots(context, "player");
            server.runCommand("gamemode survival @a");
            context.waitTicks(5);
            context.runOnClient(game -> game.options.hideGui = false);
            context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
            shots(context, "inventory");
            context.setScreen(() -> null);
            bench(context, server);
        }
    }

    /** Whole frames with 50 suits of armor on screen, up to and including the graphics card. */
    private void bench(ClientGameTestContext context, TestServerContext server) {
        server.runCommand("gamemode spectator @a");
        server.runCommand("item replace entity @p armor.chest with air");
        for (int i = 0; i < 50; i++) server.runCommand("execute at @e[tag=origin,limit=1] run " + stand(100 + i % 10, i / 10, "", false));
        context.runOnClient(game -> {
            game.options.setCameraType(CameraType.FIRST_PERSON);
            game.getWindow().setWindowed(1920, 1080);
        });
        server.runCommand("execute at @e[tag=origin,limit=1] run tp @p ~104.5 ~1 ~9 180 10");
        context.waitTicks(40);
        for (int round = 0; round < 2; round++) for (String mode : List.of("flat", "pack", "mod")) {
            context.runOnClient(game -> {
                game.options.glintStrength().set(mode.equals("flat") ? 0.0 : 0.75);
                modDraws(mode.equals("mod"));
            });
            context.waitTicks(3);
            String result = context.computeOnClient(game -> {
                long[] times = new long[80];
                for (int i = 0; i < times.length; i++) {
                    long start = System.nanoTime();
                    game.gameRenderer.render(game.getDeltaTracker(), true);
                    GL11.glFinish();
                    times[i] = System.nanoTime() - start;
                }
                Arrays.sort(times);
                return "median " + times[40] / 10000 / 100.0 + " ms at " + game.getWindow().getWidth() + "x" + game.getWindow().getHeight();
            });
            System.out.println("BENCH " + mode + " " + result);
        }
        context.takeScreenshot(TestScreenshotOptions.of("bench").disableCounterPrefix());
    }

    private void view(ClientGameTestContext context, TestServerContext server, String name, double x, double height, double z, int yaw, int pitch) {
        server.runCommand("execute at @e[tag=origin,limit=1] run tp @p ~" + (x + 2) + " ~" + (height - 1.62) + " ~" + z + " " + yaw + " " + pitch);
        context.waitTicks(4);
        shots(context, name);
    }

    private void shots(ClientGameTestContext context, String name) {
        context.runOnClient(game -> modDraws(false));
        context.waitTick();
        context.takeScreenshot(TestScreenshotOptions.of(name + "-pack").disableCounterPrefix().withSize(1280, 720));
        context.runOnClient(game -> modDraws(true));
        context.waitTick();
        context.takeScreenshot(TestScreenshotOptions.of(name + "-mod").disableCounterPrefix().withSize(1280, 720));
    }

    /** Off: the mod believes these textures are ordinary, as if it were not installed. */
    private void modDraws(boolean on) {
        ArmorMesh.clear();
        if (on) return;
        for (String piece : PIECES) ArmorMesh.CACHE.put(Identifier.fromNamespaceAndPath("catarmor", "textures/entity/equipment/humanoid" + (piece.equals("leggings") ? "_leggings" : "") + "/" + armor + "_" + piece + ".png"), Optional.empty());
    }

    private String stand(int x, int z, String extra, boolean foil) {
        return "summon armor_stand ~" + x + " ~ ~" + z + " {ShowArms:1b,NoGravity:1b," + (x == -2 ? "Tags:[\"origin\"]," : "") + extra + equipment(foil) + "}";
    }

    private String mob(String type, int x, String extra) {
        return "summon " + type + " ~" + x + " ~ ~ {NoAI:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b," + extra + equipment(false) + "}";
    }

    private String equipment(boolean foil) {
        return "equipment:{head:" + item("helmet", "head", foil) + ",chest:" + item("chestplate", "chest", foil) + ",legs:" + item("leggings", "legs", foil) + ",feet:" + item("boots", "feet", foil) + "}";
    }

    private String item(String piece, String slot, boolean foil) {
        return "{id:\"minecraft:netherite_" + piece + "\",count:1,components:{\"minecraft:item_model\":\"catarmor:" + armor + "_" + piece + "\"," + (foil ? "\"minecraft:enchantment_glint_override\":true," : "")
                + "\"minecraft:equippable\":{slot:\"" + slot + "\"" + (piece.equals("helmet") ? "" : ",asset_id:\"catarmor:" + armor + "_" + piece + "\"") + "}}}";
    }
}
