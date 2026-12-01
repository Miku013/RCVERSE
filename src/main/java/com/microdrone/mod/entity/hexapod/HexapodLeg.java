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
    public float hipYawO = 0.0f; // 描画partialTick補間用の前tick股関節角度 (車体yRotOと完全同期)
    public float currentUpperPitch = 0.0f;
    public float currentLowerPitch = 0.0f;

    // 目標関節角度 (度)
    public float targetHipYaw = 0.0f;
    public float targetUpperPitch = 0.0f;
    public float targetLowerPitch = 0.0f;

    // 3Dモデル描画用のアニメーション角度 (レイキャストと独立した位相制御用)
    public float modelHipYaw = 0.0f;
    public float modelUpperPitch = 0.0f;
    public float modelLowerPitch = 0.0f;
    public float targetModelHipYaw = 0.0f;
    public float targetModelUpperPitch = 0.0f;
    public float targetModelLowerPitch = 0.0f;

    // 実際にモデルレンダラーで取得・操作されたボーン名 (診断・検証用)
    public String appliedHipBone = "";
    public String appliedUpperBone = "";
    public String appliedLowerBone = "";

    // 動作状態
    public LegState state = LegState.SEARCHING;

    // ローカル座標 (車体原点相対・デバッグ描画用)
    public Vec3 localHipPos = Vec3.ZERO;
    public Vec3 localUpperPos = Vec3.ZERO;
    public Vec3 localLowerPos = Vec3.ZERO;
    public Vec3 localTipPos = Vec3.ZERO;

    // 脚主導移動 (Foot-driven locomotion) 用トラッキング & 真の接地拘束ピン留め
    public Vec3 prevLocalTipPos = Vec3.ZERO;
    public boolean wasGroundedStance = false;
    public float prevHipYaw = 0.0f; // 前tickの実際の股関節スイング角 (実ストローク駆動旋回用)
    public Vec3 stanceAnchorWorldPos = null; // 接地した瞬間の地面ピン留めワールド座標 (滑り完全根絶用)

    // GeckoLib 3Dモデルボーンから直接取得したリアルタイム座標 (モデル直結同期用)
    public Vec3 boneLocalHipPos = Vec3.ZERO;
    public Vec3 boneLocalUpperPos = Vec3.ZERO;
    public Vec3 boneLocalLowerPos = Vec3.ZERO;
    public Vec3 boneLocalTipPos = Vec3.ZERO;
    public Vec3 boneWorldTipPos = Vec3.ZERO;

    // ワールド座標 (レイキャストおよび物理計算用)
    public Vec3 worldHipPos = Vec3.ZERO;
    public Vec3 worldUpperPos = Vec3.ZERO;
    public Vec3 worldLowerPos = Vec3.ZERO;
    public Vec3 worldTipPos = Vec3.ZERO;

    // 足先の目標ワールド座標および現在の追従ワールド座標
    public Vec3 targetTipPos = Vec3.ZERO;
    public Vec3 currentFootWorldPos = Vec3.ZERO;

    // 接地リーチ限界判定
    public boolean isReachable = true;

    // 停止時のワールド足場ロック (Stance Foot Locking: 段差や傾斜での踏ん張りキープ)
    public Vec3 lockedStanceWorldPos = null;
    public boolean isStanceLocked = false;

    // レイキャスト情報
    public Vec3 raycastStart = Vec3.ZERO;
    public Vec3 raycastEnd = Vec3.ZERO;
    public Vec3 groundHitPos = Vec3.ZERO;
    public boolean isGrounded = false;

    // 地形認識解析結果 (TerrainAnalyzer)
    public TerrainResult terrainInfo = TerrainResult.NONE;

    // 足場選択システム (FootPlacementPlanner) による候補地点と最適接地点
    public Vec3 plannedFootPos = Vec3.ZERO;
    public java.util.List<FootCandidate> candidates = new java.util.ArrayList<>();

    public HexapodLeg(LegType type) {
        this.type = type;
        this.currentHipYaw = 0.0f; // ベース角度からのスイング差分角 (初期値 0)
        this.targetHipYaw = 0.0f;
    }

    public LegType getType() {
        return type;
    }
}
