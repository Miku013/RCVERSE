package com.microdrone.mod.entity.hexapod;

import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車・適応型歩行システム 支持状態解析エンジン (SupportAnalyzer)
 * 接地脚の分布、重心投影位置、支持ポリゴン（Support Polygon）の安定性を判定
 */
public class SupportAnalyzer {

    /**
     * 支持安定性の解析結果レコード
     *
     * @param isStable 重心が支持範囲内にあり安定しているか
     * @param groundedCount 接地している脚の総数
     * @param leftGrounded 左側の接地脚数
     * @param rightGrounded 右側の接地脚数
     * @param frontGrounded 前側の接地脚数
     * @param rearGrounded 後側の接地脚数
     * @param centerOfMassMargin 重心から支持多角形境界までの余裕マージン (m)
     */
    public record StabilityResult(
            boolean isStable,
            int groundedCount,
            int leftGrounded,
            int rightGrounded,
            int frontGrounded,
            int rearGrounded,
            double centerOfMassMargin
    ) {}

    /**
     * 6本の脚の接地状態から現在の支持安定性を解析
     */
    public static StabilityResult analyzeSupport(HexapodLeg[] legs) {
        if (legs == null || legs.length < 6) {
            return new StabilityResult(false, 0, 0, 0, 0, 0, 0.0);
        }

        int total = 0;
        int left = 0;
        int right = 0;
        int front = 0;
        int rear = 0;

        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;

        for (HexapodLeg leg : legs) {
            if (leg.isGrounded && leg.isReachable) {
                total++;
                LegType t = leg.getType();

                if (t.isLeftSide()) left++;
                else right++;

                if (t.getPosition() == LegType.LegPosition.FRONT) front++;
                else if (t.getPosition() == LegType.LegPosition.REAR) rear++;

                // 車体ローカル基準の足先位置
                Vec3 tip = leg.localTipPos;
                if (tip != null) {
                    minX = Math.min(minX, tip.x);
                    maxX = Math.max(maxX, tip.x);
                    minZ = Math.min(minZ, tip.z);
                    maxZ = Math.max(maxZ, tip.z);
                }
            }
        }

        // 重心(0, 0)が支持ポリゴン（X min〜max, Z min〜max）の内側にあるか判定
        boolean comInsideX = (minX < 0.0 && maxX > 0.0);
        boolean comInsideZ = (minZ < 0.0 && maxZ > 0.0);

        // 重心マージン: 境界までの最短距離
        double marginX = Math.min(Math.abs(minX), Math.abs(maxX));
        double marginZ = Math.min(Math.abs(minZ), Math.abs(maxZ));
        double margin = Math.min(marginX, marginZ);

        // 安定条件: 最低3本以上接地、左右両側および前後両側に接地が存在、重心が内側
        boolean isStable = (total >= 3) && (left >= 1 && right >= 1) && (front >= 1 || rear >= 1) && comInsideX && comInsideZ;

        return new StabilityResult(isStable, total, left, right, front, rear, isStable ? margin : -0.1);
    }
}
