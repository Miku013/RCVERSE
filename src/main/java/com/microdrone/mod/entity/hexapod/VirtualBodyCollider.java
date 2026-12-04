package com.microdrone.mod.entity.hexapod;

import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 多脚ロボット：胴体・兵装 部位別仮想当たり判定 (VirtualBodyCollider)
 * 仕様書『多脚ロボット：胴体専用・独自仮想当たり判定への切り替え実装仕様書』準拠
 *
 * .geo.json (リソースパック対応) から自動解析された body および weapon_* 部位サイズに
 * リアルタイム追従し、Minecraft標準の足元AABB衝突をバイパスしてブロック衝突・壁ずりを制御する。
 * 将来の兵装破壊ギミック時は setPartEnabled("weapon_xxx", false) で部位単位の無効化が可能。
 */
public class VirtualBodyCollider {

    /**
     * 1部位分のランタイム仮想コライダー（胴体または独立兵装）
     */
    public static class ColliderPart {
        private final HexapodModelBoundsLoader.PartBounds bounds;
        private boolean enabled = true;
        private boolean colliding = false;
        private Vec3 worldCenter = Vec3.ZERO;
        private AABB worldAABB = new AABB(0, 0, 0, 0, 0, 0);

        public ColliderPart(HexapodModelBoundsLoader.PartBounds bounds) {
            this.bounds = bounds;
        }

        public String getPartName() { return bounds.partName(); }
        public boolean isWeapon() { return bounds.isWeapon(); }
        public double getWidth() { return bounds.width(); }
        public double getHeight() { return bounds.height(); }
        public double getLength() { return bounds.length(); }
        public Vec3 getLocalCenter() { return bounds.localCenter(); }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isColliding() { return colliding; }
        public void setColliding(boolean colliding) { this.colliding = colliding; }
        public Vec3 getWorldCenter() { return worldCenter; }
        public AABB getWorldAABB() { return worldAABB; }
    }

    private final List<ColliderPart> parts = new ArrayList<>();
    private final Map<String, Boolean> disabledParts = new HashMap<>();
    private long loadedBoundsVersion = -1L;

    // 現在の状態 (後方互換用: メインbody基準)
    private Vec3 currentWorldPos = Vec3.ZERO;
    private Vec3 prevWorldPos = Vec3.ZERO;
    private float yaw = 0.0f;
    private float pitch = 0.0f;
    private float roll = 0.0f;
    private double entityFootY = 0.0;

    // 全有効部位を包む統合ワールドAABB
    private AABB worldAABB = new AABB(0, 0, 0, 0, 0, 0);

    // 移動予定情報
    private Vec3 intendedMove = Vec3.ZERO;
    private Vec3 lastCorrectedMove = Vec3.ZERO;
    private boolean isColliding = false;

    public VirtualBodyCollider() {
        syncFromModelBounds();
    }

    /**
     * HexapodModelBoundsLoader の最新解析結果と同期 (リソースパック変更・F3+Tリロードに自動追従)
     */
    private void syncFromModelBounds() {
        long currentVersion = HexapodModelBoundsLoader.getVersion();
        if (this.loadedBoundsVersion == currentVersion && !this.parts.isEmpty()) {
            return;
        }
        List<HexapodModelBoundsLoader.PartBounds> latest = HexapodModelBoundsLoader.getParts();
        this.parts.clear();
        for (HexapodModelBoundsLoader.PartBounds pb : latest) {
            ColliderPart part = new ColliderPart(pb);
            if (Boolean.FALSE.equals(this.disabledParts.get(pb.partName()))) {
                part.setEnabled(false);
            }
            this.parts.add(part);
        }
        this.loadedBoundsVersion = HexapodModelBoundsLoader.getVersion();
    }

    /**
     * 将来の兵装破壊ギミック用: 指定部位の当たり判定を個別に有効/無効化
     */
    public void setPartEnabled(String partName, boolean enabled) {
        if (enabled) {
            this.disabledParts.remove(partName);
        } else {
            this.disabledParts.put(partName, Boolean.FALSE);
        }
        for (ColliderPart part : this.parts) {
            if (part.getPartName().equalsIgnoreCase(partName)) {
                part.setEnabled(enabled);
            }
        }
    }

