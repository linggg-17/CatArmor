package dev.catarmor;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Why a player may not see 3D armor. */
final class PlayerCheck {
    private PlayerCheck() {
    }

    /** First client that reads assets/x/equipment, and the first and last one with a shader in {@link PackBuilder#SHADERS}. */
    static final int V1_21_4 = 769, V1_21_6 = 771, V26_3 = 777;

    static List<Component> report(Player player, Map<UUID, Status> packs) {
        boolean bedrock = bedrock(player.getUniqueId());
        int protocol = protocol(player);
        Collection<Status> statuses = !packs.isEmpty() || player.getResourcePackStatus() == null ? packs.values() : List.of(player.getResourcePackStatus());
        String brand = player.getClientBrandName();
        return List.of(
                Component.text("CatArmor check: " + player.getName(), NamedTextColor.GOLD),
                line("Client", (bedrock ? "Bedrock" : "Java " + versionName(protocol)) + (brand == null ? "" : " (" + brand + ")")),
                line("Resource pack", statuses.isEmpty() ? "no answer from the client" : String.join(", ", statuses.stream().map(s -> s.name().toLowerCase().replace('_', ' ')).toList())),
                Component.text(verdict(bedrock, protocol, statuses), NamedTextColor.YELLOW));
    }

    private static Component line(String name, String value) {
        return Component.text(name + ": ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE));
    }

    static String verdict(boolean bedrock, int protocol, Collection<Status> packs) {
        if (bedrock) return "Bedrock clients cannot load Java resource packs, so this player cannot see CatArmor armor.";
        if (packs.isEmpty()) return "The server has no word of this player loading a pack. Check that your pack plugin really sends one. If a proxy sends the pack, this line cannot be trusted.";
        if (packs.contains(Status.DECLINED)) return "The player refused the resource pack and sees no body armor at all. They have to edit the server in their server list, set Server Resource Packs to Enabled and join again.";
        if (packs.stream().anyMatch(s -> s.name().startsWith("FAILED") || s == Status.INVALID_URL || s == Status.DISCARDED)) return "The resource pack did not load on this client, so it shows no body armor at all. Let them join again. If it keeps failing, check that the download address is reachable from outside, and look at the client log.";
        if (!packs.contains(Status.SUCCESSFULLY_LOADED)) return "The client is still downloading the pack. Check again in a moment.";
        if (protocol < V1_21_4) return "This client is older than 1.21.4 and cannot read the armor in the pack. It shows the plain base item, or nothing.";
        if (protocol < V1_21_6 || protocol > V26_3) return "This player sees the flat version of the armor. 3D needs a client from 1.21.6 to 26.3.";
        return "This player should see 3D armor. If it looks flat: turn off shader packs (Iris, OptiFine) or, from 1.21.9 to 26.3, install the CatArmor client mod, and set Glint Strength above 0% in Options > Accessibility.";
    }

    /** ViaVersion knows the real client version, the server itself only sees its own. */
    private static int protocol(Player player) {
        if (Bukkit.getPluginManager().isPluginEnabled("ViaVersion")) {
            try {
                Object api = Class.forName("com.viaversion.viaversion.api.Via").getMethod("getAPI").invoke(null);
                return (int) Class.forName("com.viaversion.viaversion.api.ViaAPI").getMethod("getPlayerVersion", UUID.class).invoke(api, player.getUniqueId());
            } catch (ReflectiveOperationException | LinkageError e) {
                Bukkit.getLogger().warning("[CatArmor] Could not ask ViaVersion for the client version: " + e);
            }
        }
        return player.getProtocolVersion();
    }

    private static String versionName(int protocol) {
        return switch (protocol) {
            case 767 -> "1.21/1.21.1";
            case 768 -> "1.21.2/1.21.3";
            case 769 -> "1.21.4";
            case 770 -> "1.21.5";
            case 771 -> "1.21.6";
            case 772 -> "1.21.7/1.21.8";
            case 773 -> "1.21.9/1.21.10";
            case 774 -> "1.21.11";
            case 775 -> "26.1";
            case 776 -> "26.2";
            case 777 -> "26.3";
            default -> (protocol < 767 ? "older than 1.21" : "newer than 26.3") + ", protocol " + protocol;
        };
    }

    private static boolean bedrock(UUID player) {
        if (player.getMostSignificantBits() == 0) return true; // the ids Floodgate hands out, also visible behind a proxy
        return ask("floodgate", "org.geysermc.floodgate.api.FloodgateApi", "getInstance", "isFloodgatePlayer", player)
                || ask("Geyser-Spigot", "org.geysermc.geyser.api.GeyserApi", "api", "isBedrockPlayer", player);
    }

    private static boolean ask(String plugin, String type, String instance, String question, UUID player) {
        if (!Bukkit.getPluginManager().isPluginEnabled(plugin)) return false;
        try {
            Class<?> api = Class.forName(type);
            return (boolean) api.getMethod(question, UUID.class).invoke(api.getMethod(instance).invoke(null), player);
        } catch (ReflectiveOperationException | LinkageError e) {
            Bukkit.getLogger().warning("[CatArmor] Could not ask " + plugin + " about this player: " + e);
            return false;
        }
    }
}
