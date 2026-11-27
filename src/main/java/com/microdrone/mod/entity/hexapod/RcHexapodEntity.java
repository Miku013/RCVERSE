package com.microdrone.mod.entity.hexapod;

import com.microdrone.mod.entity.ModEntities;
import com.microdrone.mod.entity.RcControllable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;

/**
 * 多脚戦車 (Hexapod Tank) エンティティ本体
 * 6本の独立した機械脚による物理歩行および視覚的デバッグシステムを搭載
 */
public class RcHexapodEntity extends Entity implements GeoEntity, RcControllable {

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    // デバッグ表示フラグ (クライアント同期)
    private static final EntityDataAccessor<Boolean> DATA_DEBUG_MODE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.BOOLEAN);

    // 操縦者UUID同期
    private static final EntityDataAccessor<String> DATA_PILOT_UUID =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.STRING);

    // 6本の脚インスタンス
    private final HexapodLeg[] legs = new HexapodLeg[6];

    public RcHexapodEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.blocksBuilding = true;

        // 6本の脚を初期化
        LegType[] types = LegType.values();
        for (int i = 0; i < 6; i++) {
            this.legs[i] = new HexapodLeg(types[i]);
        }
    }

    public RcHexapodEntity(Level level, double x, double y, double z) {
        this(ModEntities.RC_HEXAPOD.get(), level);
        this.setPos(x, y, z);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_DEBUG_MODE, true); // 初期状態はデバッグ表示ON（開発確認用）
        builder.define(DATA_PILOT_UUID, "");
    }

    public boolean isDebugMode() {
        return this.entityData.get(DATA_DEBUG_MODE);
    }

    public void setDebugMode(boolean debug) {
        this.entityData.set(DATA_DEBUG_MODE, debug);
    }

    public HexapodLeg[] getLegs() {
        return legs;
    }

    public HexapodLeg getLeg(LegType type) {
        return legs[type.ordinal()];
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!this.level().isClientSide() && hand == InteractionHand.MAIN_HAND) {
            if (player.isShiftKeyDown()) {
                // スニーク右クリックでデバッグ表示のON/OFF切り替え
                boolean newDebug = !isDebugMode();
                setDebugMode(newDebug);
                player.displayClientMessage(Component.literal("§6[多脚戦車] デバッグ表示: " + (newDebug ? "§a有効 (ON)" : "§7無効 (OFF)")), true);
                return InteractionResult.SUCCESS;
            }
        }
        return super.interact(player, hand);
    }

    @Override
    public void tick() {
        super.tick();

        // 簡易重力
        if (!this.isNoGravity() && !this.onGround()) {
            this.setDeltaMovement(this.getDeltaMovement().add(0, -0.04, 0));
        }
        this.move(MoverType.SELF, this.getDeltaMovement());
        this.setDeltaMovement(this.getDeltaMovement().scale(0.8));

        // 6脚の各関節位置計算とレイキャスト（常時更新）
        updateLegPhysicsAndRaycasts();
    }

    /**
     * 各脚のモデルオフセットに基づきワールド座標を計算し、地面レイキャストを実行
     */
    private void updateLegPhysicsAndRaycasts() {
        float bodyYawRad = -this.getYRot() * Mth.DEG_TO_RAD;
        double cosYaw = Math.cos(bodyYawRad);
        double sinYaw = Math.sin(bodyYawRad);

        Vec3 bodyPos = this.position();

        // Blockbenchモデルのスケール換算 (1ブロック = 16ユニット)
        final double BLOCK_SCALE = 1.0 / 16.0;

        for (HexapodLeg leg : legs) {
            LegType type = leg.getType();

            // モデル上のHipピボットローカル座標 (Blockbench基準: X, Y, Z)
            // LF: [-8, 10, 5], LM: [-8, 10, -1], LR: [-8, 10, -7]
            // RF: [8, 10, 5],  RM: [8, 10, -1],  RR: [8, 10, -7]
            double localHipX = (type.isLeftSide() ? -8.0 : 8.0) * BLOCK_SCALE;
            double localHipY = 10.0 * BLOCK_SCALE;
            double localHipZ = switch (type) {
                case LF, RF -> 5.0 * BLOCK_SCALE;
                case LM, RM -> -1.0 * BLOCK_SCALE;
                case LR, RR -> -7.0 * BLOCK_SCALE;
            };

            // ワールド座標へのYaw回転変換
            leg.worldHipPos = transformLocalToWorld(bodyPos, localHipX, localHipY, localHipZ, cosYaw, sinYaw);

            // Upperピボット (Hipから外側に2ユニット)
            double localUpperX = (type.isLeftSide() ? -10.0 : 10.0) * BLOCK_SCALE;
            leg.worldUpperPos = transformLocalToWorld(bodyPos, localUpperX, localHipY, localZByHipYaw(localHipZ, type), cosYaw, sinYaw);

            // Lowerピボット (膝: X=±14.24, Y=14.25)
            double localLowerX = (type.isLeftSide() ? -14.24 : 14.24) * BLOCK_SCALE;
            double localLowerY = 14.25 * BLOCK_SCALE;
            leg.worldLowerPos = transformLocalToWorld(bodyPos, localLowerX, localLowerY, localZByHipYaw(localHipZ, type), cosYaw, sinYaw);

            // Tipピボット (足先: X=±19.0, Y=0.0)
            double localTipX = (type.isLeftSide() ? -19.0 : 19.0) * BLOCK_SCALE;
            double localTipY = 0.0;
            leg.worldTipPos = transformLocalToWorld(bodyPos, localTipX, localTipY, localZByHipYaw(localHipZ, type), cosYaw, sinYaw);

            // レイキャスト実行 (足先X, Zの真上+1.5mから下方向3.0mへ探索)
            double castX = leg.worldTipPos.x;
            double castZ = leg.worldTipPos.z;
            double startY = leg.worldHipPos.y + 0.5;
            double castDownDist = 2.5;

            leg.raycastStart = new Vec3(castX, startY, castZ);
            leg.raycastEnd = new Vec3(castX, startY - castDownDist, castZ);

            HitResult hit = HexapodRaycast.castGround(this.level(), this, castX, startY, castZ, castDownDist);
            if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
                leg.groundHitPos = hit.getLocation();
                leg.isGrounded = true;
                leg.state = LegState.STANCE;
            } else {
                leg.groundHitPos = leg.raycastEnd;
                leg.isGrounded = false;
                leg.state = LegState.ERROR;
            }
        }
    }

    private double localZByHipYaw(double baseZ, LegType type) {
        // ハの字展開によるZオフセット (前脚は前方+Z, 後脚は後方-Z)
        return switch (type) {
            case LF, RF -> baseZ + 0.15;
            case LM, RM -> baseZ;
            case LR, RR -> baseZ - 0.15;
        };
    }

    private Vec3 transformLocalToWorld(Vec3 origin, double lx, double ly, double lz, double cosYaw, double sinYaw) {
        double wx = origin.x + (lx * cosYaw - lz * sinYaw);
        double wy = origin.y + ly;
        double wz = origin.z + (lx * sinYaw + lz * cosYaw);
        return new Vec3(wx, wy, wz);
    }

    // -------------------------------------------------------------
    // RcControllable 実装 (プロポ操縦)
    // -------------------------------------------------------------
    @Override
    public boolean isPiloted() {
        return !this.entityData.get(DATA_PILOT_UUID).isEmpty();
    }

    @Override
    public boolean isPilotedBy(ServerPlayer player) {
        return player.getUUID().toString().equals(this.entityData.get(DATA_PILOT_UUID));
    }

    @Override
    public UUID getPilotUUID() {
        String uuidStr = this.entityData.get(DATA_PILOT_UUID);
        return uuidStr.isEmpty() ? null : UUID.fromString(uuidStr);
    }

    @Override
    public boolean startPiloting(ServerPlayer player) {
        this.entityData.set(DATA_PILOT_UUID, player.getUUID().toString());
        return true;
    }

    @Override
    public void stopPiloting(ServerPlayer player) {
        this.entityData.set(DATA_PILOT_UUID, "");
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        if (compound.contains("DebugMode")) {
            setDebugMode(compound.getBoolean("DebugMode"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        compound.putBoolean("DebugMode", isDebugMode());
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }
}