    /**
     * 機体の最新位置・姿勢（車高サスペンションオフセットを含む）に基づいて全部位の仮想コライダーを更新
     */
    public void update(RcHexapodEntity hexapod) {
        syncFromModelBounds();

        this.prevWorldPos = this.currentWorldPos;
        this.yaw = hexapod.getYRot();
        this.pitch = hexapod.bodyPitch;
        this.roll = hexapod.bodyRoll;

        Vec3 bodyPos = hexapod.position();
        this.entityFootY = bodyPos.y;

        // モデル描画と100%同一の回転行列 (180度正面合わせ) で各部位のローカル中心をワールド空間へ変換
        Matrix4f rotMat = new Matrix4f().rotate(Axis.YP.rotationDegrees(180.0F - this.yaw));

        float yawRad = this.yaw * Mth.DEG_TO_RAD;
        double cosYaw = Math.abs(Math.cos(yawRad));
        double sinYaw = Math.abs(Math.sin(yawRad));
        float pitchRad = this.pitch * Mth.DEG_TO_RAD;
        float rollRad = this.roll * Mth.DEG_TO_RAD;

        AABB unionBox = null;
        Vector3f localVec = new Vector3f();

        for (ColliderPart part : this.parts) {
            Vec3 lc = part.getLocalCenter();
            localVec.set((float) lc.x, (float) (lc.y + hexapod.bodyYOffset), (float) lc.z);
            rotMat.transformPosition(localVec);

            Vec3 wCenter = new Vec3(bodyPos.x + localVec.x, bodyPos.y + localVec.y, bodyPos.z + localVec.z);
            part.worldCenter = wCenter;

            double halfW = part.getWidth() * 0.5;
            double halfH = part.getHeight() * 0.5;
            double halfL = part.getLength() * 0.5;

            double spanX = halfW * cosYaw + halfL * sinYaw;
            double spanZ = halfW * sinYaw + halfL * cosYaw;
            double spanY = halfH + Math.abs(Math.sin(pitchRad)) * halfL * 0.35 + Math.abs(Math.sin(rollRad)) * halfW * 0.35;

            part.worldAABB = new AABB(
                    wCenter.x - spanX, wCenter.y - spanY, wCenter.z - spanZ,
                    wCenter.x + spanX, wCenter.y + spanY, wCenter.z + spanZ
            );

            if (!part.isWeapon()) {
                this.currentWorldPos = wCenter;
            }
            if (part.isEnabled()) {
                unionBox = (unionBox == null) ? part.worldAABB : unionBox.minmax(part.worldAABB);
            }
        }

        if (unionBox != null) {
            this.worldAABB = unionBox;
        }
    }

