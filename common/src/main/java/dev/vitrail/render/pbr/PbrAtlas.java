package dev.vitrail.render.pbr;

import dev.vitrail.Vitrail;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntBinaryOperator;

/**
 * The two images that follow one atlas of the game: the same size, the same mip chain, and each
 * sprite at the same place, so that one texture coordinate reads the albedo, the surface and the
 * material of a block at once.
 * <p>
 * That layout is the whole trick and it is Iris's: {@code pbr/loader/AtlasPBRLoader.java:55-74}
 * walks the sprites of an atlas the game has just stitched and puts each {@code _n} and {@code _s}
 * it finds at the base sprite's own x and y. A pack never learns that these are separate images.
 * <p>
 * Companion frames advance with the texture atlas tick, using their own metadata and mip chains.
 */
final class PbrAtlas implements AutoCloseable {

	/** Sampled, cleared, and written a rectangle at a time. Nothing ever draws into one of these. */
	private static final int USAGE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING
			| GpuTexture.USAGE_RENDER_ATTACHMENT;

	/**
	 * The atlas this one follows, held to answer whether a pass drawing with a given image is the
	 * pass these maps belong to. Identity and never contents: two atlases can hold the same texels
	 * and still be two.
	 */
	private final GpuTexture base;
	private final List<Animation> animations = new ArrayList<>();
	private final Map<PbrMap, GpuTextureView> views = new EnumMap<>(PbrMap.class);
	private final Map<PbrMap, GpuTexture> textures = new EnumMap<>(PbrMap.class);

	private PbrAtlas(GpuTexture base) {
		this.base = base;
	}

	/**
	 * Reads what a resource pack ships beside the sprites of one atlas and uploads it, or answers
	 * null when it ships nothing at all for this atlas.
	 * <p>
	 * Null rather than a pair of empty images, and it is what decides the picture: a name bound to
	 * nothing throws at the bind, so the caller has to fall back on the one flat texel Iris falls
	 * back on. Allocating a second atlas to hold that texel repeated would cost the memory of the
	 * atlas to say the same thing.
	 *
	 * @param atlas   what the atlas is called, used for the labels and the log line
	 * @param base    the texture the game stitched, which gives the size and the length of the chain
	 * @param sprites every sprite of that atlas, in any order
	 * @param labPbr  whether the resource pack declares the labPBR format, which changes how the
	 *                specular map is reduced and how it is filtered
	 */
	static PbrAtlas read(Identifier atlas, GpuTexture base,
			Collection<TextureAtlasSprite> sprites, ResourceManager resources, boolean labPbr) {
		PbrAtlas built = new PbrAtlas(base);

		try {
			for (PbrMap map : PbrMap.values()) {
				built.fill(atlas, map, sprites, resources, labPbr);
			}
		} catch (RuntimeException | Error e) {
			built.close();

			throw e;
		}

		if (built.views.isEmpty()) {
			return null;
		}

		return built;
	}

	/** The image behind one of the two names, or null where the pack ships nothing for it. */
	GpuTextureView view(PbrMap map) {
		return this.views.get(map);
	}

	/** Whether these maps belong to the image a pass is drawing with. */
	@SuppressWarnings("ReferenceEquality")
	boolean follows(GpuTextureView atlas) {
		return atlas != null && atlas.texture() == this.base;
	}

	@Override
	public void close() {
		this.animations.forEach(Animation::close);
		this.animations.clear();
		// The views first: closing a texture does not close the views onto it, and nothing on the
		// Vulkan backend checks that a bound view is still alive.
		this.views.values().forEach(GpuTextureView::close);
		this.views.clear();
		this.textures.values().forEach(GpuTexture::close);
		this.textures.clear();
	}

