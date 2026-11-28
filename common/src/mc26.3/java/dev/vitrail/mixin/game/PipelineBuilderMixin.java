package dev.vitrail.mixin.game;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.util.ShaderCompileException;
import dev.vitrail.render.GeometryStage;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.PipelineBuilder;
import dev.vitrail.Vitrail;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import org.lwjgl.util.spvc.Spvc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lets the pipeline builder of 26.3 accept the things a pack declares that the game's own shaders
 * never do: storage resources, and one and three dimensional images.
 * <p>
 * The builder checks every descriptor a stage reflects against the bind group the pipeline
 * declares, by name and by kind, and it knows three kinds, a uniform buffer, a sampled image and a
 * texel buffer. A pack's storage buffer is declared in this engine's layouts as a uniform buffer
 * and its storage image as a sampled image, exactly as on 26.2, and it is the layout of the
 * pipeline and the descriptor pushed at the draw where each becomes what it is
 * ({@code VulkanRenderPipelineMixin}, {@code VulkanRenderPassMixin}). So here each is read as the
 * kind it is declared as, which is all the check asks. A one or three dimensional image is read as
 * two dimensional for the same reason 26.2 did it: the refusal is the facade's, the view bound is
 * the one or three dimensional one the engine allocated, and Vulkan draws with it.
 */
@Mixin(PipelineBuilder.class)
public abstract class PipelineBuilderMixin {

	@WrapOperation(method = "generateBackendCreateInfo", require = 2,
			at = @At(value = "INVOKE",
					target = "Lcom/mojang/renderpearl/backend/api/SpvModule$Reflection$Descriptor;"
							+ "resourceType()I"))
	private int vitrail$declaredKind(SpvModule.Reflection.Descriptor descriptor,
			Operation<Integer> original) {
		int kind = original.call(descriptor);
		if (kind == Spvc.SPVC_RESOURCE_TYPE_STORAGE_BUFFER) {
			return Spvc.SPVC_RESOURCE_TYPE_UNIFORM_BUFFER;
		}

		if (kind == Spvc.SPVC_RESOURCE_TYPE_STORAGE_IMAGE) {
			return Spvc.SPVC_RESOURCE_TYPE_SAMPLED_IMAGE;
		}

		return kind;
	}

	/**
	 * SpvDim1D is 0 and SpvDim3D is 2, and SpvDim2D, which the check accepts for a sampled image,
	 * is 1. Bliss and the packs built on it keep a line of block data as a one dimensional image
	 * ({@code image.imgBlockData}, read as {@code usampler1D}), and without this every program
	 * reading it, their composite1 among them, is refused and the whole pack with it.
	 */
	@WrapOperation(method = "generateBackendCreateInfo", require = 2,
			at = @At(value = "INVOKE",
					target = "Lcom/mojang/renderpearl/backend/api/SpvModule$Reflection$Type;"
							+ "dimensions()I"))
	private int vitrail$allowLineAndVolume(SpvModule.Reflection.Type type, Operation<Integer> original) {
		int dimensions = original.call(type);
		return dimensions == 0 || dimensions == 2 ? 1 : dimensions;
	}

	@Shadow @Final private GlslCompiler compiler;

	@WrapOperation(method = "generateBackendCreateInfo", require = 2,
			at = @At(value = "INVOKE",
					target = "Lcom/mojang/renderpearl/frontend/shaders/PipelineBuilder;generateSlotMap("
							+ "Ljava/util/List;Ljava/lang/String;"
							+ "Lcom/mojang/renderpearl/api/pipeline/ShaderType;)"
							+ "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;"))
	private Int2ObjectMap<?> vitrail$linkByName(List<SpvModule.Reflection.InterfaceVariable> variables,
			String stage, ShaderType type, Operation<Int2ObjectMap<?>> original,
			@Local(argsOnly = true) RenderPipeline pipeline, @Local(argsOnly = true) ShaderSource provider,
			@Local(argsOnly = true) ReferenceArrayList<BackendRenderPipeline.CreateInfo.Shader> modules,
			@Share("written") LocalRef<Map<String, Integer>> outputs) throws ShaderCompileException {
		if (!stage.startsWith(Vitrail.MOD_ID)) {
			return original.call(variables, stage, type);
		}

		if (type == ShaderType.VERTEX) {
			SpvModule geometry = GeometryStage.append(pipeline, this.compiler, provider, modules);
			if (geometry != null) {
				var reflection = geometry.reflect();
				GeometryStage.linkInputs(variables, reflection.inputs(), stage);
				variables = reflection.outputs();
			}
			Map<String, Integer> written = new HashMap<>();
			for (SpvModule.Reflection.InterfaceVariable output : variables) {
				written.put(output.name(), output.location());
			}

			outputs.set(written);
		} else {
			Map<String, Integer> written = outputs.get();
			if (written != null) {
				for (SpvModule.Reflection.InterfaceVariable input : variables) {
					Integer location = written.get(input.name());
					if (location != null) {
						input.location(location);
					}
				}
			}
		}

		return original.call(variables, stage, type);
	}
}
