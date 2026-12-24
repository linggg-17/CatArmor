package dev.catarmor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * What the models folder holds. A model that stops working keeps its last version, so nobody who wears it loses the armor.
 *
 * @param pieces   set id -> pieces it has
 * @param failed   one line for each file that does not work: why, and what players see now
 * @param warnings about models that do work
 */
record ArmorSets(PackBuilder pack, Map<String, List<String>> pieces, List<String> failed, List<String> warnings) {
    private static final String TYPE = ".bbmodel";

    /** @param folder plugins/CatArmor */
    static ArmorSets read(Path folder, Logger log) throws IOException {
        Path models = Files.createDirectories(folder.resolve("models")), saved = folder.resolve("last-working");
        ArmorSets out = new ArmorSets(new PackBuilder(), new TreeMap<>(), new ArrayList<>(), new ArrayList<>());
        List<Path> files = list(models);
        for (Path file : files) {
            String name = file.getFileName().toString(), set = name.replace(TYPE, "");
            if (!set.matches("[a-z0-9_-]+")) {
                out.failed.add(name + ": the file name may only use a-z, 0-9, _ and -. It is not in the pack.");
                log.severe(out.failed.getLast());
                continue;
            }
            Path copy = saved.resolve(set + TYPE);
            try {
                String json = Files.readString(file);
                out.add(set, json);
                out.keep(copy, json);
            } catch (IOException | RuntimeException | VirtualMachineError e) { // one model may be too big or nested too deep
                boolean old = Files.exists(copy) && out.addOld(set, copy, log);
                boolean ours = e.getClass() == IOException.class;
                String why = (ours ? e.getMessage() : e.toString()).lines().findFirst().orElse(""); // Gson adds a line with a link
                out.failed.add(name + ": " + why + ". " + (old ? "The last version that worked stays in use." : "It is not in the pack."));
                log.log(Level.SEVERE, out.failed.getLast(), ours ? null : e);
            }
        }
        for (Path copy : list(saved)) {
            if (files.contains(models.resolve(copy.getFileName()))) continue;
            try {
                Files.delete(copy);
            } catch (IOException e) {
                out.warnings.add("Could not delete " + copy + ": " + e);
            }
        }
        out.warnings.forEach(log::warning);
        return out;
    }

    private static List<Path> list(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> list = Files.list(folder)) {
            return list.filter(f -> f.toString().endsWith(TYPE)).sorted().toList();
        }
    }

    private void add(String set, String json) throws IOException {
        ArmorModel model = ArmorModel.read(json);
        List<String> built = pack.add(set, model);
        if (built.isEmpty()) throw new IOException("no cubes in the groups head, body, waist, left_arm, right_arm, left_leg, right_leg, left_boot, right_boot");
        pieces.put(set, built);
        model.warnings().forEach(w -> warnings.add(set + ": " + w));
    }

    private boolean addOld(String set, Path copy, Logger log) {
        try {
            add(set, Files.readString(copy));
            return true;
        } catch (IOException | RuntimeException | VirtualMachineError e) {
            log.log(Level.SEVERE, "Could not use " + copy, e);
            return false;
        }
    }

    private void keep(Path copy, String json) {
        try {
            if (Files.exists(copy) && Files.readString(copy).equals(json)) return;
            Path half = Files.createDirectories(copy.getParent()).resolve("saving.tmp");
            Files.writeString(half, json);
            Files.move(half, copy, StandardCopyOption.ATOMIC_MOVE); // a full disk must not cost the old copy
        } catch (IOException e) {
            warnings.add("Could not save " + copy + ", so this version cannot step in if the model breaks later: " + e);
        }
    }
}
