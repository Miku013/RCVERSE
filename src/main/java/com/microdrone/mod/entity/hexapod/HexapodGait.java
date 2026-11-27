package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車のトライポッド（三脚）歩行ゲイト計算エンジン
 * 6脚を2グループ（Group A / Group B）に分割し、交互にスイング（遊脚）とスタンス（接地蹴り出し）を同期制御
 */
public class HexapodGait {

    // 歩行パラメータ
    public static final double DEFAULT_STEP_LENGTH = 0.35; // 1歩の前後ストローク幅 (m)
    public static final double DEFAULT_STEP_HEIGHT = 0.20; // スイング時の足上げ高さ (m)

    /**
     * 脚がトライポッド歩行のグループAに属するかどうか判定
     * Group A: LF (左前), RM (右中), LR (左後)
     */
    public static boolean isGroupA(LegType type) {
        return type == LegType.LF || type == LegType.RM || type == LegType.LR;
    }

    /**
     * 各脚の歩行状態と足先オフセットの計算結果
     */
    public record StepResult(
            Vec3 localOffset,   // レスト位置を基準とした足先移動オフセット (ローカル車体座標系: X右, Y上, Z前)
            LegState state      // SWING(遊脚) または STANCE(接地)
    ) {}

    /**
     * トライポッド歩行の軌道を計算
     *
     * @param type         脚の種類
     * @param globalPhase  歩行全体の位相 (0.0f 〜 1.0f)
     * @param throttle     前進/後退入力 (-1.0 〜 +1.0)
     * @param steering     左右旋回入力 (-1.0 〜 +1.0, 負:左旋回, 正:右旋回)
     * @return 足先の目標オフセットと脚の状態
     */
    public static StepResult calculateFootStep(LegType type, float globalPhase, float throttle, float steering) {
        // 静止時（入力なし）はオフセットゼロで全脚STANCE
        if (Math.abs(throttle) < 0.05f && Math.abs(steering) < 0.05f) {
            return new StepResult(Vec3.ZERO, LegState.STANCE);
        }

        // Group A と Group B で位相を半周期 (0.5) ずらす
        float legPhase = isGroupA(type) ? globalPhase : (globalPhase + 0.5f);
        legPhase = legPhase - (float) Math.floor(legPhase); // 0.0f 〜 1.0f に正規化

        // 左右の旋回を加味した前後駆動係数 (左右独立ドライブ)
        // 左旋回 (steering > 0 / Aキー): 左側後退・右側前進
        // 右旋回 (steering < 0 / Dキー): 左側前進・右側後退
        double driveDir;
        if (type.isLeftSide()) {
            driveDir = throttle - (steering * 0.8);
        } else {
            driveDir = throttle + (steering * 0.8);
        }
        driveDir = Mth.clamp(driveDir, -1.0, 1.0);

        double halfStroke = (DEFAULT_STEP_LENGTH * 0.5) * driveDir;

        if (legPhase < 0.5f) {
            // =========================================================================
            // 1. スイング相 (SWING): 足を持ち上げて目標地点へ振り出す
            // =========================================================================
            float swingProgress = legPhase / 0.5f; // 0.0f ➜ 1.0f

            // 前後 (Z軸): 後方 (-halfStroke) から 前方 (+halfStroke) へ滑らかに移動
            // コサイン補間でスムーズな加速・減速
            double zOffset = -halfStroke * Math.cos(swingProgress * Math.PI);

            // 上下 (Y軸): 正弦波で綺麗な弧を描いてリフトアップ
            double yOffset = Math.sin(swingProgress * Math.PI) * DEFAULT_STEP_HEIGHT;

            // 旋回時における横方向 (X軸) の微小ステップ補正 (ハの字方向への自然な踏み込み)
            double xOffset = 0.0;
            if (Math.abs(steering) > 0.05f) {
                // 旋回時は外側に少し張り出して踏ん張る
                xOffset = (type.isLeftSide() ? -0.05 : 0.05) * Math.abs(steering) * Math.sin(swingProgress * Math.PI);
            }

            return new StepResult(new Vec3(xOffset, yOffset, zOffset), LegState.SWING);

        } else {
            // =========================================================================
            // 2. スタンス相 (STANCE): 地面に接地し、車体を押し進める
            // =========================================================================
            float stanceProgress = (legPhase - 0.5f) / 0.5f; // 0.0f ➜ 1.0f

            // 前後 (Z軸): 前方 (+halfStroke) から 後方 (-halfStroke) へ一定速度で戻る (等速推進)
            double zOffset = halfStroke * (1.0 - 2.0 * stanceProgress);

            // 上下 (Y軸): 接地しているためオフセットは0 (地面追従は地形接地システムが担当)
            double yOffset = 0.0;
            double xOffset = 0.0;

            return new StepResult(new Vec3(xOffset, yOffset, zOffset), LegState.STANCE);
        }
    }
}
