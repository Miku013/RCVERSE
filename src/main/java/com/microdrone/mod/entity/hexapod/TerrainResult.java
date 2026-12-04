package com.microdrone.mod.entity.hexapod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 地形認識システム (TerrainAnalyzer) による足場・障害物スキャン結果
 */
public record TerrainResult(
        boolean isWalkable,         // 接地・歩行可能か
        Vec3 hitPos,                // 接地表面の正確なワールド座標 (VoxelShape考慮・法線オフセット済み)
        Direction hitFace,          // ヒットしたブロック面 (通常は UP, 側面は水平)
        Vec3 normal,                // 地表・壁面の法線ベクトル (傾斜計算用)
        double slopeAngleDeg,       // 傾斜角 (度: 0度が完全水平、90度が垂直壁)
        BlockPos blockPos,          // 接地ブロック座標
        BlockState blockState,      // 接地ブロック状態
        VoxelShape collisionShape,  // ブロックの衝突形状 (階段、ハーフ、フェンス等)
        boolean hasObstacleAhead,   // 前方に障害物・段差があるか
        double stepHeight,          // 段差の高さ (正: 上り段差, 負: 下り段差)
        Vec3 obstacleHitPos,        // 障害物にヒットした位置 (ない場合は null)
        boolean isWallContact       // 垂直壁面への突っ張り接触か
) {
    // 既存コード互換用コンストラクタ (isWallContact = false)
    public TerrainResult(boolean isWalkable, Vec3 hitPos, Direction hitFace, Vec3 normal, double slopeAngleDeg,
                         BlockPos blockPos, BlockState blockState, VoxelShape collisionShape,
                         boolean hasObstacleAhead, double stepHeight, Vec3 obstacleHitPos) {
        this(isWalkable, hitPos, hitFace, normal, slopeAngleDeg, blockPos, blockState, collisionShape, hasObstacleAhead, stepHeight, obstacleHitPos, false);
    }

    public static final TerrainResult NONE = new TerrainResult(
            false,
            Vec3.ZERO,
            Direction.UP,
            new Vec3(0, 1, 0),
            0.0,
            BlockPos.ZERO,
            null,
            null,
            false,
            0.0,
            null,
            false
    );
}
