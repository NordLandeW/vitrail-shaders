package dev.vitrail.fixture;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-only Fabric mod. Each screenshot and pose belongs to one completed world render. */
public final class FrameCapture {
	private static final int FRAMES = positive("fixture.count", 240);
	private static final long WARMUP_NANOS = positive("fixture.warmupSeconds", 7) * 1_000_000_000L;
	private static final int STRIDE = positive("fixture.downsample", 1);
	private static final double GROUND = Double.parseDouble(System.getProperty("fixture.ground", "100"));
	private static final int[] CROP = crop(System.getProperty("fixture.crop"));
	private static final String SCENE = System.getProperty("fixture.scene", "static");
	private static final AtomicInteger SAVED = new AtomicInteger();
	private static final Map<Integer, List<String>> EVENTS = new HashMap<>();
	private static volatile boolean ready;
	private static boolean requested;
	private static boolean reloading;
	private static boolean done;
	private static int render;
	private static int warmup;
	private static int captured;
	private static int previousCapture;
	private static int gaps;
	private static long start;

	private FrameCapture() {}

	public static boolean observesSelection() {
		return GlassScene.enabled(SCENE);
	}

	public static void beforeWorld(Minecraft game, boolean renderOutline) {
		GlassScene.observe(game, renderOutline, GROUND, SCENE.equals("glass-unselected"));
	}

