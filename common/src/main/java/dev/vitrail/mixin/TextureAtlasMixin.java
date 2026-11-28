package dev.vitrail.mixin;

import dev.vitrail.render.pbr.PbrAtlases;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin {
	@Shadow public abstract Identifier location();

	@Inject(method = "cycleAnimationFrames", at = @At("TAIL"))
	private void vitrail$animateMaterials(CallbackInfo callback) {
		PbrAtlases.tick(this.location());
	}
}
