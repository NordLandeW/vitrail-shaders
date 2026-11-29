package dev.vitrail.glsl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.vitrail.pack.model.ProgramStage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GlyphMaterialTest {
	@Test
	void worldGlyphCarriesItsMaterialThroughTheFragmentShader(@TempDir Path pack) throws Exception {
		Path shaders = Files.createDirectory(pack.resolve("shaders"));
		Files.writeString(shaders.resolve("gbuffers_block_translucent.vsh"), """
				#version 330 compatibility
				attribute vec2 mc_midTexCoord;
				attribute vec4 at_tangent;
				out vec3 frame;
				void main() {
				    frame = gl_Normal + vec3(mc_midTexCoord, at_tangent.w);
				    gl_Position = ftransform();
				}
				""");
		Files.writeString(shaders.resolve("gbuffers_block_translucent.fsh"), """
				#version 330 compatibility
				uniform int blockEntityId;
				in vec3 frame;
				void main() { gl_FragColor = vec4(frame, float(blockEntityId)); }
				""");
		var extended = PackProgram.load(pack, "gbuffers_block_translucent", VertexInputs.GLYPH_WORLD,
				Map.of(), "").orElseThrow().program().stages();
		String vertex = extended.get(ProgramStage.VERTEX).text();
		assertTrue(vertex.contains("blockEntityId = int(EntityIds[1])"));
		assertTrue(vertex.contains("#define of_Normal GlyphNormal.xyz"));
		assertTrue(vertex.contains("#define mc_midTexCoord MidTexCoord"));
		assertTrue(vertex.contains("#define at_tangent Tangent"));
		assertTrue(extended.get(ProgramStage.FRAGMENT).text().contains("flat in int blockEntityId"));
		assertFalse(vertex.contains("texelFetch(" + LegacyGlsl.OVERLAY_SAMPLER));

		var narrow = PackProgram.load(pack, "gbuffers_block_translucent", VertexInputs.GLYPH,
				GlyphVertex.SEE_THROUGH, Map.of(), "").orElseThrow().program().stages();
		String seeThrough = narrow.get(ProgramStage.VERTEX).text();
		assertFalse(seeThrough.contains("EntityIds"));
		assertFalse(seeThrough.contains("GlyphNormal"));
		assertFalse(seeThrough.contains("in ivec2 UV2"));
	}
}
