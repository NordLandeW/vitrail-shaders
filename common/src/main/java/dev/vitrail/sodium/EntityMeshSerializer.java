package dev.vitrail.sodium;

import dev.vitrail.glsl.EntityVertex;
import dev.vitrail.glsl.GlyphVertex;
import dev.vitrail.render.EntityFrame;
import dev.vitrail.render.EntityIdentifiers;
import dev.vitrail.render.EntityMesh;
import dev.vitrail.render.GamePipelines;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.caffeinemc.mods.sodium.api.vertex.serializer.VertexSerializer;
import net.caffeinemc.mods.sodium.api.vertex.serializer.VertexSerializerRegistry;

import org.lwjgl.system.MemoryUtil;

import java.util.Objects;

/**
 * What turns a cuboid Sodium wrote at the game's stride into a vertex of the mesh this engine binds,
 * identifiers included.
 * <p>
 * <strong>Every mob on screen comes through here and by no other road.</strong>
 * {@code mixin/features/render/entity/CubeMixin} cancels the game's own {@code compile} for every
 * cuboid of a {@code ModelPart} and writes it with {@code EntityRenderer.renderCuboid}, at
 * {@code EntityVertex.STRIDE} and into a buffer of its own, then hands the run over with
 * {@code VertexBufferWriter.push}. That push reserves room at the BUILDER's stride and copies the run
 * over raw whenever the two formats are the same object, and calls {@code copySlow} otherwise, which
 * asks {@code VertexSerializerRegistry} for the pair. A format apart is what makes that test fail;
 * this is what answers the question it then asks.
 * <p>
 * <strong>And it has to write the three appended elements itself, which is not a detail of this
 * class but the second half of why the mesh cannot simply be widened.</strong> Sodium never calls
 * {@code beginVertex} on that road, so {@code BufferBuilderMixin} never runs for a cuboid: without
 * this, no mob would carry an identifier, a sprite middle or a tangent whatever the stride agreed
 * on. Iris carries the same three in the same place
 * ({@code vertices/sodium/ModelToEntityVertexSerializer.java:66-83}).
 * <p>
 * <strong>Registering is not optional either.</strong> Left with no pair, the registry GENERATES a
 * serializer that copies the elements the two formats share
 * ({@code VertexSerializerRegistryImpl.createSerializer}), which is the six of them: the twenty bytes
 * after those would keep whatever the arena last held, and a pack would read one mob's identifier off
 * another's leavings and light it through a tangent that was never written.
 * <p>
 * The identifiers come from {@link EntityIdentifiers}, taken once for the whole run rather than per
 * vertex. That is right for the same reason Iris takes them once per run: a push is one submission's
 * geometry, so all of it was built while one entity was in hand.
 */
public final class EntityMeshSerializer implements VertexSerializer {

	private final int sourceStride;
	private final int targetStride;
	private final int identifiers;
	private final int midTexCoord;
	private final int tangentOffset;
	private final int position;
	private final int texCoord;
	private final int normalOffset;
	private final boolean glyph;

	private EntityMeshSerializer(VertexFormat source, VertexFormat target) {
		this.sourceStride = source.getVertexSize();
		this.targetStride = target.getVertexSize();
		this.identifiers = offset(target, EntityVertex.IDENTIFIERS);
		this.midTexCoord = offset(target, EntityVertex.MID_TEX_COORD);
		this.tangentOffset = offset(target, EntityVertex.TANGENT);
		this.position = offset(source, "Position");
		this.texCoord = offset(source, "UV0");
		this.glyph = target.contains(GlyphVertex.NORMAL);
		this.normalOffset = this.glyph ? offset(target, GlyphVertex.NORMAL) : offset(source, "Normal");
	}

	private static int offset(VertexFormat format, String element) {
		return Objects.requireNonNull(format.getElement(element), element).offset();
	}

