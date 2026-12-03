package dev.vitrail.mixin;

import dev.vitrail.render.EntityDraw;
import dev.vitrail.render.PackChain;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;

/** Serves translucent block outlines in their separate, post-terrain feature phase. */
@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
public abstract class FeatureRenderDispatcherMixin {
	@WrapMethod(method = "executeTranslucentAfterTerrain", require = 1)
	private void vitrail$afterTerrain(RenderPass pass, Operation<Void> original) {
		if (!PackChain.drawingPack()) {
			original.call(pass);
			return;
		}

		EntityDraw.translucentFeatures(true);
		try {
			original.call(pass);
		} finally {
			EntityDraw.translucentFeatures(false);
		}
	}
}
