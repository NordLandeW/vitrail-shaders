package dev.vitrail.mixin;

import dev.vitrail.sodium.ShadowTerrain;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class ItemStackFoilMixin {

	/** The shadow pass draws the item's material without a second or inline enchantment effect. */
	@Inject(method = "hasFoil", at = @At("HEAD"), cancellable = true)
	private void vitrail$shadowMaterial(CallbackInfoReturnable<Boolean> callback) {
		if (ShadowTerrain.walkingLight()) {
			callback.setReturnValue(false);
		}
	}
}
