package local.bodaddon.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import local.bodaddon.BodAddon;

/** Ordered display RGB swatches shared by this client's dragons and worlds. */
final class SavedColors {
    static final int LIMIT = 16;
    private final Path file;
    private final List<Integer> colors = new ArrayList<>();
    private boolean unreadable;

    SavedColors(Path file) {
        this.file = file;
        try {
            if (Files.notExists(file)) return;
            for (String line : Files.readAllLines(file)) {
                if (line.isBlank()) continue;
                if (!line.matches("#[0-9a-fA-F]{6}") || colors.size() >= LIMIT)
                    throw new IOException("Invalid saved palette");
                int rgb = Integer.parseInt(line.substring(1),16);
                if (!contains(rgb)) colors.add(rgb);
            }
        } catch (IOException e) {
            unreadable = true;
            BodAddon.LOGGER.warn("Could not read Dragon Studio colors from {}",file,e);
        }
    }

    int size() { return colors.size(); }
    int get(int index) { return colors.get(index); }
    boolean contains(int rgb) { return colors.contains(rgb); }

    String toggle(int rgb) {
        if (unreadable) return StudioArt.text("palette.unreadable");
        List<Integer> next = new ArrayList<>(colors);
        boolean removed = next.remove(Integer.valueOf(rgb));
        if (!removed) {
            if (size() >= LIMIT) return StudioArt.text("palette.full");
            next.addFirst(rgb);
        }
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(),"dragon-colors-", ".tmp");
            try {
                Files.write(temp,next.stream().map(c -> String.format("#%06X",c)).toList());
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
            colors.clear();
            colors.addAll(next);
            return StudioArt.text(removed ? "palette.removed" : "palette.saved");
        } catch (IOException e) {
            BodAddon.LOGGER.warn("Could not save Dragon Studio colors to {}",file,e);
            return StudioArt.text("palette.unwritable");
        }
    }
}
