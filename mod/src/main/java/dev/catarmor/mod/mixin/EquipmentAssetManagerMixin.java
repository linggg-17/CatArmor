package dev.catarmor.mod.mixin;

import dev.catarmor.mod.ArmorMesh;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EquipmentAssetManager.class)
abstract class EquipmentAssetManagerMixin {
    /** Runs whenever resource packs change. */
    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V", at = @At("RETURN"))
    private void catarmor$forget(CallbackInfo info) {
        ArmorMesh.clear();
    }
}
