package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車・適応型歩行システム 足先軌道生成エンジン (FootTrajectory)
 * 通常歩行時の滑らかな弧状軌道に加え、段差・障害物検出時に
 * 足先リフト量を動的に自動調整し、上面へ安全に着地させる踏破軌道を生成
 */
public class FootTrajectory {

    public static final double DEFAULT_CLEARANCE = 0.18; // 障害物上面からの安全クリアランス (m)
    public static final double MAX_STEP_CLIMB_HEIGHT = 1.15; // 乗り越え可能な最大段差高さ (m)

    /**
     * 歩行進捗度と段差情報から、3次元の足先オフセット軌道を計算
     *
     * @param progress スイング進行度 (0.0f 〜 1.0f)
     * @param halfStroke 前後ストローク半幅 (m)
     * @param baseStepHeight 基本足上げ高さ (m, 通常0.20m)
     * @param obstacleHeight 前方に検出された段差高さ (m, なければ0.0)
     * @param lateralOffset 旋回時の横方向ストロークオフセット (m)
     * @return 車体ローカル空間における足先オフセットベクトル (X横, Y上, Z前)
     */
    public static Vec3 calculateSwingTrajectory(float progress, double halfStroke, double baseStepHeight, double obstacleHeight, double lateralOffset) {
        float p = Mth.clamp(progress, 0.0f, 1.0f);

        // 1. 前後Z軌道: コサイン補間による滑らかな加減速 (-halfStroke ➜ +halfStroke)
        double zOffset = -halfStroke * Math.cos(p * Math.PI);

        // 2. 左右X軌道 (旋回時)
        double xOffset = lateralOffset * Math.sin(p * Math.PI);

        // 3. 上下Y軌道 (リフト量自動調整)
        double yOffset;
        if (obstacleHeight > 0.05) {
            // =========================================================================
            // 障害物走破モード: 段差の角への衝突を防ぐ非対称ベルカーブ軌道
            // =========================================================================
            double clampedObsHeight = Math.min(obstacleHeight, MAX_STEP_CLIMB_HEIGHT);
            double peakHeight = clampedObsHeight + DEFAULT_CLEARANCE;

            // 前半（0.0〜0.6）で素早くピークまで上昇し、後半（0.6〜1.0）で上面に着地
            if (p < 0.6f) {
                // 上昇相: sinの0〜π/2を加速させて早めに段差上端をクリア
                float upProg = p / 0.6f;
                yOffset = Math.sin(upProg * (Math.PI * 0.5)) * peakHeight;
            } else {
                // 下降相: ピークから段差上面(clampedObsHeight)に向かって滑らかに着地
                float downProg = (p - 0.6f) / 0.4f;
                double cosDown = Math.cos(downProg * (Math.PI * 0.5)); // 1.0 ➜ 0.0
                yOffset = clampedObsHeight + (DEFAULT_CLEARANCE * cosDown);
            }
        } else {
            // =========================================================================
            // 通常歩行モード: 標準サイン波による均等な弧状リフト
            // =========================================================================
            yOffset = Math.sin(p * Math.PI) * baseStepHeight;
        }

        return new Vec3(xOffset, yOffset, zOffset);
    }
}