	/**
	 * Names the pair to Sodium, once, and never again: the registry keys its cache on the two formats
	 * and both are built once for the run.
	 * <p>
	 * Called where the loader has a game to look at and Sodium is already up, which is the same place
	 * the pack is first read. Nothing here depends on a pack being loaded: the pair is a fact about
	 * two formats, and the answer to whether the mesh carries anything is
	 * {@code EntityMesh.carrying}'s alone.
	 */
	public static void register() {
		register(DefaultVertexFormat.ENTITY, EntityMesh.format());
		register(DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR, EntityMesh.glyphFormat());
		VertexFormat special = GamePipelines.specialFoilFormat();
		if (special != null) {
			register(special, EntityMesh.specialFoilFormat());
		}
	}

	private static void register(VertexFormat source, VertexFormat target) {
		VertexSerializerRegistry.instance().registerSerializer(source, target,
				new EntityMeshSerializer(source, target));
	}

	/**
	 * A run of Sodium's vertices into a run of this engine's, quad by quad.
	 * <p>
	 * <strong>Quad by quad because two of the three elements belong to the polygon</strong>, and this
	 * is the road where the four corners are simply four strides apart: Sodium wrote them into one
	 * arena and handed the whole run over at once. Iris walks it the same way,
	 * {@code vertices/sodium/ModelToEntityVertexSerializer.serialize}.
	 * <p>
	 * <strong>The normal is left exactly as Sodium wrote it</strong>, which is also Iris's answer on
	 * this road and not on the other: {@code EntityRenderer.renderCuboid} writes a face's own normal
	 * onto all four of its corners already, so there is nothing a quad could be asked that its
	 * corners do not agree on. The {@code BufferBuilder} road has no such promise and works one out.
	 * <p>
	 * A run that is not a whole number of quads keeps the stand-in on whatever is left over, rather
	 * than being dropped: Iris's loop copies {@code vertexCount >> 2} quads and never touches the
	 * remainder at all, which would leave those vertices at whatever the arena last held. It is the
	 * same stand-in {@code BufferBuilderMixin} writes for the same reason, nought for the sprite
	 * middle and {@code EntityFrame.FLAT} for the tangent, which are the two values
	 * {@code VertexPrologue} hands a mesh carrying neither. Nothing of the game writes a partial quad
	 * down this road, so it is a guard and not a case.
	 */
	@Override
	public void serialize(long written, long carried, int vertices) {
		short entity = (short) EntityIdentifiers.entity();
		short blockEntity = (short) EntityIdentifiers.blockEntity();
		short item = (short) EntityIdentifiers.item();

		int quads = vertices >> 2;
		long from = written;
		long into = carried;
		for (int quad = 0; quad < quads; quad++) {
			long second = from + this.sourceStride;
			long third = second + this.sourceStride;
			long fourth = third + this.sourceStride;

			int normal = this.glyph ? glyphNormal(from, second, third, fourth)
					: MemoryUtil.memGetInt(from + this.normalOffset);
			float midU = (MemoryUtil.memGetFloat(from + this.texCoord)
					+ MemoryUtil.memGetFloat(second + this.texCoord)
					+ MemoryUtil.memGetFloat(third + this.texCoord)
					+ MemoryUtil.memGetFloat(fourth + this.texCoord)) * 0.25F;
			float midV = (MemoryUtil.memGetFloat(from + this.texCoord + 4L)
					+ MemoryUtil.memGetFloat(second + this.texCoord + 4L)
					+ MemoryUtil.memGetFloat(third + this.texCoord + 4L)
					+ MemoryUtil.memGetFloat(fourth + this.texCoord + 4L)) * 0.25F;
			int tangent = EntityFrame.tangent(EntityFrame.unpack(normal, 0),
					EntityFrame.unpack(normal, 1), EntityFrame.unpack(normal, 2), false,
					MemoryUtil.memGetFloat(from + this.position),
					MemoryUtil.memGetFloat(from + this.position + 4L),
					MemoryUtil.memGetFloat(from + this.position + 8L),
					MemoryUtil.memGetFloat(from + this.texCoord),
					MemoryUtil.memGetFloat(from + this.texCoord + 4L),
					MemoryUtil.memGetFloat(second + this.position),
					MemoryUtil.memGetFloat(second + this.position + 4L),
					MemoryUtil.memGetFloat(second + this.position + 8L),
					MemoryUtil.memGetFloat(second + this.texCoord),
					MemoryUtil.memGetFloat(second + this.texCoord + 4L),
					MemoryUtil.memGetFloat(third + this.position),
					MemoryUtil.memGetFloat(third + this.position + 4L),
					MemoryUtil.memGetFloat(third + this.position + 8L),
					MemoryUtil.memGetFloat(third + this.texCoord),
					MemoryUtil.memGetFloat(third + this.texCoord + 4L));

			for (int corner = 0; corner < 4; corner++) {
				copy(from, into, entity, blockEntity, item);
				if (this.glyph) {
					MemoryUtil.memPutInt(into + this.normalOffset, normal);
				}
				MemoryUtil.memPutFloat(into + this.midTexCoord, midU);
				MemoryUtil.memPutFloat(into + this.midTexCoord + 4L, midV);
				MemoryUtil.memPutInt(into + this.tangentOffset, tangent);
				from += this.sourceStride;
				into += this.targetStride;
			}
		}

		for (int vertex = quads << 2; vertex < vertices; vertex++) {
			copy(from, into, entity, blockEntity, item);
			if (this.glyph) {
				MemoryUtil.memPutInt(into + this.normalOffset, EntityFrame.GLYPH_NORMAL);
			}
			MemoryUtil.memPutFloat(into + this.midTexCoord, 0.0F);
			MemoryUtil.memPutFloat(into + this.midTexCoord + 4L, 0.0F);
			MemoryUtil.memPutInt(into + this.tangentOffset, EntityFrame.FLAT);
			from += this.sourceStride;
			into += this.targetStride;
		}
	}

