package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車のトライポッド（三脚）歩行ゲイト計算エンジン
 * 6脚を2グループ（Group A / Group B）に分割し、交互にスイング（遊脚）とスタンス（接地蹴り出し）を同期制御
 */
public class HexapodGait {

    // 歩行パラメータ (ふり幅・走破性向上チューニング)
    public static final double DEFAULT_STEP_LENGTH = 0.48; // 1歩の前後ストローク幅 (m: 0.35 -> 0.48 に拡大し、ダイナミックな踏み出しを実現)
    public static final double DEFAULT_STEP_HEIGHT = 0.26; // スイング時の足上げ高さ (m: 0.20 -> 0.26 に引き上げ、障害物・段差の跨ぎ越しを強化)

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
     * トライポッド歩行またはWAVE歩行の軌道を計算 (後方互換用: デフォルトはTRIPOD)
     */
    public static StepResult calculateFootStep(LegType type, float globalPhase, float throttle, float steering) {
        return calculateFootStep(type, globalPhase, throttle, steering, GaitMode.TRIPOD);
    }

    /**
     * 指定された歩行モード (TRIPOD / WAVE / ADAPTIVE) に応じて脚の目標オフセットを計算
     */
    public static StepResult calculateFootStep(LegType type, float globalPhase, float throttle, float steering, GaitMode mode) {
        return calculateFootStep(type, globalPhase, throttle, steering, mode, 0.0, 0.0f);
    }

    /**
     * 段差・障害物高さを考慮した足先目標オフセットを計算 (FootTrajectory連携)
     */
    public static StepResult calculateFootStep(LegType type, float globalPhase, float throttle, float steering, GaitMode mode, double obstacleHeight) {
        return calculateFootStep(type, globalPhase, throttle, steering, mode, obstacleHeight, 0.0f);
    }

    /**
     * ADAPTIVE歩行ブレンドを含む足先目標オフセットを計算 (第7段階: Gait Blending)
     */
    public static StepResult calculateFootStep(LegType type, float globalPhase, float throttle, float steering, GaitMode mode, double obstacleHeight, float adaptiveBlend) {
        if (mode == GaitMode.WAVE) {
            return calculateWaveStep(type, globalPhase, throttle, steering, obstacleHeight);
        } else if (mode == GaitMode.ADAPTIVE) {
            return calculateAdaptiveStep(type, globalPhase, throttle, steering, obstacleHeight, adaptiveBlend);
        }
        return calculateTripodStep(type, globalPhase, throttle, steering, obstacleHeight);
    }

    /**
     * ADAPTIVE MODE (自律適応歩行): TRIPODとWAVEを滑らかにブレンド補間
     * モード切り替え時の急激な脚のテレポート・ガタつきを完全排除
     */
    public static StepResult calculateAdaptiveStep(LegType type, float globalPhase, float throttle, float steering, double obstacleHeight, float blend) {
        float b = Mth.clamp(blend, 0.0f, 1.0f);
        if (b <= 0.01f) {
            return calculateTripodStep(type, globalPhase, throttle, steering, obstacleHeight);
        } else if (b >= 0.99f) {
            return calculateWaveStep(type, globalPhase, throttle, steering, obstacleHeight);
        }

        StepResult tripod = calculateTripodStep(type, globalPhase, throttle, steering, obstacleHeight);
        StepResult wave = calculateWaveStep(type, globalPhase, throttle, steering, obstacleHeight);

        Vec3 blendedOffset = tripod.localOffset().lerp(wave.localOffset(), b);
        LegState state = (b > 0.5f) ? wave.state() : tripod.state();

        return new StepResult(blendedOffset, state);
    }

    /**
     * トライポッド歩行 (3脚ずつ高速移動)
     */
    public static StepResult calculateTripodStep(LegType type, float globalPhase, float throttle, float steering) {
        return calculateTripodStep(type, globalPhase, throttle, steering, 0.0);
    }

    /**
     * トライポッド歩行 (段差適応足上げ対応)
     */
    public static StepResult calculateTripodStep(LegType type, float globalPhase, float throttle, float steering, double obstacleHeight) {
        // 静止時（入力なし）はオフセットゼロで全脚STANCE
        if (Math.abs(throttle) < 0.05f && Math.abs(steering) < 0.05f) {
            return new StepResult(Vec3.ZERO, LegState.STANCE);
        }

        // Group A と Group B で位相を半周期 (0.5) ずらす
        float legPhase = isGroupA(type) ? globalPhase : (globalPhase + 0.5f);
        legPhase = legPhase - (float) Math.floor(legPhase); // 0.0f 〜 1.0f に正規化

        // 左右の旋回を加味した前後駆動係数 (左右独立ドライブ)
        double driveDir = type.isLeftSide() ? (throttle - (steering * 0.8)) : (throttle + (steering * 0.8));
        driveDir = Mth.clamp(driveDir, -1.0, 1.0);

        double halfStroke = (DEFAULT_STEP_LENGTH * 0.5) * driveDir;

        if (legPhase < 0.5f) {
            // 1. スイング相 (SWING): FootTrajectoryにより段差に応じた弧状軌道を生成
            float swingProgress = legPhase / 0.5f;
            double lateral = Math.abs(steering) > 0.05f ? ((type.isLeftSide() ? -0.05 : 0.05) * Math.abs(steering)) : 0.0;
            Vec3 offset = FootTrajectory.calculateSwingTrajectory(swingProgress, halfStroke, DEFAULT_STEP_HEIGHT, obstacleHeight, lateral);
            return new StepResult(offset, LegState.SWING);
        } else {
            // 2. スタンス相 (STANCE)
            float stanceProgress = (legPhase - 0.5f) / 0.5f;
            float shapedProgress = applyStanceProfile(stanceProgress, throttle, steering);
            double zOffset = halfStroke * (1.0 - 2.0 * shapedProgress);
            return new StepResult(new Vec3(0, 0, zOffset), LegState.STANCE);
        }
    }

