package dev.vitrail.fixture.mixin;

import dev.vitrail.fixture.FrameCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class Capture {
	@Unique
	private static final boolean INCLUDE_HUD = Boolean.getBoolean("fixture.hud");

	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void captureFrame(CallbackInfo callback) {
		if (!INCLUDE_HUD) {
			FrameCapture.afterWorld(Minecraft.getInstance());
		}
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void captureHud(CallbackInfo callback) {
		if (INCLUDE_HUD) {
			FrameCapture.afterWorld(Minecraft.getInstance());
		}
	}
}
