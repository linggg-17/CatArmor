package dev.catarmor;

import dev.catarmor.ArmorModel.Bone;

/** One worn item. Bone order is the slot order used in the texture: center, right, left. */
public enum Piece {
    CHESTPLATE("humanoid", "layer_1", Bone.BODY, Bone.RIGHT_ARM, Bone.LEFT_ARM),
    LEGGINGS("humanoid_leggings", "layer_2", Bone.WAIST, Bone.RIGHT_LEG, Bone.LEFT_LEG),
    BOOTS("humanoid", "layer_1", null, Bone.RIGHT_BOOT, Bone.LEFT_BOOT);

    public final String id = name().toLowerCase(java.util.Locale.ROOT);
    /** Vanilla equipment layer, also the texture folder. */
    public final String layer;
    /** Suffix of the flat texture an author may ship inside the model. */
    public final String flatName;
    public final Bone[] bones;

    Piece(String layer, String flatName, Bone... bones) {
        this.layer = layer;
        this.flatName = flatName;
        this.bones = bones;
    }
}
