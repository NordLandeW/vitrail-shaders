package dev.vitrail.fixture.mixin;

import dev.vitrail.fixture.FrameCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class Capture {
	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void captureFrame(CallbackInfo callback) {
		FrameCapture.afterWorld(Minecraft.getInstance());
	}
}
