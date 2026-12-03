package dev.vitrail.glsl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the mesh the game's lines are drawn from carries, the block outline first among them, and
 * how the names a pack reads are made out of it.
 * <p>
 * {@code DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH} holds four elements: {@code
 * Position} as three floats, {@code Color} as four normalised bytes, {@code Normal} as four
 * normalised bytes of which three are read, {@code LineWidth} as one float. The game emits every
 * edge as two vertices carrying the same normal, which is the edge's own direction, writes each of
 * them twice into the buffer ({@code BufferBuilder.endLastVertex} under the lines topology) and
 * indexes every four as two triangles ({@code PrimitiveTopology.indexCount}), so an edge reaches
 * the vertex stage as a degenerate quad. Its {@code rendertype_lines} stage opens it: each vertex
 * is pushed off the line by half the width, one way for an even vertex and the other for an odd
 * one, along the screen normal of the edge's projection ({@code core/rendertype_lines.vsh}). The
 * mesh itself is thin; the width is made in the vertex stage or it is not made at all.
 * <p>
 * A dedicated {@code gbuffers_line} program owns the expansion. Iris selects its core transformer
 * for that program regardless of the declared GLSL profile, supplying the actual position and edge
 * direction and running the pack's main once. A core-profile basic fallback has the same contract.
 * <p>
 * A compatibility-profile fallback instead receives Iris's legacy wrapper: main runs once with the
 * edge direction added to the position and once without it, then {@link #WIDEN} expands between
 * the two projected endpoints. Its legacy normal is plus Z; {@code vaNormal} still reads the edge
 * direction. Only this path needs {@link #OFFSET}. The widening leaves a zero screen direction
 * alone rather than normalising it into a NaN.
 * <p>
 * The light map is answered at full light, which is what Iris hands a mesh without a light
 * element ({@code VanillaTransformer.java:103-105}), the sampler behind it staying the real light
 * map, and {@code vaUV2} with nought, which is what an attribute Iris declares and nothing fills
 * reads there ({@code VanillaCoreTransformer.java:119}); the texture coordinate is the centre of
 * a texel, the first file's answer for a mesh without one ({@code :86-88}).
 */
public final class LinesVertex {

	/** The elements of the lines mesh, in the format's own order. */
	public static final List<String> ATTRIBUTES = List.of("Position", "Color", "Normal", "LineWidth");

	/** The names a pack written for Iris reads straight off the mesh, answered here as macros. */
	public static final Set<String> ANSWERED = Set.of("vaPosition", "vaNormal", "vaColor");

	/** The direction the wrapper adds to the position on its first run, nought on the second. */
	public static final String OFFSET = "of_LineOffset";

	/** The function the wrapper calls with the two clip positions, which widens the edge. */
	public static final String WIDEN = "of_WidenLine";

	private LinesVertex() {
	}

	/**
	 * The head of a lines vertex stage: the four elements, the names a pack reads made out of
	 * them, and constants for everything the mesh has not got.
	 *
	 * @param used        every name the rewritten body mentions, so that nothing is declared for a
	 *                    pack that never asks
	 * @param synthesized the vertex inputs the pack declared for itself and that were taken out of
	 *                    the body, by name and with the type the pack gave them
	 * @param coreProfile whether the pack owns the expansion and reads the actual edge direction
	 */
	public static List<String> prologue(Set<String> used, Map<String, String> synthesized,
			boolean coreProfile) {
		List<String> lines = new ArrayList<>();

		for (String attribute : ATTRIBUTES) {
			lines.add("in " + VertexPrologue.elementType(attribute) + " " + attribute + ";");
		}

		if (coreProfile) {
			lines.add("#define of_Vertex vec4(Position, 1.0)");
		} else {
			lines.add("vec3 " + OFFSET + " = vec3(0.0);");
			lines.add("#define of_Vertex vec4(Position + " + OFFSET + ", 1.0)");
		}
		lines.add("#define of_Color Color");
		lines.add("#define of_MultiTexCoord0 vec4(0.5, 0.5, 0.0, 1.0)");
		lines.add("#define of_MultiTexCoord1 " + EntityVertex.FULL_LIGHT);
		lines.add("#define of_MultiTexCoord2 " + EntityVertex.FULL_LIGHT);
		lines.addAll(VertexPrologue.blankTexCoords());

		lines.add("#define of_Normal " + (coreProfile ? "Normal.xyz" : "vec3(0.0, 0.0, 1.0)"));

		VertexPrologue.globals(used, synthesized, Map.of()).forEach((name, type) -> lines.add(
				ANSWERED.contains(name)
						? "#define " + name + " " + answer(name)
						: VertexPrologue.declaration(name, type)));

		return List.copyOf(lines);
	}

	/**
	 * The widening, declared after the head and before the wrapper that calls it. The screen size
	 * comes from the two uniforms every pack may read, which the translation supplies where the
	 * pack did not declare them. An edge whose two ends project to one point is left where the
	 * pack put it: a pack that widened the edge by itself hands both runs the same position, and a
	 * direction normalised out of nought would carry a NaN into the position.
	 */
	public static List<String> widen() {
		return List.of(
				"void " + WIDEN + "(inout vec4 lineStart, vec4 lineEnd) {",
				"    vec2 screenSize = vec2(viewWidth, viewHeight);",
				"    vec3 ndc1 = lineStart.xyz / lineStart.w;",
				"    vec3 ndc2 = lineEnd.xyz / lineEnd.w;",
				"    vec2 along = (ndc2.xy - ndc1.xy) * screenSize;",
				"    if (dot(along, along) < 1.0e-12) {",
				"        return;",
				"    }",
				"    vec2 lineScreenDirection = normalize(along);",
				"    vec2 lineOffset = vec2(-lineScreenDirection.y, lineScreenDirection.x) * LineWidth"
						+ " / screenSize;",
				"    if (lineOffset.x < 0.0) {",
				"        lineOffset *= -1.0;",
				"    }",
				"    if (gl_VertexIndex % 2 == 0) {",
				"        lineStart = vec4((ndc1 + vec3(lineOffset, 0.0)) * lineStart.w, lineStart.w);",
				"    } else {",
				"        lineStart = vec4((ndc1 - vec3(lineOffset, 0.0)) * lineStart.w, lineStart.w);",
				"    }",
				"}");
	}

	private static String answer(String name) {
		return switch (name) {
			case "vaPosition" -> "Position";
			case "vaNormal" -> "Normal.xyz";
			default -> "Color";
		};
	}
}
