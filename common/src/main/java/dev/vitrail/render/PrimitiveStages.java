package dev.vitrail.render;

import dev.vitrail.glsl.PackProgram;
import dev.vitrail.pack.model.ProgramStage;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.VK12;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Additional Vulkan shader modules between the vertex and fragment stages, in execution order. */
public enum PrimitiveStages {
	CONTROL(ProgramStage.TESSELLATION_CONTROL, Shaderc.shaderc_glsl_tess_control_shader, VK12.VK_SHADER_STAGE_TESSELLATION_CONTROL_BIT),
	EVALUATION(ProgramStage.TESSELLATION_EVALUATION, Shaderc.shaderc_glsl_tess_evaluation_shader, VK12.VK_SHADER_STAGE_TESSELLATION_EVALUATION_BIT),
	GEOMETRY(ProgramStage.GEOMETRY, Shaderc.shaderc_glsl_geometry_shader, VK12.VK_SHADER_STAGE_GEOMETRY_BIT);

	public static volatile boolean tessellation;
	private static final Map<RenderPipeline, Map<PrimitiveStages, String>> SOURCES =
			Collections.synchronizedMap(new WeakHashMap<>());
	public final ProgramStage stage;
	public final int kind;
	public final int mask;

	PrimitiveStages(ProgramStage stage, int kind, int mask) {
		this.stage = stage;
		this.kind = kind;
		this.mask = mask;
	}

	public static Map<PrimitiveStages, String> sources(RenderPipeline pipeline) {
		return SOURCES.getOrDefault(pipeline, Map.of());
	}

	static void register(RenderPipeline pipeline, PackProgram.Loaded loaded, boolean geometry) {
		if (!loaded.program().stages().containsKey(ProgramStage.GEOMETRY)
				&& !loaded.program().stages().containsKey(ProgramStage.TESSELLATION_EVALUATION)) {
			return;
		}
		Map<PrimitiveStages, String> stages = new EnumMap<>(PrimitiveStages.class);
		for (PrimitiveStages extra : values()) {
			var unit = loaded.program().stages().get(extra.stage);
			if (unit != null && (extra == GEOMETRY ? geometry : tessellation)) {
				stages.put(extra, unit.text());
			}
		}
		if (!stages.isEmpty()) {
			SOURCES.put(pipeline, stages);
		}
	}

	static void configure(RenderPipeline.Builder builder, PackProgram.Loaded loaded) {
		if (tessellation && loaded.program().stages().containsKey(ProgramStage.TESSELLATION_EVALUATION)) {
			builder.withShaderDefine("VITRAIL_NATIVE_TESSELLATION");
		}
	}

	static void beside(RenderPipeline variant, RenderPipeline base) {
		var sources = SOURCES.get(base);
		if (sources != null) {
			SOURCES.put(variant, sources);
		}
	}

	public static PrimitiveStages named(String name) {
		if (name.startsWith("vitrail:")) {
			for (PrimitiveStages extra : values()) {
				if (name.endsWith("/stage." + extra.stage.extension())) {
					return extra;
				}
			}
		}
		return null;
	}

	static void clear() {
		SOURCES.clear();
	}
}