	private int glyphNormal(long first, long second, long third, long fourth) {
		long a = first + this.position;
		long b = second + this.position;
		long c = third + this.position;
		long d = fourth + this.position;
		float[] face = new float[3];
		return EntityFrame.faceNormal(face,
				MemoryUtil.memGetFloat(a), MemoryUtil.memGetFloat(a + 4), MemoryUtil.memGetFloat(a + 8),
				MemoryUtil.memGetFloat(b), MemoryUtil.memGetFloat(b + 4), MemoryUtil.memGetFloat(b + 8),
				MemoryUtil.memGetFloat(c), MemoryUtil.memGetFloat(c + 4), MemoryUtil.memGetFloat(c + 8),
				MemoryUtil.memGetFloat(d), MemoryUtil.memGetFloat(d + 4), MemoryUtil.memGetFloat(d + 8))
				? EntityFrame.pack(face[0], face[1], face[2], 0.0F) : EntityFrame.GLYPH_NORMAL;
	}

	/**
	 * One vertex of Sodium's over one of this engine's, with the identifiers written after it.
	 * <p>
	 * Four shorts and not one long, for the reason {@code BufferBuilderMixin} writes four:
	 * {@code MemoryUtil} writes in the machine's own order, so a short at a time lands each lane
	 * where the format put it whichever way round the machine is. The fourth lane is a lane of the
	 * element like the other three and is written at nought rather than left.
	 */
	private void copy(long from, long into, short entity, short blockEntity, short item) {
		MemoryUtil.memCopy(from, into, this.sourceStride);
		MemoryUtil.memPutShort(into + this.identifiers, entity);
		MemoryUtil.memPutShort(into + this.identifiers + 2L, blockEntity);
		MemoryUtil.memPutShort(into + this.identifiers + 4L, item);
		MemoryUtil.memPutShort(into + this.identifiers + 6L, (short) 0);
	}
}
