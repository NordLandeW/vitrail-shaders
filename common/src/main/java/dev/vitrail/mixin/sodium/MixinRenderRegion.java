package dev.vitrail.mixin.sodium;

import dev.vitrail.render.TerrainDraw;
import dev.vitrail.sodium.ShadowTerrain;

import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Gives the shadow draw cached draw batches of its own, beside the ones the camera's draw fills.
 * <p>
 * The chunk renderer keeps one filled batch per region and pass and reuses it until the region's
 * render list changes or the camera crosses a section boundary inside the region, or steps into
 * or out of it ({@code render/chunk/lists/ChunkRenderList.prepareForRender}, the camera section
 * clamped to one past the region on each axis). Which faces a batch draws is decided when it is
 * filled, from the position of whoever filled it, and the face culling {@code
 * MixinDefaultChunkRenderer} turns off for the shadow draw only lands on a fill the shadow draw
 * makes itself: a region whose list is the same for the camera and for the light is never
 * refilled between the two, so the shadow draw found the camera's batch standing and drew the map
 * with the camera's face culling in it. The faces the camera cannot see are the ones between the
 * sun and the leaves, so a canopy's self-shadow came and went with where the camera stood, region
 * by region, refilled at the section boundaries the camera crossed inside the tree's own region.
 * <p>
 * The light's synchronous traversal fills a separate per-region section list. The camera can
 * therefore retain its visibility and its draw commands across a shadow pass.
 */
@Mixin(value = RenderRegion.class, remap = false)
public abstract class MixinRenderRegion {

	@Unique
	private final Map<TerrainRenderPass, MultiDrawBatch> vitrail$shadowBatches =
			new IdentityHashMap<>();

	@Unique
	private ChunkRenderList vitrail$lightList;

	@Inject(method = "getRenderList", at = @At("HEAD"), cancellable = true)
	private void vitrail$lightList(CallbackInfoReturnable<ChunkRenderList> cir) {
		if (ShadowTerrain.walkingLight()) {
			if (this.vitrail$lightList == null) {
				this.vitrail$lightList = new ChunkRenderList((RenderRegion) (Object) this);
			}
			cir.setReturnValue(this.vitrail$lightList);
		}
	}

	@Inject(method = "getCachedBatch", at = @At("HEAD"), cancellable = true)
	private void vitrail$shadowBatch(TerrainRenderPass pass,
			CallbackInfoReturnable<MultiDrawBatch> cir) {
		if (TerrainDraw.drawingShadow()) {
			cir.setReturnValue(this.vitrail$shadowBatches.computeIfAbsent(pass,
					_ -> MultiDrawBatch.newBatch(ModelQuadFacing.COUNT * RenderRegion.REGION_SIZE + 1)));
		}
	}

	@Inject(method = "clearAllCachedBatches", at = @At("HEAD"), cancellable = true)
	private void vitrail$clearAll(CallbackInfo ci) {
		for (MultiDrawBatch batch : this.vitrail$shadowBatches.values()) {
			batch.clear();
		}
		if (ShadowTerrain.walkingLight()) {
			ci.cancel();
		}
	}

	@Inject(method = "clearCachedBatchFor", at = @At("HEAD"))
	private void vitrail$clearFor(TerrainRenderPass pass, CallbackInfo ci) {
		MultiDrawBatch batch = this.vitrail$shadowBatches.get(pass);
		if (batch != null) {
			batch.clear();
		}
	}

	@Inject(method = "delete", at = @At("HEAD"))
	private void vitrail$delete(CallbackInfo ci) {
		for (MultiDrawBatch batch : this.vitrail$shadowBatches.values()) {
			batch.delete();
		}

		this.vitrail$shadowBatches.clear();
	}
}
