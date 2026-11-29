package dev.vitrail.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderPipelines;

import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * The pipelines of the game's own table that Minecraft 26.2 and 26.3 name differently or keep in
 * only one of the two, one method each, so that the tables keyed on them are shared and the
 * difference lives in one file per game.
 * <p>
 * A null or empty mapping represents a pipeline or format absent from this version.
 */
public final class GamePipelines {

	/** Combined foil pipelines and the material pipelines they extend. */
	static Map<RenderPipeline, RenderPipeline> foilMaterials() {
		return Map.of();
	}

	/** Projected compass and clock foil is a separate draw in this version. */
	public static @Nullable VertexFormat specialFoilFormat() {
		return null;
	}

	private GamePipelines() {
	}

	/** The translucent armour layer, drawn over a wolf's armour where it is cracked. */
	public static RenderPipeline armorTranslucent() {
		return RenderPipelines.ARMOR_TRANSLUCENT;
	}

	/**
	 * False for every pipeline: this game files a blending render type among the translucent
	 * features, and forces none of them into the solid phase.
	 */
	public static boolean solidPhase(RenderPipeline pipeline) {
		return false;
	}

	/** The box a text display draws behind its lines, depth tested. */
	public static @Nullable RenderPipeline textBackground() {
		return RenderPipelines.TEXT_BACKGROUND;
	}

	/** The same box for a text display seen through walls. */
	public static @Nullable RenderPipeline textBackgroundSeeThrough() {
		return RenderPipelines.TEXT_BACKGROUND_SEE_THROUGH;
	}

	/** The weather the game draws in the ordinary case, tested against depth and writing none. */
	public static RenderPipeline weather() {
		return RenderPipelines.WEATHER_NO_DEPTH_WRITE;
	}

	/** The weather that writes depth, which the game picks under its improved transparency. */
	public static @Nullable RenderPipeline weatherDepthWrite() {
		return RenderPipelines.WEATHER_DEPTH_WRITE;
	}
}
