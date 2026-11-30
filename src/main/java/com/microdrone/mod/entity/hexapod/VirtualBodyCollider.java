package com.microdrone.mod.entity.hexapod;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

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

    /**
     * 【仕様書 第4項・第5項 準拠】
     * 胴体仮想コライダーと周囲ブロックのVoxelShape衝突を検査し、
     * 安全に進める確定移動量 (壁ずり・スライド移動) を算出
     * 
     * @param level ワールド
     * @param entity ヘキサポッドエンティティ
     * @param movement 移動予定ベクトル (脚主導推進ベクトル)
     * @return 衝突補正後の確定移動量ベクトル
     */
    public Vec3 collideAndSlide(Level level, Entity entity, Vec3 movement) {
        if (movement.lengthSqr() < 1e-6) {
            this.isColliding = false;
            this.intendedMove = Vec3.ZERO;
            this.lastCorrectedMove = Vec3.ZERO;
            return movement;
        }

        this.intendedMove = movement;

        // スイープ範囲のAABB
        AABB box = this.worldAABB;
        AABB sweptBox = box.expandTowards(movement.x, movement.y, movement.z).inflate(0.08);

        // 周囲のブロックの衝突形状 (VoxelShape) を収集 (ハーフブロック・階段等も100%取得)
        Iterable<VoxelShape> blockCollisions = level.getBlockCollisions(entity, sweptBox);
        List<AABB> collisionBoxes = new ArrayList<>();
        for (VoxelShape shape : blockCollisions) {
            if (!shape.isEmpty()) {
                collisionBoxes.addAll(shape.toAabbs());
            }
        }

        if (collisionBoxes.isEmpty()) {
            this.isColliding = false;
            this.lastCorrectedMove = movement;
            return movement;
        }

        double dx = movement.x;
        double dy = movement.y;
        double dz = movement.z;

        // 1. Y軸のスイープ衝突検査 (天井・床面)
        if (Math.abs(dy) > 1e-5) {
            for (AABB blockBox : collisionBoxes) {
                if (box.maxX > blockBox.minX && box.minX < blockBox.maxX &&
                    box.maxZ > blockBox.minZ && box.minZ < blockBox.maxZ) {
                    if (dy > 0 && box.maxY <= blockBox.minY) {
                        double dist = blockBox.minY - box.maxY;
                        if (dist < dy) dy = dist;
                    } else if (dy < 0 && box.minY >= blockBox.maxY) {
                        double dist = blockBox.maxY - box.minY;
                        if (dist > dy) dy = dist;
                    }
                }
            }
        }
        box = box.move(0, dy, 0);

        // 2. X軸のスイープ衝突検査 (左右壁面: 壁に当たってもZ方向はそのまま進む壁ずりスライド)
        if (Math.abs(dx) > 1e-5) {
            for (AABB blockBox : collisionBoxes) {
                if (box.maxY > blockBox.minY && box.minY < blockBox.maxY &&
                    box.maxZ > blockBox.minZ && box.minZ < blockBox.maxZ) {
                    if (dx > 0 && box.maxX <= blockBox.minX) {
                        double dist = blockBox.minX - box.maxX;
                        if (dist < dx) dx = dist;
                    } else if (dx < 0 && box.minX >= blockBox.maxX) {
                        double dist = blockBox.maxX - box.minX;
                        if (dist > dx) dx = dist;
                    }
                }
            }
        }
        box = box.move(dx, 0, 0);

        // 3. Z軸のスイープ衝突検査 (前後壁面: 壁に当たってもX方向はそのまま進む壁ずりスライド)
        if (Math.abs(dz) > 1e-5) {
            for (AABB blockBox : collisionBoxes) {
                if (box.maxX > blockBox.minX && box.minX < blockBox.maxX &&
                    box.maxY > blockBox.minY && box.minY < blockBox.maxY) {
                    if (dz > 0 && box.maxZ <= blockBox.minZ) {
                        double dist = blockBox.minZ - box.maxZ;
                        if (dist < dz) dz = dist;
                    } else if (dz < 0 && box.minZ >= blockBox.maxZ) {
                        double dist = blockBox.maxZ - box.minZ;
                        if (dist > dz) dz = dist;
                    }
                }
            }
        }

        // 衝突が発生したか（予定移動量から削られたか）
        boolean collidedX = Math.abs(dx - movement.x) > 1e-4;
        boolean collidedY = Math.abs(dy - movement.y) > 1e-4;
        boolean collidedZ = Math.abs(dz - movement.z) > 1e-4;
        this.isColliding = collidedX || collidedY || collidedZ;

        Vec3 corrected = new Vec3(dx, dy, dz);
        this.lastCorrectedMove = corrected;
        return corrected;
    }
}
