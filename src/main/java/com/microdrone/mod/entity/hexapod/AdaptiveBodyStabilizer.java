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
    public static final float BRACE_TRIGGER_ANGLE = 18.0f; // 片側乗り上げ・急傾斜での耐倒踏ん張りスタンス発動閾値 (度)
    public static final double VEHICLE_WIDTH = 1.8;       // 車体基準全幅 (m)
    public static final double VEHICLE_LENGTH = 1.4;      // 車体基準前後長 (m)
    public static final double NOMINAL_RIDE_HEIGHT = 0.625; // 基準地上高 (10/16m: 車体が地面に沈み込むのを完全防止)

    /**
     * 車体傾斜が閾値(18度)以上に達し、耐倒踏ん張りスタンスが必要か判定
     */
    public static boolean isBracingRequired(float rollDeg, float pitchDeg) {
        return Math.abs(rollDeg) >= BRACE_TRIGGER_ANGLE || Math.abs(pitchDeg) >= BRACE_TRIGGER_ANGLE;
    }

    /**
     * 安定化姿勢レコード
     * rollDeg: ロール傾斜角 (度)
     * pitchDeg: ピッチ傾斜角 (度)
     * targetCenterY: 全脚の平均接地Y座標
     * maxGroundY: 接地脚の中で最も高い接地点Y (腹下クリアランス保護用)
     * minGroundY: 接地脚の中で最も低い接地点Y
     */
    public record BodyPose(float rollDeg, float pitchDeg, double targetCenterY, double maxGroundY, double minGroundY) {}

    /**
     * 接地脚の接地点高低差から目標車体姿勢（ロール・ピッチ・基準高さ）を算出
     */
    public static BodyPose calculateAdaptivePose(HexapodLeg[] legs, Vec3 bodyPos) {
        if (legs == null || legs.length < 6 || bodyPos == null) {
            double curY = bodyPos != null ? bodyPos.y : 0.0;
            return new BodyPose(0.0f, 0.0f, curY, curY, curY);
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

        double maxGroundY = Double.NEGATIVE_INFINITY;
        double minGroundY = Double.POSITIVE_INFINITY;

        for (HexapodLeg leg : legs) {
            if (leg.isGrounded && leg.isReachable) {
                // 壁面接触脚 (isWallContact) は垂直壁面の途中のため、地面高さの平均計算から除外 (ガタつき防止)
                if (leg.terrainInfo != null && leg.terrainInfo.isWallContact()) {
                    continue;
                }

                double groundY = leg.groundHitPos.y;
                totalGroundSum += groundY;
                totalCount++;

                if (groundY > maxGroundY) maxGroundY = groundY;
                if (groundY < minGroundY) minGroundY = groundY;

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

        // 接地脚が2本未満の場合 (空中滞空状態・崖からの自由落下)
        if (totalCount < 2) {
            return new BodyPose(0.0f, 0.0f, bodyPos.y, maxGroundY, minGroundY);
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
        } else if (leftCount >= 1 && rightCount == 0) {
            // 右側が浮いている (左側だけブロックに乗っている) 場合のフェイルセーフ傾斜推定
            double avgLeft = leftGroundSum / leftCount;
            double dyRoll = (bodyPos.y - 0.5) - avgLeft; // 左が高いので負
            roll = (float) Math.toDegrees(Math.atan2(dyRoll, VEHICLE_WIDTH));
            roll = Mth.clamp(roll, -MAX_TILT_ANGLE, MAX_TILT_ANGLE);
        } else if (rightCount >= 1 && leftCount == 0) {
            // 左側が浮いている (右側だけブロックに乗っている) 場合のフェイルセーフ傾斜推定
            double avgRight = rightGroundSum / rightCount;
            double dyRoll = avgRight - (bodyPos.y - 0.5); // 右が高いので正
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
        } else if (frontCount >= 1 && rearCount == 0) {
            double avgFront = frontGroundSum / frontCount;
            double dyPitch = avgFront - (bodyPos.y - 0.5);
            pitch = (float) Math.toDegrees(Math.atan2(dyPitch, VEHICLE_LENGTH));
            pitch = Mth.clamp(pitch, -MAX_TILT_ANGLE, MAX_TILT_ANGLE);
        } else if (rearCount >= 1 && frontCount == 0) {
            double avgRear = rearGroundSum / rearCount;
            double dyPitch = (bodyPos.y - 0.5) - avgRear;
            pitch = (float) Math.toDegrees(Math.atan2(dyPitch, VEHICLE_LENGTH));
            pitch = Mth.clamp(pitch, -MAX_TILT_ANGLE, MAX_TILT_ANGLE);
        }

        // 地面の平均高さおよび最高・最低接地点 (腹下クリアランス保証用)
        return new BodyPose(roll, pitch, avgCenterY, maxGroundY, minGroundY);
    }
}
