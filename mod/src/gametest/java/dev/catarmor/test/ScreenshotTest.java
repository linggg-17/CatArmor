package dev.catarmor.test;

import dev.catarmor.test.mixin.CreateWorldScreenMixin;
import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Takes every view twice, once drawn by the shader of the pack and once by the mod. compare.py puts them side by side.
 * Drives the client from a thread of its own, so it runs on every loader. Without CatArmor it only takes the picture of vanilla armor.
 */
public final class ScreenshotTest {
    private static final String[] PIECES = {"chestplate", "leggings", "boots"};
    private static Minecraft game;
    private static Class<?> mesh; // null without CatArmor
    private static String armor;
    private static double ground;

    public static void start(Minecraft minecraft) {
        game = minecraft;
        Thread thread = new Thread(() -> {
            try {
                run();
                System.out.println("CATARMOR TEST DONE");
                game.execute(game::stop);
            } catch (Throwable e) {
                e.printStackTrace();
                Runtime.getRuntime().halt(1);
            }
        }, "catarmor-test");
        thread.setDaemon(true);
        thread.start();
    }

    private static void run() throws Exception {
        try {
            mesh = Class.forName("dev.catarmor.mod.ArmorMesh");
        } catch (ClassNotFoundException e) {
            System.out.println("CatArmor is not installed");
        }
        waitFor("the title screen", () -> game.screen != null && game.getOverlay() == null);
        onGame(() -> {
            game.options.pauseOnLostFocus = false;
            game.options.renderDistance().set(5); // all of it is there when the pictures start
            game.options.enableVsync().set(false);
            game.options.framerateLimit().set(260);
            game.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED); // nobody touches the mouse, which would slow the game down
            game.options.cloudStatus().set(CloudStatus.OFF);
            game.options.glintSpeed().set(0.0);
            game.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            if (!game.getResourcePackRepository().getSelectedIds().contains("file/catarmor.zip")) throw new IllegalStateException("the pack is not on: start with -Ppack=<pack.zip of the plugin>");
        });
        armor = onGame(() -> game.getResourceManager().listResources("equipment", id -> id.getNamespace().equals("catarmor") && id.getPath().endsWith("_chestplate.json"))
                .keySet().iterator().next().getPath().replace("equipment/", "").replace("_chestplate.json", ""));

        onGame(() -> CreateWorldScreen.openFresh(game, () -> {}));
        waitFor("the world menu", () -> game.screen instanceof CreateWorldScreen);
        onGame(() -> {
            WorldCreationUiState world = ((CreateWorldScreen) game.screen).getUiState();
            world.setWorldType(world.getNormalPresetList().stream().filter(type -> type.preset().is(WorldPresets.FLAT)).findFirst().orElseThrow());
            world.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            world.setSeed("1");
            world.setDifficulty(Difficulty.PEACEFUL); // no slimes before the game rules are set
            ((CreateWorldScreenMixin) game.screen).catarmor$create();
        });
        waitFor("the world", () -> game.player != null && game.screen == null && game.getOverlay() == null);
        ground = Math.floor(game.player.getY());
        ticks(20);
        // Game rules have other names before 1.21.11. The game only complains about those it does not know.
        for (String command : List.of("time set noon", "gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false",
                "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false", "difficulty easy", "gamemode spectator @a", "kill @e[type=!player]",
                stand(-2, 0, "", false), stand(0, 0, "Pose:{LeftArm:[-60f,0f,-20f],RightArm:[-90f,20f,0f],LeftLeg:[25f,0f,0f],RightLeg:[-25f,0f,0f],Body:[0f,20f,0f]},", false),
                stand(2, 0, "Pose:{LeftArm:[0f,0f,-100f],RightArm:[0f,0f,100f]},", false),
                stand(20, 0, "Small:1b,", false), mob("zombie", 22, "IsBaby:1b,"), mob("skeleton", 24, ""),
                stand(40, 0, "", true), vanilla(60, false), vanilla(62, true))) command(command);
        ticks(20);
        command("tick freeze");
        onGame(() -> game.options.hideGui = !game.options.hideGui);

