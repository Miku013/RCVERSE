package com.microdrone.mod.entity.hexapod;

import net.minecraft.world.phys.Vec3;

/**
 * 足場選択システム (FootPlacementPlanner) による接地候補地点
 */
public record FootCandidate(
        Vec3 worldPos,          // 候補地点のワールド接地点
        Vec3 localOffset,       // 車体ローカル空間の相対オフセット (デバッグ描画用)
        double score,           // 評価スコア (0.0 〜 100.0)
        boolean isWalkable,     // 接地可能か
        boolean isBest,         // 最適候補に選定されたか
        String reason,          // 評価判定理由
        TerrainResult terrain   // 地形解析結果
) {
    public static final FootCandidate INVALID = new FootCandidate(
            Vec3.ZERO,
            Vec3.ZERO,
            0.0,
            false,
            false,
            "INVALID",
            TerrainResult.NONE
    );
}