	/**
	 * Builds one of the two images, and does nothing at all when no sprite of the atlas has a map of
	 * that kind. The texture is created only once the first sprite is in hand, which is what keeps
	 * an ordinary install from paying an atlas of memory for two images of nothing.
	 */
	private void fill(Identifier atlas, PbrMap map, Collection<TextureAtlasSprite> sprites,
			ResourceManager resources, boolean labPbr) {
		int width = this.base.getWidth(0);
		int height = this.base.getHeight(0);
		int levels = this.base.getMipLevels();

		List<Animation> found = new ArrayList<>();
		try {
			for (TextureAtlasSprite sprite : sprites) {
				Animation read = read(sprite, map, resources, labPbr, levels, width);
				if (read != null) {
					found.add(read);
				}
			}

			if (found.isEmpty()) {
				return;
			}

			GpuDevice device = RenderSystem.getDevice();
			GpuTexture texture = device.createTexture(() -> atlas.toString() + map.suffix(), USAGE,
					GpuFormat.RGBA8_UNORM, width, height, 1, levels);
			this.textures.put(map, texture);
			this.views.put(map, device.createTextureView(texture));

			CommandEncoder encoder = device.createCommandEncoder();
			// Every level of the chain and not only the base: the backend's clear takes a level count
			// of the whole texture, VulkanCommandEncoder:350-359. This is what a sprite with no map
			// of its own reads, and it has to reach the levels too, since a chain whose tail was
			// never written holds whatever the driver left there rather than a coarser image.
			encoder.clearColorTexture(texture, map.missing());

			for (Animation sprite : found) {
				sprite.current().upload(encoder, texture);
				if (sprite.sequence.size() > 1) {
					sprite.texture = texture;
					this.animations.add(sprite);
				}
			}

			Vitrail.logger().info("The resource pack answers {} for {} of the {} sprites of {}",
					map.sampler(), found.size(), sprites.size(), atlas);
		} finally {
			// In a finally because these are native allocations and the loop above is where a badly
			// drawn map throws: a sprite read and never uploaded would otherwise hold its whole mip
			// chain off the Java heap for the rest of the session, where nothing would ever find it.
			found.stream().filter(sprite -> sprite.texture == null).forEach(Animation::close);
		}
	}

	/**
	 * One sprite's map, read, scaled to the sprite's own size, reduced, and padded, or null where the
	 * pack ships none for it or ships one this cannot use.
	 *
	 * @param levels how many mip levels the atlas carries
	 * @param width  the atlas width, which is what turns the sprite's first texture coordinate back
	 *               into the padding it was built from
	 */
	private static Animation read(TextureAtlasSprite sprite, PbrMap map, ResourceManager resources,
			boolean labPbr, int levels, int width) {
		Identifier location = location(sprite.contents().name(), map);
		Optional<Resource> resource = resources.getResource(location);
		if (resource.isEmpty()) {
			return null;
		}

		NativeImage image = null;
		try {
			try (InputStream stream = resource.get().open()) {
				image = NativeImage.read(stream);
			}

			Optional<AnimationMetadataSection> animation = resource.get().metadata()
					.getSection(AnimationMetadataSection.TYPE);
			int imageWidth = image.getWidth();
			int imageHeight = image.getHeight();
			FrameSize frame = animation.map(section -> section.calculateFrameSize(imageWidth, imageHeight))
					.orElseGet(() -> new FrameSize(imageWidth, imageHeight));
			if (frame.width() > imageWidth || frame.height() > imageHeight
					|| frame.width() <= 0 || frame.height() <= 0
					|| imageWidth % frame.width() != 0 || imageHeight % frame.height() != 0) {
				Vitrail.logger().warn("{} declares a frame of {}x{} and is {}x{}, so its sprite keeps "
						+ "the flat {} value", location, frame.width(), frame.height(), imageWidth,
						imageHeight, map.sampler());
				return null;
			}

			int columns = imageWidth / frame.width();
			int count = columns * (imageHeight / frame.height());
			AnimationMetadataSection metadata = animation.orElse(null);
			List<Frame> sequence = new ArrayList<>();
			int duration = metadata == null ? 1 : metadata.defaultFrameTime();
			if (metadata != null && metadata.frames().isPresent()) {
				for (var step : metadata.frames().get()) {
					if (step.index() >= 0 && step.index() < count && step.timeOr(duration) > 0) {
						sequence.add(new Frame(step.index(), step.timeOr(duration)));
					}
				}
			} else {
				for (int index = 0; index < count; index++) {
					sequence.add(new Frame(index, duration));
				}
			}
			if (sequence.isEmpty()) {
				return null;
			}
			Animation result = new Animation(sequence, metadata != null && metadata.interpolatedFrames());
			try {
				for (Frame step : sequence) {
					if (!result.frames.containsKey(step.index())) {
						result.frames.put(step.index(), buildSprite(sprite, map, labPbr, levels, width,
								image, frame, step.index() % columns, step.index() / columns));
					}
				}
				return result;
			} catch (RuntimeException | Error failure) {
				result.close();
				throw failure;
			}
		} catch (IOException | RuntimeException e) {
			Vitrail.logger().warn("{} could not be read, so its sprite keeps the flat {} value",
					location, map.sampler(), e);
			return null;
		} finally {
			if (image != null) {
				image.close();
			}
		}
	}

