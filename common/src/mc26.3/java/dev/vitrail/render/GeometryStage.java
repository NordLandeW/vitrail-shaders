package dev.vitrail.render;

import dev.vitrail.glsl.GeometryFold;
import dev.vitrail.glsl.PackProgram;
import dev.vitrail.glsl.TranslatedUnit;
import dev.vitrail.pack.model.ProgramStage;
import dev.vitrail.Vitrail;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.util.ShaderCompileException;
import net.minecraft.client.renderer.ShaderDefines;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Geometry modules of pack pipelines, compiled and owned alongside RenderPearl's other stages. */
public final class GeometryStage {

	private static final Map<RenderPipeline, String> SOURCES =
			Collections.synchronizedMap(new WeakHashMap<>());
	private static volatile boolean served;

	private GeometryStage() {
	}

	public static void serve(boolean answer) {
		served = answer;
	}

	public static void configure(RenderPipeline.Builder builder, PackProgram.Loaded loaded) {
		if (served && loaded.program().stages().containsKey(ProgramStage.GEOMETRY)) {
			builder.withShaderDefine("VITRAIL_NATIVE_GEOMETRY");
		}
	}

	public static boolean note(RenderPipeline pipeline, String path, PackProgram.Loaded loaded) {
		TranslatedUnit geometry = loaded.program().stages().get(ProgramStage.GEOMETRY);
		if (geometry == null) {
			return true;
		}
		if (!served) {
			Vitrail.logger().error("{} requires a geometry shader unavailable on this device", path);
			return false;
		}
		SOURCES.put(pipeline, geometry.text());
		return true;
	}

	public static @Nullable String fragment(RenderPipeline pipeline, String path, PackProgram.Loaded loaded) {
		String fragment = loaded.program().stages().get(ProgramStage.FRAGMENT).text();
		TranslatedUnit geometry = loaded.program().stages().get(ProgramStage.GEOMETRY);
		if (geometry == null) {
			return fragment;
		}
		if (served) {
			SOURCES.put(pipeline, geometry.text());
			return fragment;
		}

		GeometryFold.Result fold = fold(pipeline, path, geometry.text(), fragment);
		if (!fold.folded()) {
			Vitrail.logger().error("{} requires an unavailable geometry shader and the stage {}", path, fold.refusal());
			return null;
		}
		return fold.fragment();
	}

	/**
	 * Reads the geometry stage the way the compiler would, its defines applied, and folds it.
	 * The 26.2 road injected the pipeline's defines into the text; this game hands them to shaderc
	 * as macros, which is what is done here, so the text folded is the one either game compiles.
	 */
	private static GeometryFold.Result fold(RenderPipeline pipeline, String path, String geometry,
			String fragment) {
		long compiler = Shaderc.shaderc_compiler_initialize();
		if (compiler == 0L) {
			return GeometryFold.Result.refused("could not be read, shaderc giving no compiler");
		}

		long options = Shaderc.shaderc_compile_options_initialize();
		ShaderDefines defines = pipeline.getShaderDefines();
		for (Map.Entry<String, String> macro : defines.values().entrySet()) {
			Shaderc.shaderc_compile_options_add_macro_definition(options, macro.getKey(),
					macro.getValue());
		}

		for (String flag : defines.flags()) {
			Shaderc.shaderc_compile_options_add_macro_definition(options, flag, "");
		}

		// On the heap rather than through the overloads taking text, which encode on the thread's
		// memory stack: a translated stage carries the pack's whole settings header and runs to tens
		// of kilobytes, against a stack of sixty-four.
		ByteBuffer source = MemoryUtil.memUTF8(geometry, false);
		ByteBuffer name = MemoryUtil.memUTF8(path);
		ByteBuffer entry = MemoryUtil.memUTF8("main");
		try {
			long result = Shaderc.shaderc_compile_into_preprocessed_text(compiler, source,
					Shaderc.shaderc_glsl_geometry_shader, name, entry, options);
			if (result == 0L) {
				return GeometryFold.Result.refused("could not be read, shaderc giving no result");
			}

			try {
				ByteBuffer bytes = Shaderc.shaderc_result_get_bytes(result);
				if (Shaderc.shaderc_result_get_compilation_status(result)
						!= Shaderc.shaderc_compilation_status_success || bytes == null) {
					return GeometryFold.Result.refused("did not preprocess: "
							+ Shaderc.shaderc_result_get_error_message(result));
				}

				return GeometryFold.fold(StandardCharsets.UTF_8.decode(bytes).toString(), fragment);
			} finally {
				Shaderc.shaderc_result_release(result);
			}
		} finally {
			MemoryUtil.memFree(entry);
			MemoryUtil.memFree(name);
			MemoryUtil.memFree(source);
			Shaderc.shaderc_compile_options_release(options);
			Shaderc.shaderc_compiler_release(compiler);
		}
	}

	public static void noteBeside(RenderPipeline variant, RenderPipeline base) {
		String source = SOURCES.get(base);
		if (source != null) {
			SOURCES.put(variant, source);
		}
	}

	public static boolean isUnit(String name) {
		return name.startsWith(Vitrail.MOD_ID + ":") && name.endsWith("/geometry.gsh");
	}

	public static @Nullable SpvModule append(RenderPipeline pipeline, GlslCompiler compiler,
			ShaderSource provider, List<BackendRenderPipeline.CreateInfo.Shader> stages)
			throws ShaderCompileException {
		String source = SOURCES.get(pipeline);
		if (source == null) {
			return null;
		}
		String name = Vitrail.MOD_ID + ":" + pipeline.getLocation().toDebugFileName() + "/geometry.gsh";
		SpvModule geometry = compiler.compileToSpv(name, source, ShaderType.VERTEX,
				pipeline.getShaderDefines(), provider);
		stages.add(new BackendRenderPipeline.CreateInfo.Shader(name, "main", geometry));
		return geometry;
	}

	/** The outermost dimension of a geometry input indexes the incoming primitive's vertices. */
	public static void linkInputs(List<SpvModule.Reflection.InterfaceVariable> outputs,
			List<SpvModule.Reflection.InterfaceVariable> inputs, String name) throws ShaderCompileException {
		Map<String, SpvModule.Reflection.InterfaceVariable> written = new HashMap<>();
		outputs.forEach(output -> written.put(output.name(), output));
		for (var input : inputs) {
			var output = written.get(input.name());
			if (output == null) {
				throw new ShaderCompileException(name + " has no vertex output for geometry input " + input.name());
			}
			var from = output.type();
			var to = input.type();
			if (from.baseType() != to.baseType() || from.vectorSize() != to.vectorSize()
					|| from.arrayDimensions() + 1 != to.arrayDimensions()) {
				throw new ShaderCompileException(name + " has incompatible geometry input " + input.name());
			}
			for (int i = 0; i < from.arrayDimensions(); i++) {
				if (from.arrayLength(i) != to.arrayLength(i)) {
					throw new ShaderCompileException(name + " has incompatible array input " + input.name());
				}
			}
			input.location(output.location());
		}
	}

	public static void close() {
		SOURCES.clear();
	}
}
