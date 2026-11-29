package dev.vitrail.glsl;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.vitrail.pack.model.AlphaTest;
import dev.vitrail.pack.model.ProgramStage;
import dev.vitrail.pack.model.RenderStage;
import dev.vitrail.pack.option.EngineDefines;
import dev.vitrail.pack.program.TerrainPass;
import dev.vitrail.pack.source.OpenedPack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackDirectivesTest {

	@TempDir
	Path pack;

	@Test
	void reportsTheOpaqueGroupWhileDrawingCutoutLightMarkers() {
		for (TerrainPass pass : List.of(TerrainPass.SOLID, TerrainPass.CUTOUT,
				TerrainPass.SHADOW_SOLID, TerrainPass.SHADOW_CUTOUT)) {
			assertEquals(RenderStage.TERRAIN_SOLID, pass.stage());
		}
		assertEquals(RenderStage.TERRAIN_TRANSLUCENT, TerrainPass.TRANSLUCENT.stage());
		assertEquals(RenderStage.TERRAIN_TRANSLUCENT, TerrainPass.SHADOW_TRANSLUCENT.stage());
	}

	@Test
	void bindsFoilIndependentlyFromTheItemAtlas() throws IOException {
		assertFalse(EngineDefines.table(260200).containsKey("IRIS_INLINE_GLINT"));
		assertTrue(EngineDefines.table(260300).containsKey("IRIS_INLINE_GLINT"));
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("gbuffers_entities.vsh"), """
				#version 430 compatibility
				out vec2 atlasUV;
				void main() {
					atlasUV = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
					gl_Position = ftransform();
				}
				""");
		Files.writeString(shaders.resolve("gbuffers_entities.fsh"), """
				#version 430 compatibility
				uniform sampler2D gtexture;
				in vec2 atlasUV;
				void main() {
					vec3 color = texture(gtexture, atlasUV).rgb;
					#ifdef IRIS_INLINE_GLINT
					if (mc_hasGlint()) color += mc_sampleGlint();
					#endif
					gl_FragColor = vec4(color, 1.0);
				}
				""");

		var before = EngineDefines.machine();
		EngineDefines.machine(EngineDefines.Environment.of(260300));
		try (OpenedPack opened = OpenedPack.open(this.pack, Map.of(), "")) {
			for (VertexInputs inputs : List.of(VertexInputs.ENTITY, VertexInputs.ENTITY_FOIL,
					VertexInputs.ENTITY_FOIL_SPECIAL)) {
				var row = new PackProgram.GeometryElement("test", "gbuffers_entities", AlphaTest.OFF, inputs, false);
				var stages = PackProgram.loadGeometry(opened, "", List.of(row)).get("test").program().stages();
				String vertex = stages.get(ProgramStage.VERTEX).text();
				var fragment = stages.get(ProgramStage.FRAGMENT);
				boolean foil = inputs.inlineFoil();
				assertTrue(fragment.text().contains("bool mc_hasGlint() { return " + foil));
				assertEquals(foil, fragment.samplers().stream().anyMatch(u -> u.name().equals(GlslTranslator.FOIL_TEXTURE)));
				assertEquals(foil, fragment.blockMembers().stream().anyMatch(u -> u.name().equals(LegacyGlsl.GLINT_ALPHA)));
				if (foil) {
					String uv = inputs == VertexInputs.ENTITY_FOIL_SPECIAL ? "UV3" : "UV0";
					assertTrue(vertex.contains(LegacyGlsl.GAME_TEXTURE_MATRIX + " * vec4(" + uv));
					assertTrue(vertex.contains("mat4(1.0)"), vertex);
					assertTrue(fragment.text().contains("texture(" + GlslTranslator.FOIL_TEXTURE + ", " + GlslTranslator.FOIL_UV));
				}
			}
		} finally {
			EngineDefines.machine(before);
		}
	}

	@Test
	void givesASingleBeaconOutputACoverageAttachment() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("gbuffers_beaconbeam.vsh"), """
				#version 430 compatibility
				void main() { gl_Position = ftransform(); }
				""");
		Files.writeString(shaders.resolve("gbuffers_beaconbeam.fsh"), """
				#version 430 compatibility
				/* RENDERTARGETS: 4 */
				out vec4 marker;
				void paint(out vec4 value) { value = vec4(1.0); }
				void main() { paint(marker); }
				""");
		try (OpenedPack opened = OpenedPack.open(this.pack, Map.of(), "")) {
			var element = new PackProgram.GeometryElement("core", "gbuffers_beaconbeam",
					AlphaTest.OFF, VertexInputs.BEACON_BEAM, true);
			var program = PackProgram.loadGeometry(opened, "", List.of(element)).get("core");
			var shader = program.program().stages().get(ProgramStage.FRAGMENT);
			assertEquals(1, shader.notes().fragmentOutputs());
			assertEquals(1, shader.notes().coverage());
		}
	}

	@Test
	void usesTheDefinitionsVisibleAtEachDirective() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("tile.glsl"), "#define X TILE\n#define TILE 8");
		Files.writeString(shaders.resolve("composite.csh"), """
				#version 430
				#include "tile.glsl"
				layout(local_size_x=X, local_size_y=8) in;
				#undef TILE
				#define TILE 4
				const vec2 workGroupsRender=vec2(5e-1, 1E+0);
				void main() {}
				""");
		Files.writeString(shaders.resolve("deferred.csh"), """
				#version 430
				#define COUNT 7
				layout(local_size_x=8) in;
				const ivec3 workGroups=ivec3(COUNT, 3, 1);
				#undef COUNT
				void main() {}
				""");
		try (OpenedPack opened = OpenedPack.open(this.pack, Map.of(), "")) {
			var composite = PackProgram.loadCompute(opened, "composite").orElseThrow();
			assertTrue(composite.unresolved().isEmpty());
			assertArrayEquals(new int[]{8, 16, 1}, composite.groupsAt(128, 128));
			var deferred = PackProgram.loadCompute(opened, "deferred").orElseThrow();
			assertArrayEquals(new int[]{7, 3, 1}, deferred.groupsAt(128, 128));
		}
	}

	@Test
	void discardingKeptSourcePicksUpAnEditWithIdenticalFileAttributes() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Path compute = shaders.resolve("composite.csh");
		String first = "#version 430\nlayout(local_size_x=8) in;\nvoid main(){}";
		Files.writeString(compute, first);
		var modified = Files.getLastModifiedTime(compute);
		try {
			try (OpenedPack opened = OpenedPack.openKept(this.pack, Map.of(), "")) {
				assertArrayEquals(new int[]{16, 128, 1},
						PackProgram.loadCompute(opened, "composite").orElseThrow().groupsAt(128, 128));
			}

			Files.writeString(compute, first.replace("x=8", "x=4"));
			Files.setLastModifiedTime(compute, modified);
			OpenedPack.forgetKept();
			try (OpenedPack opened = OpenedPack.openKept(this.pack, Map.of(), "")) {
				assertArrayEquals(new int[]{32, 128, 1},
						PackProgram.loadCompute(opened, "composite").orElseThrow().groupsAt(128, 128));
			}
		} finally {
			OpenedPack.forgetKept();
		}
	}

	@Test
	void usesDeclaredQuadAttributesInCompatibilityProfile() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("final.vsh"), """
				#version 430 compatibility
				in vec3 vaPosition;
				in vec2 vaUV0;
				out vec2 uv;
				void main() { uv = vaUV0; gl_Position = vec4(vaPosition.xy * 2.0 - 1.0, 0.0, 1.0); }
				""");
		Files.writeString(shaders.resolve("final.fsh"), """
				#version 430 compatibility
				in vec2 uv;
				void main() { gl_FragColor = vec4(uv, 0.0, 1.0); }
				""");
		var stage = PackProgram.load(this.pack, "final", true).orElseThrow().program().stages().get(ProgramStage.VERTEX);
		assertTrue(stage.text().contains("#define vaPosition Position"));
		assertTrue(stage.text().contains("#define vaUV0 UV0"));
	}

	@Test
	void scopesFeatureMacrosToOptionalDeclarations() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("shaders.properties"), """
				iris.features.required=CUSTOM_IMAGES
				iris.features.optional=fade_variable
				#ifdef IRIS_FEATURE_SSBO
				voxelizeLightBlocks=true
				#endif
				""");
		try (OpenedPack opened = OpenedPack.open(this.pack, Map.of(), "")) {
			var settings = opened.settings();
			var properties = settings.globalDefines(opened.options());
			assertTrue(opened.properties().voxelizeLightBlocks(properties));
			assertTrue(settings.unitDefines().containsKey("IRIS_FEATURE_FADE_VARIABLE"));
			assertFalse(settings.unitDefines().containsKey("IRIS_FEATURE_CUSTOM_IMAGES"));
			assertFalse(settings.unitDefines().containsKey("IRIS_FEATURE_SSBO"));
		}
	}

	@Test
	void cameraOverlaysFollowLiveShaderProperties() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("shaders.properties"), """
				#ifdef WET
				underwaterOverlay = true
				#else
				vignette = true
				#endif
				""");
		try (OpenedPack opened = OpenedPack.open(this.pack, Map.of(), "")) {
			var dry = opened.properties().cameraOverlays(Map.of());
			assertFalse(dry.underwater());
			assertTrue(dry.vignette());
			var wet = opened.properties().cameraOverlays(Map.of("WET", "1"));
			assertTrue(wet.underwater());
			assertFalse(wet.vignette());
		}
	}

	@Test
	void translatesProjectedVolumeSamples() throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("final.vsh"),
				"#version 120\nvoid main(){ gl_Position=ftransform(); }");
		Files.writeString(shaders.resolve("final.fsh"), """
				#version 120
				uniform sampler3D volume;
				void main(){ gl_FragColor=texture3DProj(volume, vec4(0.5,0.5,0.5,1.0)); }
				""");
		var translated = PackProgram.load(this.pack, "final", true).orElseThrow().program();
		assertTrue(translated.stages().get(ProgramStage.FRAGMENT).text().contains("textureProj("));
	}
}
