package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 多脚ロボット：胴体専用・独自仮想当たり判定 (VirtualBodyCollider)
 * 仕様書『多脚ロボット：胴体専用・独自仮想当たり判定への切り替え実装仕様書』準拠
 * 
 * Minecraft標準の足元AABBによる物理移動衝突を排除し、
 * 中空に浮いた胴体モデルに正確に追従する衝突判定を管理・提供する。
 */
public class VirtualBodyCollider {

    // 胴体サイズ (ローカル空間: m)
    public static final double DEFAULT_BODY_WIDTH = 0.54;   // 左右幅 (X)
    public static final double DEFAULT_BODY_HEIGHT = 0.24;  // 上下高さ (Y)
    public static final double DEFAULT_BODY_LENGTH = 0.68;  // 前後長 (Z)
    public static final double DEFAULT_LOCAL_Y_CENTER = 0.32; // 足元基準の胴体中心高さ (Y)

    private final double width;
    private final double height;
    private final double length;
    private final Vec3 localCenter;

    // 現在の状態
    private Vec3 currentWorldPos = Vec3.ZERO;
    private Vec3 prevWorldPos = Vec3.ZERO;
    private float yaw = 0.0f;
    private float pitch = 0.0f;
    private float roll = 0.0f;

    // ワールド空間におけるAABB (ブロードフェーズ衝突検出用)
    private AABB worldAABB = new AABB(0, 0, 0, 0, 0, 0);

    // 移動予定情報
    private Vec3 intendedMove = Vec3.ZERO;
    private Vec3 lastCorrectedMove = Vec3.ZERO;
    private boolean isColliding = false;

    public VirtualBodyCollider() {
        this(DEFAULT_BODY_WIDTH, DEFAULT_BODY_HEIGHT, DEFAULT_BODY_LENGTH, new Vec3(0, DEFAULT_LOCAL_Y_CENTER, 0));
    }

    public VirtualBodyCollider(double width, double height, double length, Vec3 localCenter) {
        this.width = width;
        this.height = height;
        this.length = length;
        this.localCenter = localCenter;
    }

    /**
     * 機体の最新位置・姿勢（車高サスペンションオフセットを含む）に基づいて仮想コライダーを更新
     */
    public void update(RcHexapodEntity hexapod) {
        this.prevWorldPos = this.currentWorldPos;
        this.yaw = hexapod.getYRot();
        this.pitch = hexapod.bodyPitch;
        this.roll = hexapod.bodyRoll;

        // 車体位置 ＋ サスペンション動的沈み込み/持ち上がり (bodyYOffset)
        Vec3 bodyPos = hexapod.position();
        double effectiveCenterY = bodyPos.y + this.localCenter.y + hexapod.bodyYOffset;
        this.currentWorldPos = new Vec3(bodyPos.x, effectiveCenterY, bodyPos.z);

        // 機体のYaw/Pitch/Rollを考慮した外接ワールドAABBを算出
        updateWorldAABB();
    }

    /**
     * 機体の回転を考慮した外接AABBの算出
     */
    private void updateWorldAABB() {
        double halfW = this.width * 0.5;
        double halfH = this.height * 0.5;
        double halfL = this.length * 0.5;

        // Yaw回転による水平サイズの展開
        float yawRad = this.yaw * Mth.DEG_TO_RAD;
        double cosYaw = Math.abs(Math.cos(yawRad));
        double sinYaw = Math.abs(Math.sin(yawRad));

        double spanX = halfW * cosYaw + halfL * sinYaw;
        double spanZ = halfW * sinYaw + halfL * cosYaw;

        // ピッチ・ロールによる高さ・幅の微小展開
        float pitchRad = this.pitch * Mth.DEG_TO_RAD;
        double spanY = halfH + Math.abs(Math.sin(pitchRad)) * halfL * 0.5;

        this.worldAABB = new AABB(
                this.currentWorldPos.x - spanX,
                this.currentWorldPos.y - spanY,
                this.currentWorldPos.z - spanZ,
                this.currentWorldPos.x + spanX,
                this.currentWorldPos.y + spanY,
                this.currentWorldPos.z + spanZ
        );
    }

    // ゲッター群
    public double getWidth() { return width; }
    public double getHeight() { return height; }
    public double getLength() { return length; }
    public Vec3 getLocalCenter() { return localCenter; }
    public Vec3 getCurrentWorldPos() { return currentWorldPos; }
    public Vec3 getPrevWorldPos() { return prevWorldPos; }
    public AABB getWorldAABB() { return worldAABB; }
    public float getYaw() { return yaw; }
    public float getPitch() { return pitch; }
    public float getRoll() { return roll; }

    public void setIntendedMove(Vec3 move) { this.intendedMove = move; }
    public Vec3 getIntendedMove() { return intendedMove; }

    public void setLastCorrectedMove(Vec3 move) { this.lastCorrectedMove = move; }
    public Vec3 getLastCorrectedMove() { return lastCorrectedMove; }

    public void setColliding(boolean colliding) { this.isColliding = colliding; }
    public boolean isColliding() { return isColliding; }
}
