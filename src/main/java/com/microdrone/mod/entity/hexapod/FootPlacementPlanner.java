package com.microdrone.mod.entity.hexapod;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 多脚戦車・適応型歩行システム 足場選択プランナー (FootPlacementPlanner)
 * 各脚の予定着地点周辺に複数の候補地点を生成し、傾斜・高低差・障害物・IK可動域をスコアリングして
 * 最適な接地点を決定する。
 */
public class FootPlacementPlanner {

    // 候補探索パラメータ
    private static final double SEARCH_RADIUS = 0.25; // 候補地点の散布半径 (m)
    private static final double MAX_REACH_DIST = 1.15; // Hipからの最大到達可能距離 (m)
    private static final double MIN_REACH_DIST = 0.35; // Hipからの最小距離 (車体内側へのめり込み防止)

    /**
     * 指定された脚の予定着地点周囲を探索し、複数の接地候補地点を評価して最適な接地点を選定
     *
     * @param level ワールド
     * @param entity 多脚戦車エンティティ
     * @param leg 対象脚
     * @param nominalFootPos 歩行ゲイトによる予定着地点 (公称目標位置)
     * @param moveDir 進行方向ベクトル
     * @return 評価済み候補地点リスト (最高スコア順)
     */
    public static PlanResult planFootstep(Level level, Entity entity, HexapodLeg leg, Vec3 nominalFootPos, Vec3 moveDir) {
        if (level == null || leg == null || nominalFootPos == null) {
            return new PlanResult(nominalFootPos, List.of());
        }

        List<FootCandidate> candidates = new ArrayList<>();
        Vec3 hipPos = leg.worldHipPos;

        // 静止時は中央1点のみ、移動中は中央+周囲8点の9点パターンで候補探索
        boolean isEntityIdle = (entity instanceof RcHexapodEntity hexapod) && !hexapod.isMoving() && hexapod.getTestStep() == 0 && !hexapod.isIkTestMode();
        double[][] offsets = isEntityIdle ? new double[][] {
                {0.0, 0.0}              // 静止中: 足元中央のみ (周囲スキャンの点滅・チャタリングを完全防止)
        } : new double[][] {
                {0.0, 0.0},             // 0: 中央 (公称目標地点)
                {SEARCH_RADIUS, 0.0},   // 1: 前
                {-SEARCH_RADIUS, 0.0},  // 2: 後
                {0.0, SEARCH_RADIUS},   // 3: 右/外
                {0.0, -SEARCH_RADIUS},  // 4: 左/内
                {SEARCH_RADIUS * 0.7, SEARCH_RADIUS * 0.7},   // 5: 右前
                {SEARCH_RADIUS * 0.7, -SEARCH_RADIUS * 0.7},  // 6: 左前
                {-SEARCH_RADIUS * 0.7, SEARCH_RADIUS * 0.7},  // 7: 右後
                {-SEARCH_RADIUS * 0.7, -SEARCH_RADIUS * 0.7}  // 8: 左後
        };

        // 車体の向きに合わせた座標回転
        float yawRad = entity.getYRot() * (float) Math.PI / 180.0f;
        double cosYaw = Math.cos(yawRad);
        double sinYaw = Math.sin(yawRad);

        for (double[] off : offsets) {
            double localFwd = off[0];
            double localSide = off[1];

            // 車体ローカルオフセットをワールドに変換
            double wx = nominalFootPos.x + (-sinYaw * localFwd + cosYaw * localSide);
            double wz = nominalFootPos.z + (cosYaw * localFwd + sinYaw * localSide);
            Vec3 testPos = new Vec3(wx, nominalFootPos.y, wz);

            // 地形認識エンジンによる足場詳細スキャン
            TerrainResult terrain = TerrainAnalyzer.analyzeFootTerrain(level, entity, testPos, moveDir);

            Vec3 localOff = new Vec3(localSide, terrain.hitPos().y - nominalFootPos.y, localFwd);

            if (!terrain.isWalkable()) {
                candidates.add(new FootCandidate(
                        terrain.hitPos() != Vec3.ZERO ? terrain.hitPos() : testPos,
                        localOff,
                        0.0,
                        false,
                        false,
                        terrain.hitFace() != net.minecraft.core.Direction.UP ? "NOT_UP_FACE" : "VOID_OR_UNSTABLE",
                        terrain
                ));
                continue;
            }

            // スコアリング計算 (100点満点)
            double score = 100.0;
            String reason = "OPTIMAL";

            // 1. 地面の傾斜ペナルティ (平坦なほど高評価)
            // 0度: 減点なし, 30度: -30点, 45度以上: 大幅減点
            double slope = terrain.slopeAngleDeg();
            if (slope > 10.0) {
                score -= (slope - 10.0) * 1.5;
            }

            // 2. 地面の高低差ペナルティ (公称目標高さとの差分)
            double heightDiff = Math.abs(terrain.hitPos().y - nominalFootPos.y);
            score -= heightDiff * 40.0; // 0.25m差で -10点

            // 3. IK到達可能性・リーチペナルティ (Hipからの距離)
            double reachDist = hipPos.distanceTo(terrain.hitPos());
            if (reachDist > MAX_REACH_DIST) {
                score -= (reachDist - MAX_REACH_DIST) * 120.0;
                reason = "FAR_REACH";
            } else if (reachDist < MIN_REACH_DIST) {
                score -= (MIN_REACH_DIST - reachDist) * 120.0;
                reason = "TOO_CLOSE";
            }

            // 4. 前方障害物・段差ペナルティ
            if (terrain.hasObstacleAhead()) {
                score -= 35.0;
                reason = "OBSTACLE_AHEAD";
            }

            // 5. 進行方向への合致ボーナス
            if (moveDir != null && moveDir.lengthSqr() > 1e-4) {
                Vec3 offsetVec = new Vec3(wx - nominalFootPos.x, 0, wz - nominalFootPos.z);
                if (offsetVec.lengthSqr() > 1e-4) {
                    double dot = offsetVec.normalize().dot(moveDir.normalize());
                    score += dot * 8.0; // 進行方向に即した候補を優遇 (+8点)
                }
            }

            score = Math.max(0.0, Math.min(100.0, score));
            candidates.add(new FootCandidate(terrain.hitPos(), localOff, score, true, false, reason, terrain));
        }

        // 最高スコアの候補を選出
        candidates.sort(Comparator.comparingDouble(FootCandidate::score).reversed());

        Vec3 bestPos = nominalFootPos;
        if (!candidates.isEmpty()) {
            FootCandidate best = candidates.get(0);
            if (best.isWalkable() && best.score() > 20.0) {
                // 最適候補フラグを更新
                candidates.set(0, new FootCandidate(best.worldPos(), best.localOffset(), best.score(), best.isWalkable(), true, best.reason(), best.terrain()));
                bestPos = best.worldPos();
            }
        }

        return new PlanResult(bestPos, candidates);
    }

    /**
     * 足場計画結果レコード
     */
    public record PlanResult(Vec3 chosenFootPos, List<FootCandidate> candidates) {}
}
