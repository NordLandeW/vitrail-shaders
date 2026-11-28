package dev.vitrail.mixin;

import dev.vitrail.render.PackChain;

import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class HudVignetteMixin {
	@Inject(method = "extractVignette", at = @At("HEAD"), cancellable = true)
	private void vitrail$applyPackSetting(CallbackInfo ci) {
		if (!PackChain.cameraOverlays().vignette()) {
			ci.cancel();
		}
	}
}
