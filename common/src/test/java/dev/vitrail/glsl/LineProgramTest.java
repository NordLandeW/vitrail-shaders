package dev.vitrail.glsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.vitrail.pack.model.AlphaTest;
import dev.vitrail.pack.model.ProgramStage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the generated input and entry-point contracts, independently of GPU rendering. */
class LineProgramTest {
	@Test
	void dedicatedLineProgramKeepsItsDirectionAndRunsOnce(@TempDir Path pack) throws Exception {
		for (String version : List.of("120", "330 compatibility", "330 core")) {
			String vertex = translate(pack, "gbuffers_line", version);
			assertTrue(vertex.contains("#define of_Vertex vec4(Position, 1.0)"), version);
			assertTrue(vertex.contains("#define of_Normal Normal.xyz"), version);
			assertEquals(1, calls(vertex, "ofPackMain();"), version);
			assertFalse(vertex.contains("of_WidenLine"), version);
			assertTrue(vertex.contains("uniform DynamicTransforms"), version);
		}
	}

	@Test
	void legacyBasicFallbackStillWidensTheLine(@TempDir Path pack) throws Exception {
		String vertex = translate(pack, "gbuffers_basic", "330 compatibility");
		assertTrue(vertex.contains("#define of_Vertex vec4(Position + of_LineOffset, 1.0)"));
		assertTrue(vertex.contains("#define of_Normal vec3(0.0, 0.0, 1.0)"));
		assertEquals(2, calls(vertex, "ofPackMain();"));
		assertTrue(vertex.contains("of_WidenLine(gl_Position, of_LineEnd)"));
		assertTrue(vertex.contains("uniform DynamicTransforms"));
	}

	@Test
	void coreBasicFallbackOwnsItsVertexExpansion(@TempDir Path pack) throws Exception {
		String vertex = translate(pack, "gbuffers_basic", "330 core");
		assertTrue(vertex.contains("#define of_Normal Normal.xyz"));
		assertEquals(1, calls(vertex, "ofPackMain();"));
		assertFalse(vertex.contains("of_WidenLine"));
	}

	private static String translate(Path pack, String program, String version) throws Exception {
		Path shaders = Files.createDirectories(pack.resolve("shaders"));
		Files.writeString(shaders.resolve(program + ".vsh"), "#version " + version + "\n" + """
				varying vec3 direction;
				void main() {
				    direction = gl_Normal;
				    gl_Position = gl_ProjectionMatrix * gl_ModelViewMatrix * gl_Vertex;
				}
				""");
		Files.writeString(shaders.resolve(program + ".fsh"), "#version " + version + "\n" + """
				varying vec3 direction;
				void main() { gl_FragColor = vec4(abs(direction), 1.0); }
				""");
		var element = new PackProgram.GeometryElement("outline", "gbuffers_line", AlphaTest.OFF,
				VertexInputs.LINES, false);
		var loaded = PackProgram.loadGeometry(pack, "", List.of(element), Map.of(), "").get("outline");
		return loaded.program().stages().get(ProgramStage.VERTEX).text();
	}

	private static int calls(String source, String expression) {
		return (source.length() - source.replace(expression, "").length()) / expression.length();
	}
}
