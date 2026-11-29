package dev.vitrail.fixture;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Drive the same item-use and ranged-attack calls as RangedBowAttackGoal with repeatable timing. */
final class SkeletonBow {
	private static final AABB ROOM = new AABB(3, 279, -14, 15, 287, 7);
	private static int fullDrawFrames;
	private static boolean fired;

	private SkeletonBow() {}

	static boolean ready(Level level) {
		return level != null && level.getEntitiesOfClass(Skeleton.class, ROOM).size() == 1;
	}

	static String capture(Minecraft game, int renderId, int captured) {
		Skeleton mob = game.level.getEntitiesOfClass(Skeleton.class, ROOM).getFirst();
		int ticks = mob.getTicksUsingItem();
		int arrows = game.level.getEntitiesOfClass(Arrow.class, ROOM, arrow -> arrow.getOwner() == mob).size();
		String row = renderId + "," + BuiltInRegistries.ITEM.getKey(mob.getMainHandItem().getItem()) + ","
				+ mob.isAggressive() + "," + BuiltInRegistries.ITEM.getKey(mob.getUseItem().getItem()) + ","
				+ ticks + "," + arrows + "\n";
		if (captured == 24) {
			game.getSingleplayerServer().execute(() -> {
				var level = game.getSingleplayerServer().overworld();
				var skeleton = level.getEntitiesOfClass(Skeleton.class, ROOM).getFirst();
				skeleton.setAggressive(true);
				skeleton.startUsingItem(InteractionHand.MAIN_HAND);
			});
		}
		if (ticks >= 20 && ++fullDrawFrames >= 16 && !fired) {
			fired = true;
			game.getSingleplayerServer().execute(() -> {
				var level = game.getSingleplayerServer().overworld();
				var skeleton = level.getEntitiesOfClass(Skeleton.class, ROOM).getFirst();
				var target = level.getEntitiesOfClass(ArmorStand.class, ROOM).getFirst();
				float power = BowItem.getPowerForTime(skeleton.getTicksUsingItem());
				skeleton.stopUsingItem();
				skeleton.performRangedAttack(target, power);
				skeleton.setAggressive(false);
			});
		}
		return row;
	}
}
