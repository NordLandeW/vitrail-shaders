package dev.vitrail.fixture.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InputConstants.class)
public abstract class NoMouse {
	@Inject(method = {"grabMouse", "releaseMouse"}, at = @At("HEAD"), cancellable = true, require = 2)
	private static void skip(Window window, double x, double y, CallbackInfo ci) {
		ci.cancel();
	}
}
