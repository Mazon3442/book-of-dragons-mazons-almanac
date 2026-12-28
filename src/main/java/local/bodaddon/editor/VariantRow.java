package local.bodaddon.editor;

import net.minecraft.network.RegistryFriendlyByteBuf;

/**
 * One editable part of a dragon's look. {@code options} and {@code ids} share an order; {@code bondNeeded} is the bond
 * (0 to 100) each still needs, 0 when free.
 */
public record VariantRow(String label, String locus, int slot, boolean color, String[] options, String[] ids, int current, int[] bondNeeded) {

    static void write(RegistryFriendlyByteBuf buf, VariantRow row) {
        buf.writeUtf(row.label);
        buf.writeUtf(row.locus);
        buf.writeVarInt(row.slot);
        buf.writeBoolean(row.color);
        buf.writeVarInt(row.options.length);
        for (String o : row.options) buf.writeUtf(o);
        for (String id : row.ids) buf.writeUtf(id);
        buf.writeVarInt(row.current);
        for (int need : row.bondNeeded) buf.writeVarInt(need);
    }

    static VariantRow read(RegistryFriendlyByteBuf buf) {
        String label = buf.readUtf();
        String locus = buf.readUtf();
        int slot = buf.readVarInt();
        boolean color = buf.readBoolean();
        String[] options = new String[buf.readVarInt()];
        String[] ids = new String[options.length];
        for (int i = 0; i < options.length; i++) options[i] = buf.readUtf();
        for (int i = 0; i < ids.length; i++) ids[i] = buf.readUtf();
        int current = buf.readVarInt();
        int[] needed = new int[options.length];
        for (int i = 0; i < needed.length; i++) needed[i] = buf.readVarInt();
        return new VariantRow(label, locus, slot, color, options, ids, current, needed);
    }
}
