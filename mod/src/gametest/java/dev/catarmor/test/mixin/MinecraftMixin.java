package dev.catarmor.test.mixin;

import dev.catarmor.test.ScreenshotTest;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "run", at = @At("HEAD"))
    private void catarmor$test(CallbackInfo info) {
        ScreenshotTest.start((Minecraft) (Object) this);
    }
}
