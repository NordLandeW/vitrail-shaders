package dev.vitrail.fixture;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Locale;

/** Natural block picking and the outline state submitted by the captured world render. */
final class GlassScene {
	static final String HEADER = "render,capture,scene,bay,phase,expectedX,expectedY,expectedZ,expectedBlock,"
			+ "hitType,hitX,hitY,hitZ,hitBlock,hitFace,hitDistance,outlineX,outlineY,outlineZ,outlineBlock,"
			+ "outlineTranslucent,outlineHighContrast,outlineEmpty,renderOutline,hudHidden,mayBuild,"
			+ "hitMatchesExpected,outlineMatchesExpected,validSelection\n";
	private static final String[] BLOCKS = {"minecraft:yellow_stained_glass",
			"minecraft:yellow_stained_glass_pane", "minecraft:stone"};
	private static final String[] BAYS = {"block", "pane", "opaque"};
	private static String observation;
	private static int observedPose = -1;
	private static int requestedPose;

	private GlassScene() {}

	static boolean enabled(String scene) {
		return scene.equals("glass") || scene.equals("glass-unselected");
	}

	private static int bay(int frame) {
		return (frame / 96) % BAYS.length;
	}

	private static BlockPos target(int frame, double ground) {
		return new BlockPos(9 + bay(frame) * 6, (int) ground + 1, 0);
	}

	static boolean ready(Minecraft game, double ground) {
		if (game.level == null || game.player == null || !game.player.getAbilities().mayBuild) return false;
		for (int bay = 0; bay < BAYS.length; bay++) {
			if (!block(game, target(bay * 96, ground)).equals(BLOCKS[bay])) return false;
		}
		return true;
	}

	static void pose(Minecraft game, int frame, double ground, boolean unselected) {
		int step = frame % 96;
		double t = step < 24 ? 0 : step < 40 ? (step - 23) / 16.0
				: step < 64 ? 1 : step < 80 ? (79 - step) / 16.0 : 0;
		double angle = Math.toRadians(-20 + 40 * t);
		double radius = 3.8;
		BlockPos target = target(frame, ground);
		float pitch = (float) Math.toDegrees(Math.atan2(game.player.getEyeHeight() - 1.5, radius));
		// Look above the glass in the control. The background is beyond the player's reach.
		// Keep the same position, yaw, HUD and outline gate; never replace the game's hit result.
		if (unselected) pitch -= 12;
		if (game.gui.hud.isHidden()) game.gui.hud.toggle();
		game.options.setCameraType(CameraType.FIRST_PERSON);
		game.gameRenderer.setRenderBlockOutline(true);
		game.player.snapTo(target.getX() + 0.5 + radius * Math.sin(angle), ground,
				0.5 - radius * Math.cos(angle), (float) Math.toDegrees(angle), pitch);
		requestedPose = frame;
	}

	/** Called at renderLevel HEAD, before any pass can change or discard the extracted state. */
	static void observe(Minecraft game, boolean renderOutline, double ground, boolean unselected) {
		if (game.level == null || game.player == null) {
			observation = null;
			return;
		}
		BlockPos expected = target(requestedPose, ground);
		HitResult hit = game.hitResult;
		BlockHitResult blockHit = hit instanceof BlockHitResult found && hit.getType() == HitResult.Type.BLOCK
				? found : null;
		BlockPos hitPos = blockHit == null ? null : blockHit.getBlockPos();
		var level = game.gameRenderer.gameRenderState().levelRenderState;
		var outline = level.blockOutlineRenderState;
		BlockPos outlinePos = outline == null ? null : outline.pos();
		String hitBlock = block(game, hitPos);
		String outlineBlock = block(game, outlinePos);
		boolean hitMatches = expected.equals(hitPos) && hitBlock.equals(BLOCKS[bay(requestedPose)]);
		boolean outlineMatches = expected.equals(outlinePos) && outlineBlock.equals(BLOCKS[bay(requestedPose)])
				&& !outline.shape().isEmpty();
		boolean visible = renderOutline && !game.gui.hud.isHidden() && game.player.getAbilities().mayBuild;
		boolean valid = visible && (unselected
				? hit != null && hit.getType() == HitResult.Type.MISS && outline == null
				: hitMatches && outlineMatches);
		double distance = hit == null ? Double.NaN : hit.getLocation().distanceTo(level.cameraRenderState.pos);
		observation = (hit == null ? "NONE" : hit.getType().name()) + "," + coordinates(hitPos) + ","
				+ hitBlock + "," + (blockHit == null ? "NONE" : blockHit.getDirection().name()) + ","
				+ String.format(Locale.ROOT, "%.6f", distance) + "," + coordinates(outlinePos) + ","
				+ outlineBlock + "," + (outline == null ? "NONE" : outline.isTranslucent()) + ","
				+ (outline == null ? "NONE" : outline.highContrast()) + ","
				+ (outline == null ? "NONE" : outline.shape().isEmpty()) + "," + renderOutline + ","
				+ game.gui.hud.isHidden() + "," + game.player.getAbilities().mayBuild + ","
				+ hitMatches + "," + outlineMatches + "," + valid + "\n";
		observedPose = requestedPose;
	}

	static String capture(int render, int captured, String scene, double ground) {
		if (observation == null || observedPose != captured) {
			throw new IllegalStateException("Missing same-render glass selection evidence at " + render);
		}
		int step = captured % 96;
		String phase = step < 24 ? "hold-left" : step < 40 ? "sweep-right"
				: step < 64 ? "hold-right" : step < 80 ? "sweep-left" : "hold-left";
		return render + "," + captured + "," + scene + "," + BAYS[bay(captured)] + "," + phase + ","
				+ coordinates(target(captured, ground)) + "," + BLOCKS[bay(captured)] + "," + observation;
	}

	private static String coordinates(BlockPos pos) {
		return pos == null ? ",," : pos.getX() + "," + pos.getY() + "," + pos.getZ();
	}

	private static String block(Minecraft game, BlockPos pos) {
		return pos == null ? "NONE" : BuiltInRegistries.BLOCK.getKey(game.level.getBlockState(pos).getBlock()).toString();
	}
}
