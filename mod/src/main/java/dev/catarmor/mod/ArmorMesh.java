package dev.catarmor.mod;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import dev.catarmor.ArmorData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** One armor piece as real quads, read from the texture the server already sends for its shader. */
public final class ArmorMesh {
    /** Per quad: 4 positions, 4 UVs, normal, then frames, ticks per frame, columns and the UV step of one column and one row. */
    private static final int QUAD = 28;
    private static final int COLOR = 0, GLOW = 1, FOIL = 2;
    private static final int FULL_BRIGHT = 0xF000F0; // the game keeps this number in another class from 26.1 on
    static final Map<Identifier, Optional<ArmorMesh>> CACHE = new HashMap<>();

    private final int piece;
    private final Identifier texture;
    /** Only the glowing texels, or null. */
    private Identifier glow;
    private final float[][][] quads = new float[3][3][]; // [COLOR, GLOW, FOIL][body, right limb, left limb]

    private ArmorMesh(Identifier texture, ArmorData data, NativeImage image) {
        this.texture = texture;
        this.piece = data.piece();
        Builder[][] builders = new Builder[3][3];
        for (Builder[] b : builders) Arrays.setAll(b, i -> new Builder());
        for (ArmorData.Box box : data.boxes()) add(box, image, builders);
        for (int pass = 0; pass < 3; pass++) for (int slot = 0; slot < 3; slot++) quads[pass][slot] = builders[pass][slot].done();
        if (Arrays.stream(quads[GLOW]).allMatch(q -> q.length == 0)) return;

        NativeImage light = new NativeImage(image.getWidth(), image.getHeight(), true);
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int c = image.getPixel(x, y);
            if (c >>> 24 == 254) light.setPixel(x, y, c | 0xFF000000);
        }
        glow = Identifier.fromNamespaceAndPath("catarmor", "glow/" + texture.getNamespace() + "/" + texture.getPath());
        Minecraft.getInstance().getTextureManager().register(glow, new DynamicTexture(glow::toString, light));
    }

    /** @return null for every texture that is not CatArmor */
    public static ArmorMesh get(Identifier texture) {
        Optional<ArmorMesh> known = CACHE.get(texture);
        if (known == null) CACHE.put(texture, known = Optional.ofNullable(load(texture)));
        return known.orElse(null);
    }

    public static void clear() {
        for (Optional<ArmorMesh> mesh : CACHE.values()) {
            if (mesh.isPresent() && mesh.get().glow != null) Minecraft.getInstance().getTextureManager().release(mesh.get().glow);
        }
        CACHE.clear();
    }

    private static ArmorMesh load(Identifier texture) {
        Optional<Resource> file = Minecraft.getInstance().getResourceManager().getResource(texture);
        if (file.isEmpty()) return null;
        try (InputStream in = file.get().open(); NativeImage image = NativeImage.read(in)) {
            int width = image.getWidth();
            ArmorData data = ArmorData.read(width, image.getHeight(), i -> image.getPixel(i % width, i / width));
            return data == null ? null : new ArmorMesh(texture, data, image);
        } catch (Exception e) { // the vanilla renderer still shows the flat armor in the same file
            LogUtils.getLogger().warn("CatArmor cannot read {}, showing the flat armor", texture, e);
            return null;
        }
    }

    public <S> void submit(HumanoidModel<?> model, S state, PoseStack pose, SubmitNodeCollector collector, int light, int outline, int order, boolean foil) {
        submit(COLOR, RenderTypes.entityCutout(texture), model, state, pose, collector, light, outline, order);
        // shortcut: at full brightness instead of glowing for real under a shader pack. Packs without a program for glowing eyes, such
        // as Sildur's, draw eyes() black. Use eyes() for the others once Iris tells which programs a pack has.
        if (glow != null && shaderPackInUse()) submit(GLOW, RenderTypes.entityCutout(glow), model, state, pose, collector, FULL_BRIGHT, 0, order + 1);
        else if (glow != null) submit(GLOW, RenderTypes.eyes(glow), model, state, pose, collector, light, 0, order + 1);
        if (foil) submit(FOIL, RenderTypes.entityGlint(), model, state, pose, collector, light, 0, order + 2);
    }

    private <S> void submit(int pass, RenderType type, HumanoidModel<?> model, S state, PoseStack pose, SubmitNodeCollector collector, int light, int outline, int order) {
        collector.order(order).submitModel(new Posed<S>(quads[pass], model, piece == 0), state, pose, type, light, OverlayTexture.NO_OVERLAY, -1, null, outline, null);
    }

    private static final MethodHandle IRIS = iris();

    /** Iris is optional, so its interface is looked up by name. */
    private static MethodHandle iris() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().unreflect(api.getMethod("isShaderPackInUse")).bindTo(instance);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static boolean shaderPackInUse() {
        try {
            return IRIS != null && (boolean) IRIS.invoke();
        } catch (Throwable e) {
            return false;
        }
    }

    /** The mesh on the bones of a vanilla model. The game draws it later, when that model may stand in another pose, so it is posed again. */
    private static final class Posed<S> extends Model<S> {
        private final HumanoidModel<?> model;

        Posed(float[][] quads, HumanoidModel<?> model, boolean arms) {
            super(new Bones(quads, model, arms), RenderTypes::entityCutout);
            this.model = model;
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public void setupAnim(S state) {
            ((HumanoidModel) model).setupAnim((net.minecraft.client.renderer.entity.state.HumanoidRenderState) state);
        }
    }

    private static final class Bones extends ModelPart {
        private final float[][] quads;
        private final ModelPart root;
        private final ModelPart[] parts;

        Bones(float[][] quads, HumanoidModel<?> model, boolean arms) {
            super(List.of(), Map.of());
            this.quads = quads;
            root = model.root();
            parts = new ModelPart[]{model.body, arms ? model.rightArm : model.rightLeg, arms ? model.leftArm : model.leftLeg};
        }

        @Override
        public void render(PoseStack pose, VertexConsumer out, int light, int overlay, int color) {
            pose.pushPose();
            root.translateAndRotate(pose);
            for (int slot = 0; slot < 3; slot++) {
                if (quads[slot].length == 0 || !parts[slot].visible) continue;
                pose.pushPose();
                parts[slot].translateAndRotate(pose);
                draw(quads[slot], pose.last(), out, light, overlay, color);
                pose.popPose();
            }
            pose.popPose();
        }
    }

    private static void draw(float[] quads, PoseStack.Pose pose, VertexConsumer out, int light, int overlay, int color) {
        Minecraft game = Minecraft.getInstance();
        // The clock of the shader, GameTime in globals.glsl
        int time = game.level == null ? 0 : (int) (game.level.getGameTime() % 24000 + game.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        Matrix4f matrix = pose.pose();
        Vector3f p = new Vector3f(), n = new Vector3f();
        for (int q = 0; q < quads.length; q += QUAD) {
            pose.transformNormal(quads[q + 20], quads[q + 21], quads[q + 22], n);
            float u = 0, v = 0;
            int frames = (int) quads[q + 23];
            if (frames > 1) {
                int frame = time / (int) quads[q + 24] % frames, columns = (int) quads[q + 25];
                u = frame % columns * quads[q + 26];
                v = frame / columns * quads[q + 27];
            }
            for (int i = 0; i < 4; i++) {
                matrix.transformPosition(quads[q + i * 3], quads[q + i * 3 + 1], quads[q + i * 3 + 2], p);
                out.addVertex(p.x, p.y, p.z, color, quads[q + 12 + i * 2] + u, quads[q + 13 + i * 2] + v, overlay, light, n.x, n.y, n.z);
            }
        }
    }

    private static void add(ArmorData.Box box, NativeImage image, Builder[][] builders) {
        double[] half = {box.half().x, box.half().y, box.half().z};
        int flat = -1;
        for (int axis = 0; axis < 3; axis++) if (half[axis] < 0.005) flat = axis;
        Look[] looks = new Look[6];
        for (int side = 0; side < 6; side++) looks[side] = Look.of(box.sides()[side], image);
        for (int side = 0; side < 6; side++) {
            Look look = looks[side];
            if (!look.solid || flat >= 0 && side / 2 != flat) continue;
            // The inside of a face shows when another face lets you look in. Both faces of a flat box share one place, so there
            // the inside is only drawn when nothing is on the other side.
            boolean inside = false;
            for (int other = 0; other < 6; other++) inside |= other != side && (flat >= 0 ? other == (side ^ 1) && !looks[other].solid : looks[other].hole);
            for (int pass = 0; pass < 3; pass++) {
                if (pass == GLOW && !look.glow) continue;
                if (pass == FOIL && flat >= 0 && side % 2 == 1 && looks[side - 1].solid) continue; // twice in one place would shine twice as bright
                builders[pass][box.slot()].add(box, side, image, pass == FOIL, false);
                if (inside && pass != FOIL) builders[pass][box.slot()].add(box, side, image, false, true);
            }
        }
    }

    /** What the texels of a face contain. */
    private record Look(boolean solid, boolean hole, boolean glow) {
        static Look of(ArmorData.Side s, NativeImage image) {
            if (s == null) return new Look(false, true, false);
            boolean solid = false, hole = false, glow = false;
            for (int frame = 0; frame < s.frames(); frame++) {
                int left = s.x() + frame % s.columns() * s.width(), top = s.y() + frame / s.columns() * s.height();
                for (int y = top; y < top + s.height(); y++) for (int x = left; x < left + s.width(); x++) {
                    int alpha = image.getPixel(x, y) >>> 24;
                    if (alpha < 26) hole = true; // the cutoff of the game is 0.1
                    else solid = true;
                    glow |= alpha == 254;
                }
            }
            return new Look(solid, hole, glow);
        }
    }

    private static final class Builder {
        private float[] data = new float[QUAD * 64];
        private int size;

        /** Side order and UV directions are those of caFace in entity.fsh. Corners run counterclockwise, or clockwise for the inside. */
        void add(ArmorData.Box box, int side, NativeImage image, boolean foil, boolean inside) {
            if (size + QUAD > data.length) data = Arrays.copyOf(data, data.length * 2);
            ArmorData.Side face = box.sides()[side];
            double sizeU = foil ? 2 * (side < 2 ? box.half().z : box.half().x) : 0, sizeV = foil ? 2 * (side == 2 || side == 3 ? box.half().z : box.half().y) : 0;
            for (int i = 0; i < 4; i++) {
                int corner = inside ? 3 - i : i;
                double s = corner < 2 ? 0 : 1, t = corner == 1 || corner == 2 ? 1 : 0;
                Vector3d p = new Vector3d(side == 0 ? 0 : side == 1 ? 1 : side == 4 ? 1 - s : s, side == 2 ? 0 : side == 3 ? 1 : 1 - t,
                        side == 0 ? s : side == 1 ? 1 - s : side == 2 ? 1 - t : side == 3 ? t : side - 4);
                box.rotation().transform(p.mul(2).sub(1, 1, 1).mul(box.half())).add(box.center());
                data[size + i * 3] = (float) (-p.x / 16); // Blockbench looks at the model from the other side
                data[size + i * 3 + 1] = (float) (-p.y / 16);
                data[size + i * 3 + 2] = (float) (p.z / 16);
                double u, v;
                if (foil) { // vanilla armor spreads the shine over 64 x 32 pixels; its own shine is three times larger than the one for entities
                    u = s * sizeU / 64 * 0.32;
                    v = t * sizeV / 32 * 0.32;
                } else { // a hair inside the edge, so rounding never picks a texel of the neighbor
                    double a = 0.002 + 0.996 * (face.swap() ? t : s), b = 0.002 + 0.996 * (face.swap() ? s : t);
                    u = (face.x() + face.u1() + (face.u2() - face.u1()) * a) / image.getWidth();
                    v = (face.y() + face.v1() + (face.v2() - face.v1()) * b) / image.getHeight();
                }
                data[size + 12 + i * 2] = (float) u;
                data[size + 13 + i * 2] = (float) v;
            }
            Vector3d n = new Vector3d();
            n.setComponent(side / 2, side % 2 == 0 == inside ? 1 : -1);
            box.rotation().transform(n);
            data[size + 20] = (float) -n.x;
            data[size + 21] = (float) -n.y;
            data[size + 22] = (float) n.z;
            data[size + 23] = foil ? 1 : face.frames();
            data[size + 24] = face.frameTime();
            data[size + 25] = face.columns();
            data[size + 26] = (float) face.width() / image.getWidth();
            data[size + 27] = (float) face.height() / image.getHeight();
            size += QUAD;
        }

        float[] done() {
            return Arrays.copyOf(data, size);
        }
    }
}
