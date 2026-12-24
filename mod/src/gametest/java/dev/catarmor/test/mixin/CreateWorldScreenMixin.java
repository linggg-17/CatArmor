package dev.catarmor.test.mixin;

import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The button "Create New World". */
@Mixin(CreateWorldScreen.class)
public interface CreateWorldScreenMixin {
    @Invoker("onCreate")
    void catarmor$create();
}
