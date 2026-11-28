package dev.vitrail.mixin.sodium;

import dev.vitrail.render.BlockStateIds;
import dev.vitrail.sodium.TerrainVertex;

import com.llamalad7.mixinextras.sugar.Local;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.DefaultMaterials;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder.Vertex;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Give a pack vertex or geometry invocation for an otherwise invisible light block. */
@Mixin(value = ChunkBuilderMeshingTask.class, remap = false)
public abstract class LightBlockMeshingMixin {
	@Unique
	private Vertex[] vitrail$marker;

	@Inject(method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;"
			+ "Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)"
			+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;"
					+ "getRenderShape()Lnet/minecraft/world/level/block/RenderShape;"))
	private void vitrail$emitLight(CallbackInfoReturnable<ChunkBuildOutput> ci,
			@Local ChunkBuildBuffers buffers, @Local BlockState state,
			@Local(ordinal = 0) BlockPos.MutableBlockPos pos) {
		if (!BlockStateIds.voxelizeLights() || !state.is(Blocks.LIGHT)) {
			return;
		}
		if (this.vitrail$marker == null) {
			this.vitrail$marker = Vertex.uninitializedQuad();
		}
		int emission = state.getLightEmission();
		int origin = TerrainVertex.pack(pos.getX(), pos.getY(), pos.getZ(), emission) | TerrainVertex.LIGHT_MARKER;
		int id = BlockStateIds.packed(state);
		for (Vertex vertex : this.vitrail$marker) {
			vertex.x = (pos.getX() & 15) + 0.25F;
			vertex.y = (pos.getY() & 15) + 0.25F;
			vertex.z = (pos.getZ() & 15) + 0.25F;
			vertex.light = (emission << 20) | (emission << 4);
			TerrainVertex data = (TerrainVertex) vertex;
			data.vitrailBlockOrigin(origin);
			data.vitrailBlockId(id);
		}
		var material = DefaultMaterials.CUTOUT_MIPPED;
		buffers.get(material).getVertexBuffer(ModelQuadFacing.UNASSIGNED).push(this.vitrail$marker, material);
	}
}
