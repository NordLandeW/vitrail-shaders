package dev.vitrail.fixture.mixin;

import com.mojang.blaze3d.platform.Window;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
public abstract class HiddenWindow {
	@ModifyArg(method = "createWindow", index = 3, at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"))
	private long hide(long flags) {
		return flags | SDLVideo.SDL_WINDOW_HIDDEN;
	}

	@Inject(method = "updateWindowMouseGrab", at = @At("HEAD"), cancellable = true)
	private void skipWindowGrab(CallbackInfo ci) {
		ci.cancel();
	}
}
