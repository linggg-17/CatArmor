package dev.catarmor;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class CatArmor extends JavaPlugin implements Listener {
    /** Set id -> pieces it has. Replaced as a whole after a build, never changed in place. */
    private volatile Map<String, List<String>> sets = Map.of();
    // On Folia every region has its own thread, so commands and events may come from several at once
    private final AtomicBoolean building = new AtomicBoolean();
    private final Map<UUID, Map<UUID, PlayerResourcePackStatusEvent.Status>> packs = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        build(); // on the main thread on purpose: the pack plugins must not start before the files are there
    }

    private Path models() {
        return getDataPath().resolve("models");
    }

    private boolean installed(String plugin) {
        return getServer().getPluginManager().getPlugin(plugin) != null;
    }

    /** Reads every model and writes the pack. One broken model never stops the others. */
    private boolean build() {
        try {
            Files.createDirectories(models());
            PackBuilder pack = new PackBuilder();
            Map<String, List<String>> built = new TreeMap<>();
            List<Path> files;
            try (Stream<Path> list = Files.list(models())) {
                files = list.filter(f -> f.toString().endsWith(".bbmodel")).sorted().toList();
            }
            for (Path file : files) {
                String set = file.getFileName().toString().replace(".bbmodel", "");
                try {
                    if (!set.matches("[a-z0-9_-]+")) throw new IOException("the file name may only use a-z, 0-9, _ and -");
                    ArmorModel model = ArmorModel.read(Files.readString(file));
                    model.warnings().forEach(w -> getLogger().warning(set + ": " + w));
                    List<String> pieces = pack.add(set, model);
                    if (pieces.isEmpty()) throw new IOException("no cubes in the groups head, body, waist, left_arm, right_arm, left_leg, right_leg, left_boot, right_boot");
                    built.put(set, pieces);
                } catch (IOException | RuntimeException e) {
                    getLogger().log(Level.SEVERE, "Skipped " + file.getFileName() + ": " + e.getMessage(), e instanceof IOException ? null : e);
                }
            }
            PackFiles.write(getDataPath().getParent(), pack.files(), this::installed);
            sets = built;
            getLogger().info("Built " + built.size() + " of " + files.size() + " armor sets from " + models());
            return true;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not write the resource pack", e);
            return false;
        }
    }

    private void reload(CommandSender sender) {
        if (!building.compareAndSet(false, true)) {
            sender.sendMessage(Component.text("Already rebuilding.", NamedTextColor.RED));
            return;
        }
        getServer().getAsyncScheduler().runNow(this, async -> {
            boolean ok = build();
            getServer().getGlobalRegionScheduler().run(this, task -> { // where Folia wants console commands to run
                building.set(false);
                if (!ok) {
                    sender.sendMessage(Component.text("Failed, see the console.", NamedTextColor.RED));
                    return;
                }
                sender.sendMessage(Component.text("Armor sets: " + String.join(", ", sets.keySet()), NamedTextColor.GREEN));
                PackFiles.PLUGINS.forEach((plugin, p) -> {
                    if (installed(plugin)) Bukkit.dispatchCommand(getServer().getConsoleSender(), p.reload());
                });
            });
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("reload")) {
            reload(sender);
            return true;
        }
        if (args.length < 2 || !action.equals("give") && !action.equals("check")) return false;
        Player player = getServer().getPlayerExact(args[1]);
        if (player == null) {
            sender.sendMessage(Component.text(args[1] + " is not online.", NamedTextColor.RED));
            return true;
        }
        if (action.equals("check")) {
            PlayerCheck.report(player, packs.getOrDefault(player.getUniqueId(), Map.of())).forEach(sender::sendMessage);
            PackFiles.problems(getDataPath().getParent(), this::installed).forEach(p -> sender.sendMessage(Component.text(p, NamedTextColor.RED)));
            return true;
        }
        List<String> pieces = args.length < 3 ? null : sets.get(args[2]);
        if (pieces == null || args.length > 3 && !pieces.contains(args[3])) {
            sender.sendMessage(Component.text(pieces == null ? "Armor sets: " + String.join(", ", sets.keySet()) : "Pieces: " + String.join(", ", pieces), NamedTextColor.RED));
            return true;
        }
        List<String> wanted = args.length > 3 ? List.of(args[3]) : pieces;
        player.getScheduler().run(this, task -> { // on Folia only the thread of the player's region may touch the inventory
            for (String piece : wanted) {
                player.getInventory().addItem(item(args[2], piece)).values().forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest));
            }
        }, null);
        return true;
    }

    private static ItemStack item(String set, String piece) {
        ItemStack item = new ItemStack(Material.valueOf("NETHERITE_" + piece.toUpperCase(Locale.ROOT)));
        ItemMeta meta = item.getItemMeta();
        NamespacedKey id = new NamespacedKey(PackBuilder.NAMESPACE, set + "_" + piece);
        String name = Arrays.stream((set + "_" + piece).split("[_-]+")).filter(w -> !w.isEmpty())
                .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1)).collect(Collectors.joining(" "));
        meta.itemName(Component.text(name));
        meta.setItemModel(id);
        EquippableComponent worn = meta.getEquippable();
        worn.setSlot(item.getType().getEquipmentSlot());
        worn.setModel(worn.getSlot() == EquipmentSlot.HEAD ? null : id); // without a model the helmet is drawn as an item, in 3D on every client
        meta.setEquippable(worn);
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        boolean give = args[0].equalsIgnoreCase("give");
        List<String> options = switch (args.length) {
            case 1 -> List.of("give", "check", "reload");
            case 2 -> args[0].equalsIgnoreCase("reload") ? List.of() : null; // null: player names
            case 3 -> give ? List.copyOf(sets.keySet()) : List.of();
            case 4 -> give ? sets.getOrDefault(args[2], List.of()) : List.of();
            default -> List.of();
        };
        return options == null ? null : options.stream().filter(o -> o.startsWith(args[args.length - 1])).toList();
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        packs.computeIfAbsent(event.getPlayer().getUniqueId(), k -> new ConcurrentHashMap<>()).put(event.getID(), event.getStatus());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        packs.remove(event.getPlayer().getUniqueId());
    }
}
