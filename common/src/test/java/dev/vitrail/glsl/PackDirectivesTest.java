package dev.vitrail.glsl;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.vitrail.pack.model.ProgramStage;
import dev.vitrail.pack.source.OpenedPack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackDirectivesTest {

	@TempDir
	Path pack;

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