	private static Sprite buildSprite(TextureAtlasSprite sprite, PbrMap map, boolean labPbr,
			int levels, int width, NativeImage source, FrameSize frame, int column, int row) {
		// The first texture coordinate includes the stitcher's replicated border.
		int padding = Math.max(0, Math.round(sprite.getU0() * width) - sprite.getX());
		NativeImage[] chain = new NativeImage[levels];
		NativeImage level = source;
		try {
			if (source.getWidth() != frame.width() || source.getHeight() != frame.height()) {
				level = pixels(frame.width(), frame.height(), (x, y) ->
							source.getPixel(column * frame.width() + x, row * frame.height() + y));
			}

			NativeImage sized = scale(level, sprite.contents().width(), sprite.contents().height());
			if (level != sized && level != source) {
				level.close();
			}
			level = sized;

			for (int index = 0; index < levels; index++) {
				if (index > 0) {
					NativeImage smaller = reduce(level, map, labPbr);
					if (level != source) {
						level.close();
					}
					level = smaller;
				}

				chain[index] = pad(level, padding >> index);
			}

			return new Sprite(sprite.getX(), sprite.getY(), chain);
		} catch (RuntimeException | Error failure) {
			for (NativeImage padded : chain) {
				if (padded != null) {
					padded.close();
				}
			}
			throw failure;
		} finally {
			if (level != source) {
				level.close();
			}
		}
	}

	/**
	 * Where a map lives beside its sprite. The sprite's own path already carries its folder, which is
	 * why {@code textures/} is put back here and nowhere else.
	 */
	private static Identifier location(Identifier sprite, PbrMap map) {
		String path = sprite.getPath() + map.suffix() + ".png";

		// A sprite outside textures/ says so in its own path, and CIT Resewn is the one that puts
		// sprites there. Iris carries the same exception and for the same reason,
		// pbr/loader/AtlasPBRLoader.java:171-178.
		if (path.startsWith("optifine/cit/")) {
			return Identifier.fromNamespaceAndPath(sprite.getNamespace(), path);
		}

		return Identifier.fromNamespaceAndPath(sprite.getNamespace(), "textures/" + path);
	}

