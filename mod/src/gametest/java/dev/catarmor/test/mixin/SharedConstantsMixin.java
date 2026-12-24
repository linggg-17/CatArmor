package dev.catarmor.test.mixin;

import net.minecraft.SharedConstants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SharedConstants.class)
abstract class SharedConstantsMixin {
    @Shadow
    public static boolean IS_RUNNING_IN_IDE;

    /** NeoForge turns the developer checks of the game on when it runs from a build. Players do not have them, and Iris crashes on them. */
    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void catarmor$likeForPlayers(CallbackInfo info) {
        IS_RUNNING_IN_IDE = false;
    }
}
