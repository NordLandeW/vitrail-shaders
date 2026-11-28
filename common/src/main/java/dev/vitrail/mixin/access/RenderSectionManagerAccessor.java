package dev.vitrail.mixin.access;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.DeferredTaskList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.SectionTree;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** State replaced by Sodium's synchronous visibility traversal. */
@Mixin(value = RenderSectionManager.class, remap = false)
public interface RenderSectionManagerAccessor {

	@Accessor("renderLists")
	void vitrail$setRenderLists(SortedRenderLists lists);

	@Accessor("taskLists")
	DeferredTaskList vitrail$getTaskLists();

	@Accessor("taskLists")
	void vitrail$setTaskLists(DeferredTaskList tasks);

	@Accessor("renderTree")
	SectionTree vitrail$getRenderTree();

	@Accessor("renderTree")
	void vitrail$setRenderTree(SectionTree tree);

	@Accessor("frame")
	void vitrail$setFrame(int frame);

	@Invoker("renderOutOfGraph")
	void vitrail$walkLight(Viewport viewport, FogParameters fog);
}