        camera(61, 1.2, 3.2, 180, 5);
        ticks(60);
        picture("vanilla");
        if (mesh == null) return;

        view("front", 0, 1.2, 4.2, 180, 5);
        for (int step = 1; step <= 3; step++) { // the animation: other frames, the same in both pictures
            command("tick step 7");
            ticks(30); // the server corrects the clock of the client every 20 ticks
            shots("step" + step);
        }
        view("back", 0, 2.2, -4.2, 0, 15);
        view("close", 0.6, 1.3, 1.5, 160, 5);
        view("side", -4.5, 1.2, 0.6, 262, 0);
        view("far", 0, 3, 25, 180, 5);
        view("mobs", 22, 1.0, 3.8, 180, 5);
        view("foil", 40, 1.2, 2.6, 180, 5);
        command("fill ~-1 ~ ~1 ~1 ~ ~1 stone");
        view("wall", 0, 1.2, 4.2, 180, 5); // hidden behind blocks
        command("fill ~-1 ~ ~1 ~1 ~ ~1 air");
        command("time set midnight");
        view("night", 0, 1.2, 4.2, 180, 5);
        command("time set noon");
        command("gamemode creative @a");
        for (String[] p : new String[][]{{"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}, {"head", "helmet"}})
            command("item replace entity @p armor." + p[0] + " with netherite_" + p[1] + "[item_model=\"catarmor:" + armor + "_" + p[1] + "\",equippable={slot:" + p[0]
                    + (p[1].equals("helmet") ? "" : ",asset_id:\"catarmor:" + armor + "_" + p[1] + "\"") + "}]");
        command("tp @p ~ ~ ~20 200 10");
        ticks(60); // the player is not frozen: let him land and stop swinging
        onGame(() -> game.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        ticks(20);
        shots("player");
        command("gamemode survival @a");
        ticks(5);
        onGame(() -> game.options.hideGui = !game.options.hideGui);
        onGame(() -> game.setScreen(new InventoryScreen(game.player)));
        ticks(10);
        shots("inventory");
        onGame(() -> game.setScreen(null));
        bench();
    }

    /** Frames per second with 50 suits of armor on screen. */
    private static void bench() throws Exception {
        command("gamemode spectator @a");
        command("item replace entity @p armor.chest with air");
        for (int i = 0; i < 50; i++) command(stand(100 + i % 10, i / 10, "", false));
        onGame(() -> {
            game.options.setCameraType(CameraType.FIRST_PERSON);
            game.getWindow().setWindowed(1920, 1080);
        });
        camera(104.5, 2.6, 9, 180, 10);
        ticks(40);
        for (String mode : List.of("flat", "pack", "mod")) {
            onGame(() -> game.options.glintStrength().set(mode.equals("flat") ? 0.0 : 0.75));
            modDraws(mode.equals("mod"));
            Thread.sleep(3000); // the game counts once per second
            System.out.println("BENCH " + mode + " " + onGame(game::getFps) + " fps at " + game.getWindow().getWidth() + "x" + game.getWindow().getHeight());
        }
        picture("bench");
    }

    private static void camera(double x, double height, double z, int yaw, int pitch) throws Exception {
        command("tp @p ~" + x + " ~" + (height - 1.62) + " ~" + z + " " + yaw + " " + pitch);
    }

    private static void view(String name, double x, double height, double z, int yaw, int pitch) throws Exception {
        camera(x, height, z, yaw, pitch);
        ticks(30); // new pieces of the ground fade in
        shots(name);
    }

    private static void shots(String name) throws Exception {
        modDraws(false);
        picture(name + "-pack");
        modDraws(true);
        picture(name + "-mod");
    }

    private static void picture(String name) throws Exception {
        ticks(3); // so that at least one whole frame shows the last change
        Path file = game.gameDirectory.toPath().resolve("screenshots").resolve(name + ".png");
        Files.createDirectories(file.getParent());
        CompletableFuture<Void> done = new CompletableFuture<>();
        onGame(() -> Screenshot.takeScreenshot(game.getMainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(file);
                done.complete(null);
            } catch (Exception e) {
                done.completeExceptionally(e);
            }
        }));
        done.get(30, TimeUnit.SECONDS);
    }

    /** Off: the mod believes these textures are ordinary, as if it were not installed. */
    private static void modDraws(boolean on) throws Exception {
        Field field = mesh.getDeclaredField("CACHE");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Identifier, Optional<?>> cache = (Map<Identifier, Optional<?>>) field.get(null);
        onGame(() -> {
            try {
                mesh.getMethod("clear").invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            if (on) return;
            for (String piece : PIECES)
                cache.put(Identifier.fromNamespaceAndPath("catarmor", "textures/entity/equipment/humanoid" + (piece.equals("leggings") ? "_leggings" : "") + "/" + armor + "_" + piece + ".png"), Optional.empty());
        });
    }

    private static void onGame(Runnable action) throws Exception {
        game.submit(action).get(60, TimeUnit.SECONDS);
    }

    private static <T> T onGame(Supplier<T> action) throws Exception {
        return game.submit(action).get(60, TimeUnit.SECONDS);
    }

    /** Places in commands are relative to the ground in the middle of the world. */
    private static void command(String command) throws Exception {
        IntegratedServer server = game.getSingleplayerServer();
        server.submit(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withPosition(new Vec3(0.5, ground, 0.5)), command)).get(60, TimeUnit.SECONDS);
    }

    private static void ticks(int count) throws Exception {
        int end = game.player.tickCount + count;
        waitFor(count + " ticks", () -> game.player.tickCount >= end);
    }

    private static void waitFor(String what, BooleanSupplier ready) throws Exception {
        long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (!ready.getAsBoolean()) {
            if (System.nanoTime() > end) throw new IllegalStateException("waited too long for " + what);
            Thread.sleep(5);
        }
    }

    private static String stand(int x, int z, String extra, boolean foil) {
        return "summon armor_stand ~" + x + " ~ ~" + z + " {ShowArms:1b,NoGravity:1b," + extra + equipment(foil) + "}";
    }

    private static String mob(String type, int x, String extra) {
        return "summon " + type + " ~" + x + " ~ ~ {NoAI:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b," + extra + equipment(false) + "}";
    }

    /** Diamond armor with a trim. */
    private static String vanilla(int x, boolean foil) {
        StringBuilder items = new StringBuilder();
        for (String[] p : new String[][]{{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}})
            items.append(p[0]).append(":{id:\"minecraft:diamond_").append(p[1]).append("\",count:1,components:{").append(foil ? "\"minecraft:enchantment_glint_override\":true," : "")
                    .append("\"minecraft:trim\":{material:\"minecraft:gold\",pattern:\"minecraft:silence\"}}},");
        return "summon armor_stand ~" + x + " ~ ~ {ShowArms:1b,NoGravity:1b,equipment:{" + items + "}}";
    }

    private static String equipment(boolean foil) {
        return "equipment:{head:" + item("helmet", "head", foil) + ",chest:" + item("chestplate", "chest", foil) + ",legs:" + item("leggings", "legs", foil) + ",feet:" + item("boots", "feet", foil) + "}";
    }

    private static String item(String piece, String slot, boolean foil) {
        return "{id:\"minecraft:netherite_" + piece + "\",count:1,components:{\"minecraft:item_model\":\"catarmor:" + armor + "_" + piece + "\"," + (foil ? "\"minecraft:enchantment_glint_override\":true," : "")
                + "\"minecraft:equippable\":{slot:\"" + slot + "\"" + (piece.equals("helmet") ? "" : ",asset_id:\"catarmor:" + armor + "_" + piece + "\"") + "}}}";
    }
}
