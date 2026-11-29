package dev.vitrail.glsl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the meshes the game's text is drawn from carry, a name plate and a sign's board first among
 * them, and how the names a pack reads are made out of them.
 * <p>
 * <strong>Not one format, which is what {@link SkyVertex} is the other instance of.</strong> The
 * eight pipelines that draw text bind four between them, and the four differ in whether the quad
 * carries a texture coordinate and whether it carries a light map:
 * <pre>
 *     TEXT, TEXT_GRAYSCALE            POSITION_TEX_LIGHTMAP_COLOR  a glyph in the world
 *     the two POLYGON_OFFSET twins    POSITION_TEX_LIGHTMAP_COLOR  the same, nudged off its face
 *     the two SEE_THROUGH twins       POSITION_TEX_COLOR           a glyph read through a wall
 *     TEXT_BACKGROUND                 POSITION_COLOR_LIGHTMAP      a text display's own box
 *     TEXT_BACKGROUND_SEE_THROUGH     POSITION_COLOR               the same, read through a wall
 * </pre>
 * <strong>The box behind a name plate is NOT one of the last two.</strong> 26.2 draws that box as
 * an EFFECT over the font's white glyph, so it takes the glyph's own render type and with it the
 * glyph's own format: {@code BakedSheetGlyph.EffectInstance.renderType} hands back
 * {@code GlyphRenderTypes.select}, which is the very {@code TEXT} or {@code TEXT_SEE_THROUGH} the
 * letters standing on it are drawn with. What the last two rows carry is a text display ENTITY's
 * box, {@code RenderTypes.textBackground} and {@code textBackgroundSeeThrough} having one caller in
 * the whole client, {@code DisplayRenderer.TextDisplayRenderer}, which hands its quads in as custom
 * geometry.
 * <p>
 * So the head is built from the elements actually bound rather than from a table of its own, and
 * the reason is the sky's: the pairing is by name and asymmetric in both directions, a name the
 * stage declares that the format has not got being refused outright
 * ({@code IntermediaryShaderModule.rebind:205-207}) and an element the stage does not declare being
 * stepped over, which shifts the location of everything after it without a word being said.
 * <p>
 * Iris 1.11 widens the lightmapped world font layout. These quads carry the submitting entity,
 * block entity and item IDs as well as the face normal, sprite midpoint and tangent. Background
 * and see-through formats retain the game's layout and supply defaults for missing elements.
 * <p>
 * <strong>The light map is answered at full light where the format has none</strong>, which is the
 * three see-through pipelines, and that is the answer Iris hands every mesh without the element
 * ({@code transform/transformer/VanillaCoreTransformer.java:117-118}). The sampler behind it stays
 * the real light map, which is what {@link LinesVertex} does with the same constant: full light
 * here is half of Iris's answer and the piece is not one Iris draws at full light, so taking the
 * other half would darken nothing and brighten a pack that multiplies the two.
 */
public final class GlyphVertex {

	/** The elements of a glyph in the world, in the format's own order. */
	public static final List<String> WORLD = List.of("Position", "UV0", "UV2", "Color");

	/** A custom semantic keeps the vanilla glyph writer from requiring a normal it does not supply. */
	public static final String NORMAL = "GlyphNormal";

	public static final List<String> EXTENDED = List.of("Position", "UV0", "UV2", "Color", NORMAL,
			EntityVertex.IDENTIFIERS, EntityVertex.MID_TEX_COORD, EntityVertex.TANGENT);

	/** The same glyph read through a wall, which 26.2 draws without a light map. */
	public static final List<String> SEE_THROUGH = List.of("Position", "UV0", "Color");

	/** The box a text display draws behind its lines, which carries no texture at all. */
	public static final List<String> BACKGROUND = List.of("Position", "Color", "UV2");

	/** The same box read through a wall. */
	public static final List<String> BACKGROUND_SEE_THROUGH = List.of("Position", "Color");

	/**
	 * Every name any of the four may carry, which is what a pack may therefore not use for something
	 * of its own.
	 * <p>
	 * The union and not the bound format, for the reason {@link SkyVertex#ATTRIBUTES} gives: this
	 * list only decides which of the pack's own symbols are renamed out of the way, and renaming one
	 * the bound format happens not to carry costs nothing.
	 */
	public static final List<String> ATTRIBUTES = WORLD;

	private GlyphVertex() {
	}

	/**
	 * The head of a text vertex stage: the elements the bound format carries, the names a pack reads
	 * made out of them, and constants for everything the quad has not got.
	 *
	 * @param bound       the elements of the format this piece's pipeline binds, in the format's own
	 *                    order. Exactly these are declared, and no others
	 * @param used        every name the rewritten body mentions, so that nothing is declared for a
	 *                    pack that never asks
	 * @param synthesized the vertex inputs the pack declared for itself and that were taken out of
	 *                    the body, by name and with the type the pack gave them
	 */
	public static List<String> prologue(List<String> bound, Set<String> used,
			Map<String, String> synthesized) {
		List<String> lines = new ArrayList<>();

		for (String attribute : bound) {
			lines.add("in " + VertexPrologue.elementType(attribute) + " " + attribute + ";");
		}

		lines.add("#define of_Vertex vec4(Position, 1.0)");
		lines.add("#define of_Color Color");

		// The middle of a texel where the format has no coordinate, which is the two background
		// quads: nothing is bound behind gtexture for them, the game's own pipeline declaring no
		// Sampler0, so what a pack samples there is the one white texel GeometryProgram falls back
		// on and the corner would read the same value. LinesVertex answers its own mesh the same way.
		lines.add("#define of_MultiTexCoord0 " + (bound.contains("UV0")
				? "vec4(UV0, 0.0, 1.0)"
				: "vec4(0.5, 0.5, 0.0, 1.0)"));

		// Full light where 26.2 dropped the element, which is all three see-through pipelines. Unit
		// two is a second name for the light map and not a unit of its own, which is what Iris makes
		// of it as well (transform/transformer/VanillaTransformer.java:77 renaming one into the other).
		String light = bound.contains("UV2") ? "vec4(UV2, 0.0, 1.0)" : EntityVertex.FULL_LIGHT;
		lines.add("#define of_MultiTexCoord1 " + light);
		lines.add("#define of_MultiTexCoord2 " + light);
		lines.addAll(VertexPrologue.blankTexCoords());

		if (bound.contains(NORMAL)) {
			lines.add("#define of_Normal " + NORMAL + ".xyz");
			EntityVertex.appendSpriteInputs(lines, used, synthesized);
		} else {
			lines.add("#define of_Normal vec3(0.0, 0.0, 1.0)");
			lines.addAll(VertexPrologue.tail(used, synthesized));
		}

		return List.copyOf(lines);
	}
}
