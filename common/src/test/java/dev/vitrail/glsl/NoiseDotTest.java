package dev.vitrail.glsl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.vitrail.pack.model.ProgramStage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NoiseDotTest {
	@TempDir
	Path pack;

	@Test
	void retainsPackNoiseCoefficientsAndScale() throws IOException {
		String source = translate("""
				float noise(vec3 p, vec3 weight, float scale) {
					return fract(cos(dot(p, weight)) * scale);
				}
				void main() { gl_FragColor = vec4(noise(gl_FragCoord.xyz, vec3(2, 3, 5), 911.0)); }
				""");
		assertTrue(source.contains("fract(cos(" + GlslTranslator.NOISE_DOT + "(p, weight)) * scale)"));
		assertTrue(source.contains("precise float s = a.x * b.x;"));
		assertTrue(source.contains("s = fma(a.y, b.y, s);"));
		for (String type : List.of("float", "vec2", "vec3", "vec4")) {
			assertTrue(source.contains(GlslTranslator.NOISE_DOT + "(" + type + " a, " + type + " b)"));
		}
	}

	@Test
	void leavesThePacksDotMacroInControl() throws IOException {
		String source = translate("""
				#define dot(a,b) ((a).x * (b).y)
				float noise(vec2 p) { return fract(sin(dot(p, vec2(3, 5))) * 193.125); }
				void main() { gl_FragColor = vec4(noise(gl_FragCoord.xy)); }
				""");
		assertFalse(source.contains(GlslTranslator.NOISE_DOT));
	}

	private String translate(String fragment) throws IOException {
		Path shaders = Files.createDirectory(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("final.vsh"), "#version 430 compatibility\nvoid main() { gl_Position=ftransform(); }");
		Files.writeString(shaders.resolve("final.fsh"), "#version 430 compatibility\n" + fragment);
		return PackProgram.load(this.pack, "final", true).orElseThrow().program()
				.stages().get(ProgramStage.FRAGMENT).text();
	}
}
