package com.microdrone.mod.entity.hexapod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車用 地面検出レイキャストユーティリティ
 */
public class HexapodRaycast {

    /**
     * 指定した座標から下方向へレイキャストを行い、地面の接地高さを取得
     *
     * @param level     ワールド
     * @param entity    判定から除外するエンティティ（多脚戦車自身）
     * @param checkX    探索ワールドX
     * @param startY    レイキャスト開始高さ
     * @param checkZ    探索ワールドZ
     * @param castDownDist 下方向探索距離（ブロック単位）
     * @return 接地結果（ヒットした場合のワールド交点座標、ヒットしない場合は null）
     */
    public static HitResult castGround(Level level, Entity entity, double checkX, double startY, double checkZ, double castDownDist) {
        if (level == null) return null;

        Vec3 from = new Vec3(checkX, startY, checkZ);
        Vec3 to = new Vec3(checkX, startY - castDownDist, checkZ);

        ClipContext context = new ClipContext(
                from,
                to,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                entity
        );

        BlockHitResult hit = level.clip(context);
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit;
        }

        return null;
    }

    /**
     * 接地点のブロックが歩行可能（固体かつ落下ブロック等でない）か判定
     */
    public static boolean isSolidFooting(Level level, BlockPos pos) {
        if (level == null) return false;
        var state = level.getBlockState(pos);
        return !state.isAir() && state.isSolid();
    }
}
