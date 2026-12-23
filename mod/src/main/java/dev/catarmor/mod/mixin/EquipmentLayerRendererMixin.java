package dev.catarmor.mod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.catarmor.mod.ArmorMesh;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(EquipmentLayerRenderer.class)
abstract class EquipmentLayerRendererMixin {
    @Shadow
    @Final
    private EquipmentAssetManager equipmentAssets;

    // CatArmor writes one layer per piece. Anything else, and anything unreadable, stays with vanilla.
    @Inject(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V", at = @At("HEAD"), cancellable = true)
    private <S> void catarmor$draw3D(EquipmentClientInfo.LayerType type, ResourceKey<EquipmentAsset> asset, Model<? super S> model, S state, ItemStack item, PoseStack pose,
                                     SubmitNodeCollector collector, int light, Identifier playerTexture, int outline, int order, CallbackInfo info) {
        if (!(model instanceof HumanoidModel<?> humanoid)) return;
        List<EquipmentClientInfo.Layer> layers = equipmentAssets.get(asset).getLayers(type);
        if (layers.size() != 1) return;
        ArmorMesh mesh = ArmorMesh.get(layers.getFirst().getTextureLocation(type));
        if (mesh == null) return;
        mesh.submit(humanoid, state, pose, collector, light, outline, order, item.hasFoil());
        info.cancel();
    }
}
