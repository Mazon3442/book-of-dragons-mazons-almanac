package local.bodaddon;

import com.mojang.serialization.Codec;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;

/**
 * The vanilla woods the Stable Sign, Stable Plate and Feeding Trough come in. Spruce was the only wood before there were others, so
 * its blocks and items keep their original ids (stable_sign, stable_plate, feeding_trough); every other wood is prefixed
 * (oak_stable_sign and so on). Spruce also takes the slabs and planks of woods from other mods in its recipes.
 */
public enum Wood implements StringRepresentable {
    OAK(Blocks.OAK_PLANKS, SoundType.WOOD, Wood.DARK_TEXT),
    SPRUCE(Blocks.SPRUCE_PLANKS, SoundType.WOOD, Wood.PALE_TEXT),
    BIRCH(Blocks.BIRCH_PLANKS, SoundType.WOOD, Wood.DARK_TEXT),
    JUNGLE(Blocks.JUNGLE_PLANKS, SoundType.WOOD, Wood.DARK_TEXT),
    ACACIA(Blocks.ACACIA_PLANKS, SoundType.WOOD, Wood.PALE_TEXT),
    DARK_OAK(Blocks.DARK_OAK_PLANKS, SoundType.WOOD, Wood.PALE_TEXT),
    MANGROVE(Blocks.MANGROVE_PLANKS, SoundType.WOOD, Wood.PALE_TEXT),
    CHERRY(Blocks.CHERRY_PLANKS, SoundType.CHERRY_WOOD, Wood.DARK_TEXT),
    BAMBOO(Blocks.BAMBOO_PLANKS, SoundType.BAMBOO_WOOD, Wood.DARK_TEXT),
    CRIMSON(Blocks.CRIMSON_PLANKS, SoundType.NETHER_WOOD, Wood.PALE_TEXT),
    WARPED(Blocks.WARPED_PLANKS, SoundType.NETHER_WOOD, Wood.PALE_TEXT);

    public static final Codec<Wood> CODEC = StringRepresentable.fromEnum(Wood::values);

    /** Sign lettering: pale carved wood on the darker boards, dark brown where pale letters would not show. */
    private static final int PALE_TEXT = 0xE3BE86;
    private static final int DARK_TEXT = 0x3B2716;

    private final Block planks;
    private final SoundType sound;
    private final int textColor;

    Wood(Block planks, SoundType sound, int textColor) {
        this.planks = planks;
        this.sound = sound;
        this.textColor = textColor;
    }

    /** One value per wood, in this enum's order (vanilla's order of woods), made by {@code make}. */
    public static <T> Map<Wood, T> each(Function<Wood, T> make) {
        Map<Wood, T> out = new EnumMap<>(Wood.class);
        for (Wood wood : values()) out.put(wood, make.apply(wood));
        return Collections.unmodifiableMap(out);
    }

    /** "oak", "dark_oak" and so on. */
    @Override
    public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

    /** The registry name of this wood's version of a block or item: spruce keeps the original, unprefixed name. */
    public String id(String base) { return this == SPRUCE ? base : getSerializedName() + "_" + base; }

    /** The planks' map color, so the trough shows on maps as the wood it is made of. */
    public Block planks() { return planks; }
    public SoundType sound() { return sound; }
    public int textColor() { return textColor; }
}
