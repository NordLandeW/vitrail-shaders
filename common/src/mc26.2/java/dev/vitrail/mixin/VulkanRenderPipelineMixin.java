package dev.vitrail.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import dev.vitrail.render.PrimitiveStages;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkPipelineTessellationStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineTessellationDomainOriginStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineInputAssemblyStateCreateInfo;
import org.lwjgl.vulkan.VkGraphicsPipelineCreateInfo;
import dev.vitrail.render.GeometryStage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Struct;
import org.lwjgl.system.StructBuffer;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Puts the geometry stage a pack ships behind the two stages the game builds every pipeline out
 * of.
 * <p>
 * The method callocs room for two stage descriptions and puts a vertex and a fragment into them.
 * Both halves have to move together: room for three, and a third put before the flip that sets the
 * count Vulkan reads. Nothing moves for a pipeline that ships no geometry stage, which is every
 * pipeline of the game and nearly every pipeline of a pack, and {@link GeometryStage#pending}
 * answers zero for any pipeline but the one this thread is building.
 * <p>
 * The module is destroyed as the method returns. A shader module is consumed at pipeline creation,
 * by specification, so nothing reads it after this point; the two the game keeps on the record are
 * kept for its own bookkeeping and not because a pipeline still needs them.
 */
@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanRenderPipelineMixin {

	@WrapOperation(method = "compile", require = 1,
			at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;"
					+ "pInputAssemblyState(Lorg/lwjgl/vulkan/VkPipelineInputAssemblyStateCreateInfo;)"
					+ "Lorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;"))
	private static VkGraphicsPipelineCreateInfo.Buffer vitrail$patches(VkGraphicsPipelineCreateInfo.Buffer info,
			VkPipelineInputAssemblyStateCreateInfo input, Operation<VkGraphicsPipelineCreateInfo.Buffer> original,
			@Local(argsOnly = true) RenderPipeline pipeline, @Local MemoryStack stack) {
		if (PrimitiveStages.sources(pipeline).containsKey(PrimitiveStages.CONTROL)) {
			input.topology(VK12.VK_PRIMITIVE_TOPOLOGY_PATCH_LIST);
			var origin = VkPipelineTessellationDomainOriginStateCreateInfo.calloc(stack)
					.sType$Default().domainOrigin(VK12.VK_TESSELLATION_DOMAIN_ORIGIN_LOWER_LEFT);
			info.pTessellationState(VkPipelineTessellationStateCreateInfo.calloc(stack)
					.sType$Default().pNext(origin.address()).patchControlPoints(3));
		}
		return original.call(info, input);
	}


	@WrapOperation(method = "compile", require = 1,
			at = @At(value = "INVOKE",
					target = "Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo;calloc("
							+ "ILorg/lwjgl/system/MemoryStack;)"
							+ "Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo$Buffer;"))
	private static VkPipelineShaderStageCreateInfo.Buffer vitrail$roomForGeometry(int stages,
			MemoryStack stack, Operation<VkPipelineShaderStageCreateInfo.Buffer> original,
			@Local(argsOnly = true) RenderPipeline pipeline) {
		return original.call(stages + GeometryStage.pending(pipeline).size(), stack);
	}

	@SuppressWarnings("rawtypes")
	@WrapOperation(method = "compile", require = 1,
			at = @At(value = "INVOKE", ordinal = 1,
					target = "Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo$Buffer;put("
							+ "Lorg/lwjgl/system/Struct;)Lorg/lwjgl/system/StructBuffer;"))
	private static StructBuffer vitrail$putGeometry(VkPipelineShaderStageCreateInfo.Buffer stages,
			Struct fragment, Operation<StructBuffer> original,
			@Local(argsOnly = true) RenderPipeline pipeline, @Local MemoryStack stack) {
		StructBuffer put = original.call(stages, fragment);
		for (var entry : GeometryStage.pending(pipeline).entrySet()) {
			stages.put(VkPipelineShaderStageCreateInfo.calloc(stack)
					.sType$Default()
					.stage(entry.getKey().mask)
					.module(entry.getValue())
					.pName(stack.UTF8("main")));
		}

		return put;
	}

	@Inject(method = "compile", at = @At("RETURN"), require = 1)
	private static void vitrail$geometryTaken(VulkanDevice device, VulkanBindGroupLayout layout,
			RenderPipeline pipeline, long vertexModule, long fragmentModule,
			CallbackInfoReturnable<VulkanRenderPipeline> callback) {
		GeometryStage.taken(pipeline);
	}
}