    /**
     * 各脚のWAVE MODEシーケンススロット番号を取得
     * 仕様書順序: LF (0) ➜ RM (1) ➜ LR (2) ➜ RF (3) ➜ LM (4) ➜ RR (5)
     */
    public static int getWaveSlot(LegType type) {
        return switch (type) {
            case LF -> 0;
            case RM -> 1;
            case LR -> 2;
            case RF -> 3;
            case LM -> 4;
            case RR -> 5;
        };
    }

    /**
     * 指定された位相においてWAVE MODEで現在スイング中（遊脚）の脚を取得
     */
    public static LegType getWaveSwingingLeg(float globalPhase) {
        float phase = globalPhase - (float) Math.floor(globalPhase);
        int slot = (int) (phase * 6.0f);
        slot = Mth.clamp(slot, 0, 5);
        return switch (slot) {
            case 0 -> LegType.LF;
            case 1 -> LegType.RM;
            case 2 -> LegType.LR;
            case 3 -> LegType.RF;
            case 4 -> LegType.LM;
            case 5 -> LegType.RR;
            default -> LegType.LF;
        };
    }

    /**
     * 現在のスロット内におけるスイング進行度 (0.0f 〜 1.0f) を取得
     */
    public static float getWaveSlotProgress(float globalPhase) {
        float phase = globalPhase - (float) Math.floor(globalPhase);
        return (phase * 6.0f) % 1.0f;
    }

    /**
     * WAVE MODE (逐次歩行) の軌道を計算
     * 1脚のみがスイングし、残る5脚で車体を100%支持する低速・超安定歩行
     */
    public static StepResult calculateWaveStep(LegType type, float globalPhase, float throttle, float steering) {
        return calculateWaveStep(type, globalPhase, throttle, steering, 0.0);
    }

    /**
     * WAVE MODE (段差適応足上げ対応)
     */
    public static StepResult calculateWaveStep(LegType type, float globalPhase, float throttle, float steering, double obstacleHeight) {
        if (Math.abs(throttle) < 0.05f && Math.abs(steering) < 0.05f) {
            return new StepResult(Vec3.ZERO, LegState.STANCE);
        }

        // 左右独立ドライブ係数
        double driveDir = type.isLeftSide() ? (throttle - (steering * 0.8)) : (throttle + (steering * 0.8));
        driveDir = Mth.clamp(driveDir, -1.0, 1.0);
        double halfStroke = (DEFAULT_STEP_LENGTH * 0.5) * driveDir;

        // 位相の正規化 (0.0f 〜 1.0f)
        float phase = globalPhase - (float) Math.floor(globalPhase);

        int slot = getWaveSlot(type);
        float slotDuration = 1.0f / 6.0f;
        float slotStart = slot * slotDuration;
        float slotEnd = (slot + 1) * slotDuration;

        if (phase >= slotStart && phase < slotEnd) {
            // =========================================================================
            // 1. スイング相 (SWING): FootTrajectoryにより段差に応じた弧状軌道を生成
            // =========================================================================
            float swingProgress = (phase - slotStart) / slotDuration; // 0.0f ➜ 1.0f
            double lateral = Math.abs(steering) > 0.05f ? ((type.isLeftSide() ? -0.05 : 0.05) * Math.abs(steering)) : 0.0;
            Vec3 offset = FootTrajectory.calculateSwingTrajectory(swingProgress, halfStroke, DEFAULT_STEP_HEIGHT, obstacleHeight, lateral);

            return new StepResult(offset, LegState.SWING);
        } else {
            // =========================================================================
            // 2. スタンス相 (STANCE): 他の5脚とともに接地し、車体を推進
            // =========================================================================
            // スロット以外の残り 5/6 期間における進行度 (0.0f ➜ 1.0f) を計算
            float stancePhase = (phase >= slotEnd) ? (phase - slotEnd) : (phase + (1.0f - slotEnd));
            float stanceProgress = stancePhase / (5.0f / 6.0f); // 0.0f ➜ 1.0f
            stanceProgress = Mth.clamp(stanceProgress, 0.0f, 1.0f);

            // 前方 (+halfStroke) から 後方 (-halfStroke) へストローク (旋回時は着地ホールド付きS字波形)
            float shapedProgress = applyStanceProfile(stanceProgress, throttle, steering);
            double zOffset = halfStroke * (1.0 - 2.0 * shapedProgress);

            return new StepResult(new Vec3(0, 0, zOffset), LegState.STANCE);
        }
    }

    /**
     * 旋回時のSTANCE相ストロークに、クモ特有の「着地ホールド → グイッと蹴り出し → 踏み換えホールド」の
     * 非等速S字波形を適用する (直進のみの場合は等速を完全維持)
     */
    private static float applyStanceProfile(float stanceProgress, float throttle, float steering) {
        if (Math.abs(steering) <= 0.05f) {
            return stanceProgress;
        }
        // 両端14%を着地・踏み換えホールドとし、中央72%をS字曲線で力強く蹴り出す
        final float hold = 0.14f;
        float u = Mth.clamp((stanceProgress - hold) / (1.0f - 2.0f * hold), 0.0f, 1.0f);
        float sCurve = u * u * (3.0f - 2.0f * u);

        // その場旋回ではクモの踏み換えホールドを100%適用、前進しながらの旋回では前進感を維持
        float blend = (Math.abs(throttle) <= 0.05f) ? 1.0f : 0.35f;
        return Mth.lerp(blend, stanceProgress, sCurve);
    }
}