	public static void afterWorld(Minecraft game) {
		int id = ++render;
		var server = game.getSingleplayerServer();
		if (done || reloading || server == null || game.player == null) {
			return;
		}
		Path directory = game.gameDirectory.toPath().resolve("capture");
		if (!requested) {
			requested = true;
			server.execute(() -> {
				try {
					List<String> setup = Files.readAllLines(directory.resolve("commands.txt"));
					if (setup.stream().anyMatch(line -> line.startsWith("fill "))) {
						for (int x = -1; x <= 2; x++) {
							for (int z = -1; z <= 2; z++) {
								server.overworld().getChunk(x, z);
							}
						}
					}
					Path events = directory.resolve("events.txt");
					if (Files.isRegularFile(events)) {
						for (String line : Files.readAllLines(events)) {
							if (line.isBlank()) continue;
							String[] event = line.strip().split("\\s+", 2);
							EVENTS.computeIfAbsent(Integer.parseInt(event[0]), k -> new ArrayList<>()).add(event[1]);
						}
					}
					for (String command : setup) {
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
					}
					ready = true;
				} catch (IOException ex) {
					throw new UncheckedIOException(ex);
				}
			});
		}
		if (!ready || (captured == 0 && game.gui.screen() != null)) {
			return;
		}
		if (start == 0 && observesSelection() && !GlassScene.ready(game, GROUND)) {
			pose(game, 0);
			return;
		}
		if (start == 0 && (SCENE.equals("beacon") || SCENE.equals("beacon-off"))
				&& !beaconsReady(game, SCENE.equals("beacon"))) {
			pose(game, 0);
			return;
		}
		if (start == 0) {
			if (SCENE.equals("mob-bow") && !SkeletonBow.ready(game.level)) return;
			start = System.nanoTime();
		}
		if (++warmup < 120 || System.nanoTime() - start < WARMUP_NANOS) {
			pose(game, 0);
			return;
		}
		if (captured == FRAMES) {
			if (SAVED.get() == FRAMES) {
				String sequence = gaps == 0 ? " consecutive world renders"
						: " world renders in " + (gaps + 1) + " contiguous segments";
				write(directory.resolve("complete.txt"), FRAMES + sequence + "\n");
				done = true;
				game.stop();
			}
			return;
		}
		if (previousCapture != 0 && id != previousCapture + 1) {
			write(directory.resolve("gaps.csv"), previousCapture + "," + id + "\n");
			gaps++;
		}
		previousCapture = id;
		String irisState = IrisCaptureState.sample(id);
		if (!irisState.isEmpty()) write(directory.resolve("iris-pipeline.tsv"), irisState);
		if (captured == 0 && !irisState.isEmpty()) {
			write(directory.resolve("iris-targets.txt"), IrisCaptureState.targetFormats());
		}
		var camera = game.gameRenderer.mainCamera();
		var eye = camera.position();
		var target = game.gameRenderer.mainRenderTarget();
		write(directory.resolve("poses.csv"), String.format(Locale.ROOT,
				"%d,%.5f,%.5f,%.5f,%d,%.4f,%.4f,%d,%d%n", id, eye.x, eye.y, eye.z,
				System.nanoTime(), camera.yRot(), camera.xRot(), target.width, target.height));
		if (SCENE.equals("held-view") || SCENE.equals("use-bow") || SCENE.equals("use-shield")) {
			var player = game.player;
			write(directory.resolve("held.csv"), String.format(Locale.ROOT, "%d,%s,%s,%s,%s,%d%n",
					id, BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()),
					BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()),
					BuiltInRegistries.ITEM.getKey(player.getUseItem().getItem()),
					player.isUsingItem() ? player.getUsedItemHand().name() : "NONE", player.getTicksUsingItem()));
		}
		if (SCENE.equals("mob-bow")) {
			write(directory.resolve("mob-bow.csv"), SkeletonBow.capture(game, id, captured));
		}
		if (observesSelection()) {
			if (captured == 0) write(directory.resolve("glass.csv"), GlassScene.HEADER);
			write(directory.resolve("glass.csv"), GlassScene.capture(id, captured, SCENE, GROUND));
		}
		Path file = directory.resolve("frame_" + id + ".png");
		Screenshot.takeScreenshot(target, image -> {
			try (image) {
				if (CROP != null || STRIDE > 1) {
					int x = CROP == null ? 0 : CROP[0];
					int y = CROP == null ? 0 : CROP[1];
					int width = CROP == null ? image.getWidth() : CROP[2];
					int height = CROP == null ? image.getHeight() : CROP[3];
					if (x > image.getWidth() - width || y > image.getHeight() - height) {
						throw new IllegalArgumentException("fixture.crop outside the captured render");
					}
					try (NativeImage sample = new NativeImage(Math.max(1, width / STRIDE),
							Math.max(1, height / STRIDE), false)) {
						image.resizeSubRectTo(x, y, width, height, sample);
						sample.writeToFile(file);
					}
				} else {
					image.writeToFile(file);
				}
				SAVED.incrementAndGet();
			} catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		});
		pose(game, ++captured);
		var commands = EVENTS.get(captured);
		if (commands != null) {
			server.execute(() -> commands.forEach(command ->
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command)));
		}
	}

	private static boolean beaconsReady(Minecraft game, boolean powered) {
		int y = (int) GROUND;
		if (game.level == null
				|| !(game.level.getBlockEntity(new BlockPos(10, y, 9)) instanceof BeaconBlockEntity white)
				|| !(game.level.getBlockEntity(new BlockPos(20, y, 9)) instanceof BeaconBlockEntity red)) {
			return false;
		}
		return powered ? !white.getBeamSections().isEmpty() && red.getBeamSections().size() >= 2
				: white.getBeamSections().isEmpty() && red.getBeamSections().isEmpty();
	}

	private static void pose(Minecraft game, int rendered) {
		int step = rendered % 96;
		double t = step < 24 ? 0 : step < 40 ? (step - 23) / 16.0
				: step < 64 ? 1 : step < 80 ? (79 - step) / 16.0 : 0;
		switch (SCENE) {
			case "static", "held-view", "mob-bow" -> {}
			case "glass", "glass-unselected" -> GlassScene.pose(game, rendered, GROUND,
					SCENE.equals("glass-unselected"));
			case "use-bow", "use-shield" -> {
				int phase = rendered % 192;
				game.options.keyUse.setDown(rendered < FRAMES && (phase < 32 || phase >= 96));
			}
			case "cross", "block", "control" -> {
				double x = switch (SCENE) {
					case "cross" -> 15.75;
					case "block" -> 14.75;
					default -> 15.2;
				};
				game.player.snapTo(x + 0.5 * t, GROUND, -4.5, 0, 9);
			}
			case "sign" -> {
				double angle = Math.PI * t;
				game.player.snapTo(15.5 + 2.2 * Math.sin(angle), GROUND, 0.5 - 2.2 * Math.cos(angle),
						(float) Math.toDegrees(angle), 19);
			}
			case "beacon", "beacon-off" -> game.player.snapTo(15.5 + 2.0 * t, GROUND, -4.5,
					(float) (8.0 - 16.0 * t), (float) (-5.0 - 52.0 * t));
			case "items" -> {
				int bay = step / 24;
				game.player.snapTo(8.5 + 16 * (bay % 2), GROUND, -4.75 + 12 * (bay / 2), 0, 4);
			}
			case "turn" -> game.player.snapTo(15.75, GROUND, -4.5, (float) (65 * t), 9);
			case "waterline" -> game.player.snapTo(15.75, GROUND - 1.0 - 1.4 * t, 10.5, 0, 5);
			case "reload" -> {
				if (rendered > 0 && rendered == FRAMES / 3) {
					reloading = true;
					game.reloadResourcePacks().whenCompleteAsync((ignored, failure) -> {
						Path output = game.gameDirectory.toPath().resolve("capture");
						if (failure != null) {
							write(output.resolve("reload-error.txt"), failure + "\n");
							done = true;
							game.stop();
						} else {
							write(output.resolve("reloaded.txt"), render + "\n");
						}
						reloading = false;
					}, game);
				}
			}
			case "resize" -> {
				if (rendered == FRAMES / 3) game.getWindow().setWindowed(800, 450);
				if (rendered == FRAMES * 2 / 3) game.getWindow().setWindowed(640, 360);
			}
			default -> throw new IllegalArgumentException("Unknown fixture scene " + SCENE);
		}
	}

	private static int positive(String property, int fallback) {
		int value = Integer.parseInt(System.getProperty(property, Integer.toString(fallback)));
		if (value < 1) throw new IllegalArgumentException(property + " must be positive");
		return value;
	}

	private static int[] crop(String option) {
		if (option == null) return null;
		int[] rect = java.util.Arrays.stream(option.split(",")).mapToInt(Integer::parseInt).toArray();
		if (rect.length != 4 || rect[0] < 0 || rect[1] < 0 || rect[2] <= 0 || rect[3] <= 0) {
			throw new IllegalArgumentException("fixture.crop expects x,y,width,height");
		}
		return rect;
	}

	private static void write(Path path, String text) {
		try {
			Files.writeString(path, text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}
}
