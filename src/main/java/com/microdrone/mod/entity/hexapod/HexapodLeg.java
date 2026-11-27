package com.microdrone.mod.entity.hexapod;

import net.minecraft.world.phys.Vec3;

/**
 * 多脚戦車の1本ごとの脚データモデル
 * 各関節の角度、ローカル/ワールド座標、接地判定、レイキャスト情報を保持
 */
public class HexapodLeg {

    private final LegType type;

    // 現在の関節角度 (度)
    public float currentHipYaw = 0.0f;
    public float currentUpperPitch = 0.0f;
    public float currentLowerPitch = 0.0f;

    // 目標関節角度 (度)
    public float targetHipYaw = 0.0f;
    public float targetUpperPitch = 0.0f;
    public float targetLowerPitch = 0.0f;

    // 動作状態
    public LegState state = LegState.SEARCHING;

    // ワールド座標 (デバッグ描画およびIK計算用)
    public Vec3 worldHipPos = Vec3.ZERO;
    public Vec3 worldUpperPos = Vec3.ZERO;
    public Vec3 worldLowerPos = Vec3.ZERO;
    public Vec3 worldTipPos = Vec3.ZERO;

    // 足先の目標ワールド座標および現在の追従ワールド座標
    public Vec3 targetTipPos = Vec3.ZERO;
    public Vec3 currentFootWorldPos = Vec3.ZERO;

    // 接地リーチ限界判定
    public boolean isReachable = true;

    // レイキャスト情報
    public Vec3 raycastStart = Vec3.ZERO;
    public Vec3 raycastEnd = Vec3.ZERO;
    public Vec3 groundHitPos = Vec3.ZERO;
    public boolean isGrounded = false;

    public HexapodLeg(LegType type) {
        this.type = type;
        this.currentHipYaw = type.getBaseSpreadAngle();
        this.targetHipYaw = type.getBaseSpreadAngle();
    }

    public LegType getType() {
        return type;
    }
}
