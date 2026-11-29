package dev.vitrail.mixin;

import dev.vitrail.sodium.ShadowTerrain;

import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BeaconRenderer.class)
public abstract class BeaconRendererMixin {

	/** Beacons and end gateways share this helper. Their light beams have no shadow geometry. */
	@Inject(method = "submitBeaconBeam(Lcom/mojang/blaze3d/vertex/PoseStack;"
			+ "Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/resources/Identifier;FFIIIFF)V",
			at = @At("HEAD"), cancellable = true, require = 1)
	private static void vitrail$skipBeamInShadowPass(CallbackInfo callback) {
		if (ShadowTerrain.walkingLight()) {
			callback.cancel();
		}
	}
}