    /**
     * 【仕様書 第4項・第5項 準拠】
     * 全有効部位の仮想コライダーと周囲ブロックのVoxelShape衝突を検査し、
     * 安全に進める確定移動量 (壁ずり・スライド移動) を算出。
     * 高速自由落下時は足元基準の床ストッパーも併用し、脚の地面めり込みを防止する。
     */
    public Vec3 collideAndSlide(Level level, Entity entity, Vec3 movement) {
        if (movement.lengthSqr() < 1e-6) {
            this.isColliding = false;
            for (ColliderPart part : this.parts) part.setColliding(false);
            this.intendedMove = Vec3.ZERO;
            this.lastCorrectedMove = Vec3.ZERO;
            return movement;
        }

        this.intendedMove = movement;

        // 有効な部位ボックス一覧を取得
        List<ColliderPart> activeParts = new ArrayList<>();
        for (ColliderPart part : this.parts) {
            part.setColliding(false);
            if (part.isEnabled()) {
                activeParts.add(part);
            }
        }
        if (activeParts.isEmpty()) {
            this.isColliding = false;
            this.lastCorrectedMove = movement;
            return movement;
        }

        // 自由落下時の足元床ストッパー用ボックス (保護対策 #2: 実寸body底面が+0.62mと高いため、
        // 高速落下時に脚が地面へ62cmめり込んで腹打ちするのを防ぐ)
        AABB footFloorBox = null;
        if (movement.y < -0.02) {
            footFloorBox = new AABB(
                    entity.getX() - 0.30, this.entityFootY, entity.getZ() - 0.30,
                    entity.getX() + 0.30, this.entityFootY + 0.15, entity.getZ() + 0.30
            );
        }

        // スイープ範囲のAABB
        AABB searchBase = (footFloorBox != null) ? this.worldAABB.minmax(footFloorBox) : this.worldAABB;
        AABB sweptBox = searchBase.expandTowards(movement.x, movement.y, movement.z).inflate(0.08);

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

        // 1. Y軸のスイープ衝突検査 (天井・床面 + 落下時の足元床ストッパー)
        if (Math.abs(dy) > 1e-5) {
            for (ColliderPart part : activeParts) {
                AABB box = part.worldAABB;
                double partDy = dy;
                for (AABB blockBox : collisionBoxes) {
                    if (box.maxX > blockBox.minX && box.minX < blockBox.maxX &&
                        box.maxZ > blockBox.minZ && box.minZ < blockBox.maxZ) {
                        if (partDy > 0 && box.maxY <= blockBox.minY) {
                            double dist = blockBox.minY - box.maxY;
                            if (dist < partDy) partDy = dist;
                        } else if (partDy < 0 && box.minY >= blockBox.maxY) {
                            double dist = blockBox.maxY - box.minY;
                            if (dist > partDy) partDy = dist;
                        }
                    }
                }
                if (Math.abs(partDy - dy) > 1e-4) {
                    part.setColliding(true);
                    dy = partDy;
                }
            }

            // 落下中の足元床ストッパー判定 (地面に足がついた位置でめり込み停止)
            if (footFloorBox != null && dy < 0) {
                for (AABB blockBox : collisionBoxes) {
                    if (footFloorBox.maxX > blockBox.minX && footFloorBox.minX < blockBox.maxX &&
                        footFloorBox.maxZ > blockBox.minZ && footFloorBox.minZ < blockBox.maxZ) {
                        if (footFloorBox.minY >= blockBox.maxY - 0.05) {
                            double dist = blockBox.maxY - footFloorBox.minY;
                            if (dist > dy) dy = Math.min(0.0, dist);
                        }
                    }
                }
            }
        }

        // 2. X軸のスイープ衝突検査 (左右壁面: 壁に当たってもZ方向はそのまま進む壁ずりスライド)
        if (Math.abs(dx) > 1e-5) {
            for (ColliderPart part : activeParts) {
                AABB box = part.worldAABB.move(0, dy, 0);
                double partDx = dx;
                for (AABB blockBox : collisionBoxes) {
                    if (box.maxY > blockBox.minY && box.minY < blockBox.maxY &&
                        box.maxZ > blockBox.minZ && box.minZ < blockBox.maxZ) {
                        if (partDx > 0 && box.maxX <= blockBox.minX) {
                            double dist = blockBox.minX - box.maxX;
                            if (dist < partDx) partDx = dist;
                        } else if (partDx < 0 && box.minX >= blockBox.maxX) {
                            double dist = blockBox.maxX - box.minX;
                            if (dist > partDx) partDx = dist;
                        }
                    }
                }
                if (Math.abs(partDx - dx) > 1e-4) {
                    part.setColliding(true);
                    dx = partDx;
                }
            }
        }

        // 3. Z軸のスイープ衝突検査 (前後壁面: 壁に当たってもX方向はそのまま進む壁ずりスライド)
        if (Math.abs(dz) > 1e-5) {
            for (ColliderPart part : activeParts) {
                AABB box = part.worldAABB.move(dx, dy, 0);
                double partDz = dz;
                for (AABB blockBox : collisionBoxes) {
                    if (box.maxX > blockBox.minX && box.minX < blockBox.maxX &&
                        box.maxY > blockBox.minY && box.minY < blockBox.maxY) {
                        if (partDz > 0 && box.maxZ <= blockBox.minZ) {
                            double dist = blockBox.minZ - box.maxZ;
                            if (dist < partDz) partDz = dist;
                        } else if (partDz < 0 && box.minZ >= blockBox.maxZ) {
                            double dist = blockBox.maxZ - box.minZ;
                            if (dist > partDz) partDz = dist;
                        }
                    }
                }
                if (Math.abs(partDz - dz) > 1e-4) {
                    part.setColliding(true);
                    dz = partDz;
                }
            }
        }

        boolean collidedX = Math.abs(dx - movement.x) > 1e-4;
        boolean collidedY = Math.abs(dy - movement.y) > 1e-4;
        boolean collidedZ = Math.abs(dz - movement.z) > 1e-4;
        this.isColliding = collidedX || collidedY || collidedZ;

        Vec3 corrected = new Vec3(dx, dy, dz);
        this.lastCorrectedMove = corrected;
        return corrected;
    }

    // ゲッター群
    public List<ColliderPart> getParts() { return Collections.unmodifiableList(parts); }

    private ColliderPart getMainBodyPart() {
        for (ColliderPart p : parts) {
            if (!p.isWeapon()) return p;
        }
        return parts.isEmpty() ? null : parts.get(0);
    }

    public double getWidth() { ColliderPart b = getMainBodyPart(); return b != null ? b.getWidth() : 1.00; }
    public double getHeight() { ColliderPart b = getMainBodyPart(); return b != null ? b.getHeight() : 0.1375; }
    public double getLength() { ColliderPart b = getMainBodyPart(); return b != null ? b.getLength() : 1.125; }
    public Vec3 getLocalCenter() { ColliderPart b = getMainBodyPart(); return b != null ? b.getLocalCenter() : new Vec3(0, 0.6875, -0.0625); }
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
