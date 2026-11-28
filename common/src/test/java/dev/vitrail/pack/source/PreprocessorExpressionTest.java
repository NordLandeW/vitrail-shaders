package dev.vitrail.pack.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PreprocessorExpressionTest {

	@Test
	void expandsTokensBeforeEvaluatingOperators() {
		var macros = Map.of("A", "1+3", "B", "A", "ON", "", "CHECK", "defined");
		assertEquals(Optional.of(true), PreprocessorExpression.evaluate(
				"2*B == 5 && 2*(A) == 8 && CHECK(A) && defined ON && ON && !MISSING", macros));
	}

	@Test
	void readsFractionalAndOctalLiterals() {
		var result = PreprocessorExpression.decide(
				".5 == 5e-1 && 1E+1 == 012 && 1f/2 == .5 && -0.0 == 0 && 0x1E+2 == 32", Map.of());
		assertEquals(Optional.of(true), result.taken());
		assertTrue(result.fractional());
		assertEquals(Optional.of(false), PreprocessorExpression.evaluate(
				"9007199254740993 == 9007199254740992", Map.of()));
	}

	@Test
	void allowsSpacesAfterTheDirectiveMarker(@TempDir Path pack) throws IOException {
		Path shaders = Files.createDirectory(pack.resolve("shaders"));
		Files.writeString(shaders.resolve("block.properties"), """
				# define MODE 2
				#if MODE == 2
				first
				#endif
				# undef MODE
				#ifndef MODE
				second
				#endif
				""".stripTrailing());
		try (ShaderPackSource source = ShaderPackSource.open(pack)) {
			List<String> lines = new ArrayList<>();
			PropertiesFile.read(source, "block.properties").walk(Map.of(), lines::add);
			assertEquals(List.of("first", "second"), lines);
		}
	}
}