	/** Fills a newly allocated image, releasing it if any pixel cannot be produced. */
	private static NativeImage pixels(int width, int height, IntBinaryOperator pixel) {
		NativeImage result = new NativeImage(width, height, false);
		try {
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					result.setPixel(x, y, pixel.applyAsInt(x, y));
				}
			}
			return result;
		} catch (RuntimeException | Error failure) {
			result.close();
			throw failure;
		}
	}

	/**
	 * A map at the sprite's own size, which is where a pack whose maps are drawn at another
	 * resolution than its blocks is met.
	 * <p>
	 * Nearest where the target is a whole multiple of the source and a weighted average otherwise,
	 * which is the pair of rules Iris picks between at {@code pbr/loader/AtlasPBRLoader.java:137-141}.
	 * Nearest on a whole multiple loses nothing and keeps a hand drawn map's edges; a ratio that is
	 * not whole has no such answer, and point sampling one would drop rows of texels.
	 */
	private static NativeImage scale(NativeImage image, int width, int height) {
		if (image.getWidth() == width && image.getHeight() == height) {
			return image;
		}

		if (width % image.getWidth() == 0 && height % image.getHeight() == 0) {
			return pixels(width, height, (x, y) -> image.getPixel(x * image.getWidth() / width,
					y * image.getHeight() / height));
		}

		return pixels(width, height, (x, y) -> sample(image,
				(x + 0.5F) * image.getWidth() / width - 0.5F,
				(y + 0.5F) * image.getHeight() / height - 0.5F));
	}

	/** One texel of a weighted average, the four neighbours clamped to the edge of the image. */
	private static int sample(NativeImage image, float x, float y) {
		int left = Math.clamp((int) Math.floor(x), 0, image.getWidth() - 1);
		int top = Math.clamp((int) Math.floor(y), 0, image.getHeight() - 1);
		int right = Math.clamp(left + 1, 0, image.getWidth() - 1);
		int bottom = Math.clamp(top + 1, 0, image.getHeight() - 1);

		float acrossRight = Math.clamp(x - left, 0.0F, 1.0F);
		float downBottom = Math.clamp(y - top, 0.0F, 1.0F);
		float acrossLeft = 1.0F - acrossRight;
		float downTop = 1.0F - downBottom;

		int topLeft = image.getPixel(left, top);
		int topRight = image.getPixel(right, top);
		int bottomLeft = image.getPixel(left, bottom);
		int bottomRight = image.getPixel(right, bottom);

		float weightTopLeft = acrossLeft * downTop;
		float weightTopRight = acrossRight * downTop;
		float weightBottomLeft = acrossLeft * downBottom;
		float weightBottomRight = acrossRight * downBottom;

		return ARGB.color(
				channel(ARGB.alpha(topLeft), ARGB.alpha(topRight), ARGB.alpha(bottomLeft),
						ARGB.alpha(bottomRight), weightTopLeft, weightTopRight, weightBottomLeft,
						weightBottomRight),
				channel(ARGB.red(topLeft), ARGB.red(topRight), ARGB.red(bottomLeft),
						ARGB.red(bottomRight), weightTopLeft, weightTopRight, weightBottomLeft,
						weightBottomRight),
				channel(ARGB.green(topLeft), ARGB.green(topRight), ARGB.green(bottomLeft),
						ARGB.green(bottomRight), weightTopLeft, weightTopRight, weightBottomLeft,
						weightBottomRight),
				channel(ARGB.blue(topLeft), ARGB.blue(topRight), ARGB.blue(bottomLeft),
						ARGB.blue(bottomRight), weightTopLeft, weightTopRight, weightBottomLeft,
						weightBottomRight));
	}

	private static int channel(int topLeft, int topRight, int bottomLeft, int bottomRight,
			float weightTopLeft, float weightTopRight, float weightBottomLeft,
			float weightBottomRight) {
		return Math.round(topLeft * weightTopLeft + topRight * weightTopRight
				+ bottomLeft * weightBottomLeft + bottomRight * weightBottomRight);
	}

	/** The next level of the chain, on the rules the map itself carries. */
	private static NativeImage reduce(NativeImage image, PbrMap map, boolean labPbr) {
		return pixels(image.getWidth() >> 1, image.getHeight() >> 1, (x, y) -> map.blend(
				image.getPixel(x * 2, y * 2), image.getPixel(x * 2 + 1, y * 2),
				image.getPixel(x * 2, y * 2 + 1), image.getPixel(x * 2 + 1, y * 2 + 1), labPbr));
	}

	/**
	 * The sprite with its border of replicated edge texels, which is what the atlas really holds at
	 * its slot.
	 * <p>
	 * The game builds the same border by drawing each sprite over the padded rectangle with its
	 * texture coordinates clamped ({@code TextureAtlas.uploadInitialContents} through
	 * {@code TextureAtlasSprite.uploadSpriteUbo}), and this is that clamp written out. Left at the
	 * flat value instead, the border would pull a map back towards flat at the edge of every sprite
	 * wherever the sampler reaches past the texel it is centred on, which is any grazing angle with
	 * anisotropic filtering on.
	 */
	private static NativeImage pad(NativeImage image, int padding) {
		if (padding == 0) {
			return pixels(image.getWidth(), image.getHeight(), image::getPixel);
		}

		return pixels(image.getWidth() + padding * 2, image.getHeight() + padding * 2,
				(x, y) -> image.getPixel(Math.clamp(x - padding, 0, image.getWidth() - 1),
						Math.clamp(y - padding, 0, image.getHeight() - 1)));
	}

	void tick() {
		if (!this.animations.isEmpty()) {
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			this.animations.forEach(animation -> animation.tick(encoder));
		}
	}

	private record Frame(int index, int duration) {
	}

	private static final class Animation {
		final Map<Integer, Sprite> frames = new HashMap<>();
		final List<Frame> sequence;
		final boolean interpolate;
		private GpuTexture texture;
		private int position;
		private int elapsed;
		private Sprite blended;

		Animation(List<Frame> sequence, boolean interpolate) {
			this.sequence = sequence;
			this.interpolate = interpolate;
		}

		Sprite current() {
			return this.frames.get(this.sequence.get(this.position).index());
		}

		void tick(CommandEncoder encoder) {
			Frame step = this.sequence.get(this.position);
			int next = (this.position + 1) % this.sequence.size();
			Sprite from = current();
			Sprite to = this.frames.get(this.sequence.get(next).index());
			if (++this.elapsed == step.duration()) {
				this.elapsed = 0;
				this.position = next;
				if (from != to) {
					to.upload(encoder, this.texture);
				}
			} else if (this.interpolate && from != to) {
				if (this.blended == null) {
					this.blended = from.copy();
				}
				// The game's animation UBO represents the fraction in thousandths.
				int progress = (int) (1000.0F * ((float) this.elapsed / step.duration()));
				for (int i = 0; i < from.levels.length; i++) {
					NativeImage output = this.blended.levels[i];
					for (int y = 0; y < output.getHeight(); y++) {
						for (int x = 0; x < output.getWidth(); x++) {
							int a = from.levels[i].getPixel(x, y);
							int b = to.levels[i].getPixel(x, y);
							output.setPixel(x, y, ARGB.color(
									mix(ARGB.alpha(a), ARGB.alpha(b), progress),
									mix(ARGB.red(a), ARGB.red(b), progress),
									mix(ARGB.green(a), ARGB.green(b), progress),
									mix(ARGB.blue(a), ARGB.blue(b), progress)));
						}
					}
				}
				this.blended.upload(encoder, this.texture);
			}
		}

		private static int mix(int a, int b, int progress) {
			return (a * (1000 - progress) + b * progress + 500) / 1000;
		}

		void close() {
			this.frames.values().forEach(Sprite::close);
			if (this.blended != null) {
				this.blended.close();
			}
		}
	}

	private record Sprite(int x, int y, NativeImage[] levels) {
		Sprite copy() {
			Sprite result = new Sprite(this.x, this.y, new NativeImage[this.levels.length]);
			try {
				for (int i = 0; i < this.levels.length; i++) {
					NativeImage input = this.levels[i];
					result.levels[i] = new NativeImage(input.getWidth(), input.getHeight(), false);
				}
				return result;
			} catch (RuntimeException | Error failure) {
				result.close();
				throw failure;
			}
		}

		void upload(CommandEncoder encoder, GpuTexture texture) {
			for (int i = 0; i < this.levels.length; i++) {
				encoder.writeToTexture(texture, this.levels[i], i, 0, this.x >> i, this.y >> i);
			}
		}

		void close() {
			for (NativeImage level : this.levels) {
				if (level != null) {
					level.close();
				}
			}
		}
	}
}
