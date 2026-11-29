package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車・適応型歩行システム 車体姿勢安定化エンジン (AdaptiveBodyStabilizer)
 * 不整地や段差において、6脚の接地高低差から車体のロール・ピッチ傾斜角を計算し、
 * 車体本体を地形に滑らかに追従・適応させる
 */
public class AdaptiveBodyStabilizer {

    public static final float MAX_TILT_ANGLE = 55.0f;     // 最大傾斜角リミット (度: 1ブロック段差や急斜面に対応)
    public static final float BRACE_TRIGGER_ANGLE = 48.0f; // 耐倒踏ん張りスタンス発動閾値 (度)
    public static final double VEHICLE_WIDTH = 1.8;       // 車体基準全幅 (m)
    public static final double VEHICLE_LENGTH = 1.4;      // 車体基準前後長 (m)

    /**
     * 車体傾斜が50度以上の急斜面に達し、耐倒踏ん張りスタンスが必要か判定
     */
    public static boolean isBracingRequired(float rollDeg, float pitchDeg) {
        return Math.abs(rollDeg) >= BRACE_TRIGGER_ANGLE || Math.abs(pitchDeg) >= BRACE_TRIGGER_ANGLE;
    }

    /**
     * 安定化姿勢レコード
     */
    public record BodyPose(float rollDeg, float pitchDeg, double targetCenterY) {}

    /**
     * 接地脚の接地点高低差から目標車体姿勢（ロール・ピッチ・基準高さ）を算出
     */
    public static BodyPose calculateAdaptivePose(HexapodLeg[] legs, Vec3 bodyPos) {
        if (legs == null || legs.length < 6 || bodyPos == null) {
            return new BodyPose(0.0f, 0.0f, bodyPos != null ? bodyPos.y : 0.0);
        }

        double leftGroundSum = 0;
        int leftCount = 0;
        double rightGroundSum = 0;
        int rightCount = 0;

        double frontGroundSum = 0;
        int frontCount = 0;
        double rearGroundSum = 0;
        int rearCount = 0;

        double totalGroundSum = 0;
        int totalCount = 0;

        for (HexapodLeg leg : legs) {
            if (leg.isGrounded && leg.isReachable) {
                double groundY = leg.groundHitPos.y;
                totalGroundSum += groundY;
                totalCount++;

                LegType type = leg.getType();
                if (type.isLeftSide()) {
                    leftGroundSum += groundY;
                    leftCount++;
                } else {
                    rightGroundSum += groundY;
                    rightCount++;
                }

                if (type.getPosition() == LegType.LegPosition.FRONT) {
                    frontGroundSum += groundY;
                    frontCount++;
                } else if (type.getPosition() == LegType.LegPosition.REAR) {
                    rearGroundSum += groundY;
                    rearCount++;
                }
            }
        }

        // 接地脚が3本未満の場合は水平姿勢を維持
        if (totalCount < 3) {
            return new BodyPose(0.0f, 0.0f, bodyPos.y);
        }

        double avgCenterY = totalGroundSum / totalCount;

        // 1. ロール補正角 (左右の高低差)
        float roll = 0.0f;
        if (leftCount >= 1 && rightCount >= 1) {
            double avgLeft = leftGroundSum / leftCount;
            double avgRight = rightGroundSum / rightCount;
            double dyRoll = avgRight - avgLeft; // 右が高いと正
            roll = (float) Math.toDegrees(Math.atan2(dyRoll, VEHICLE_WIDTH));
            roll = Mth.clamp(roll, -MAX_TILT_ANGLE, MAX_TILT_ANGLE);
        }

        // 2. ピッチ補正角 (前後の高低差)
        float pitch = 0.0f;
        if (frontCount >= 1 && rearCount >= 1) {
            double avgFront = frontGroundSum / frontCount;
            double avgRear = rearGroundSum / rearCount;
            double dyPitch = avgFront - avgRear; // 前が高いと正
            pitch = (float) Math.toDegrees(Math.atan2(dyPitch, VEHICLE_LENGTH));
            pitch = Mth.clamp(pitch, -MAX_TILT_ANGLE, MAX_TILT_ANGLE);
        }

        return new BodyPose(roll, pitch, avgCenterY);
    }
}
