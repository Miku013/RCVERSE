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

    // 単脚IKテストモードフラグ (クライアント同期)
    private static final EntityDataAccessor<Boolean> DATA_IK_TEST_MODE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.BOOLEAN);

    // 地形適応接地モードフラグ (車体上下動テスト用)
    private static final EntityDataAccessor<Boolean> DATA_TERRAIN_ADAPT_MODE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.BOOLEAN);

    // 操縦者UUID同期
    private static final EntityDataAccessor<String> DATA_PILOT_UUID =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.STRING);

    // プロポ操縦入力および歩行位相 (クライアント同期)
    private static final EntityDataAccessor<Float> DATA_INPUT_FORWARD =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_INPUT_STEER =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_WALK_PHASE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);

    // プロポ入力値 (-1.0 〜 +1.0)
    public float inputForward = 0.0f;
    public float inputSteer = 0.0f;
    public float walkPhase = 0.0f;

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

    @Override
    public float maxUpStep() {
        return 1.0f; // 多脚歩行による1ブロック段差の踏破
    }

    public RcHexapodEntity(Level level, double x, double y, double z) {
        this(ModEntities.RC_HEXAPOD.get(), level);
        this.setPos(x, y, z);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_DEBUG_MODE, true); // 初期状態はデバッグ表示ON（開発確認用）
        builder.define(DATA_IK_TEST_MODE, false);
        builder.define(DATA_TERRAIN_ADAPT_MODE, false);
        builder.define(DATA_PILOT_UUID, "");
        builder.define(DATA_INPUT_FORWARD, 0.0f);
        builder.define(DATA_INPUT_STEER, 0.0f);
        builder.define(DATA_WALK_PHASE, 0.0f);
    }

    public boolean isDebugMode() {
        return this.entityData.get(DATA_DEBUG_MODE);
    }

    public void setDebugMode(boolean debug) {
        this.entityData.set(DATA_DEBUG_MODE, debug);
    }

    public boolean isIkTestMode() {
        return this.entityData.get(DATA_IK_TEST_MODE);
    }

    public void setIkTestMode(boolean test) {
        this.entityData.set(DATA_IK_TEST_MODE, test);
    }

    public boolean isTerrainAdaptMode() {
        return this.entityData.get(DATA_TERRAIN_ADAPT_MODE);
    }

    public void setTerrainAdaptMode(boolean adapt) {
        this.entityData.set(DATA_TERRAIN_ADAPT_MODE, adapt);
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
                // スニーク右クリックでモード切り替え:
                // 1. 通常 ➜ 2. デバッグ描画 ➜ 3. 単脚IKテスト ➜ 4. 6脚地形適応接地テスト ➜ 1. 通常
                if (!isDebugMode()) {
                    setDebugMode(true);
                    setIkTestMode(false);
                    setTerrainAdaptMode(false);
                    player.displayClientMessage(Component.literal("§6[多脚戦車] §aデバッグ表示: ON (静止骨格・レイキャスト表示)"), true);
                } else if (!isIkTestMode() && !isTerrainAdaptMode()) {
                    setIkTestMode(true);
                    setTerrainAdaptMode(false);
                    player.displayClientMessage(Component.literal("§6[多脚戦車] §e単脚IKテスト: ON (左前脚LFがサイン波で可動)"), true);
                } else if (isIkTestMode()) {
                    setIkTestMode(false);
                    setTerrainAdaptMode(true);
                    player.displayClientMessage(Component.literal("§6[多脚戦車] §b6脚地形接地テスト: ON (全6脚が地形の起伏に自律接地)"), true);
                } else {
                    setDebugMode(false);
                    setIkTestMode(false);
                    setTerrainAdaptMode(false);
                    player.displayClientMessage(Component.literal("§6[多脚戦車] §7デバッグ表示: OFF"), true);
                }
                return InteractionResult.SUCCESS;
            }
        }
        return super.interact(player, hand);
    }

    @Override
    public void tick() {
        super.tick();

        // 操縦入力の取得 (サーバー・クライアント共通)
        float fwd;
        float str;
        if (!this.level().isClientSide()) {
            fwd = this.inputForward;
            str = this.inputSteer;
            this.entityData.set(DATA_INPUT_FORWARD, fwd);
            this.entityData.set(DATA_INPUT_STEER, str);
        } else {
            fwd = this.entityData.get(DATA_INPUT_FORWARD);
            str = this.entityData.get(DATA_INPUT_STEER);
        }

        // -------------------------------------------------------------
        // フェーズ 5: トライポッド歩行物理移動＆旋回
        // -------------------------------------------------------------
        float moveMagnitude = Math.max(Math.abs(fwd), Math.abs(str));
        if (moveMagnitude > 0.05f) {
            // 歩行位相の進行 (移動入力の強さに応じて歩行テンポが変化)
            this.walkPhase += moveMagnitude * 0.075f;
            if (this.walkPhase >= 1.0f) {
                this.walkPhase -= 1.0f;
            }

            // 車体旋回 (Steering)
            float newYaw = this.getYRot() + str * 2.5f;
            this.setYRot(newYaw);
            this.yRotO = newYaw;

            // 前進・後退の物理推進力 (Throttle)
            if (Math.abs(fwd) > 0.05f) {
                float bodyYawRad = -this.getYRot() * Mth.DEG_TO_RAD;
                double speed = fwd * 0.085; // 推進速度 (約 1.7 m/s)
                double mx = -Math.sin(bodyYawRad) * speed;
                double mz = Math.cos(bodyYawRad) * speed;
                this.setDeltaMovement(this.getDeltaMovement().add(mx, 0, mz));
            }
        }

        // 入力の自然減衰
        this.inputForward *= 0.80f;
        this.inputSteer *= 0.80f;

        // 簡易重力
        if (!this.isNoGravity() && !this.onGround()) {
            this.setDeltaMovement(this.getDeltaMovement().add(0, -0.04, 0));
        }
        this.move(MoverType.SELF, this.getDeltaMovement());
        this.setDeltaMovement(this.getDeltaMovement().scale(0.8));

        // 6脚の各関節位置計算とレイキャスト（常時更新）
        updateLegPhysicsAndRaycasts();

        // 地形適応時: 接地している脚の平均高さから車体高さを微調整（サスペンション安定化）
        if ((isTerrainAdaptMode() || moveMagnitude > 0.05f) && !this.level().isClientSide()) {
            stabilizeBodyHeight();
        }
    }

    /**
     * 接地している脚の平均接地Y座標に基づいて車体高さを安定化
     */
    private void stabilizeBodyHeight() {
        double totalGroundY = 0;
        int groundedCount = 0;
        for (HexapodLeg leg : legs) {
            if (leg.isGrounded && leg.isReachable) {
                totalGroundY += leg.groundHitPos.y;
                groundedCount++;
            }
        }

        if (groundedCount >= 3) {
            double avgGroundY = totalGroundY / groundedCount;
            // 基準車体高さ: 接地面から +0.625m (10/16)
            double targetBodyY = avgGroundY + 0.625;
            double currentY = this.getY();
            double diffY = targetBodyY - currentY;

            // 急激なワープを防ぎ、毎tick 15% ずつ滑らかにサスペンション吸着
            if (Math.abs(diffY) > 0.01 && Math.abs(diffY) < 1.0) {
                this.setPos(this.getX(), currentY + diffY * 0.15, this.getZ());
            }
        }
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

            // Hipの展開角度 (ベースハの字角度 + 現在のスイング差分)
            float totalHipYawDeg = type.getBaseSpreadAngle() + leg.currentHipYaw;
            float hipYawRad = (type.isLeftSide() ? totalHipYawDeg : -totalHipYawDeg) * Mth.DEG_TO_RAD;
            double cosHip = Math.cos(hipYawRad);
            double sinHip = Math.sin(hipYawRad);

            // Hipからの関節スパン (Blockbenchモデル寸法)
            double sideSign = type.isLeftSide() ? -1.0 : 1.0;
            double upperSpanX = 2.0 * BLOCK_SCALE;
            double lowerSpanX = 6.24264 * BLOCK_SCALE;
            double lowerSpanY = 4.25685 * BLOCK_SCALE;
            double tipSpanX = 10.97062 * BLOCK_SCALE;
            double tipSpanY = -10.05682 * BLOCK_SCALE;

            // 各関節のローカル座標 (Blockbench基準)
            double uLocX = localHipX + sideSign * (upperSpanX * cosHip);
            double uLocZ = localHipZ + (upperSpanX * sinHip);
            double lLocX = localHipX + sideSign * (lowerSpanX * cosHip);
            double lLocY = localHipY + lowerSpanY;
            double lLocZ = localHipZ + (lowerSpanX * sinHip);
            double tLocX = localHipX + sideSign * (tipSpanX * cosHip);
            double tLocY = localHipY + tipSpanY;
            double tLocZ = localHipZ + (tipSpanX * sinHip);

            // ローカル座標の保存 (デバッグ描画用: PoseStack内で直接描画)
            leg.localHipPos = new Vec3(localHipX, localHipY, localHipZ);
            leg.localUpperPos = new Vec3(uLocX, localHipY, uLocZ);
            leg.localLowerPos = new Vec3(lLocX, lLocY, lLocZ);
            leg.localTipPos = new Vec3(tLocX, tLocY, tLocZ);

            // ワールド座標へのYaw回転変換 (レイキャスト・物理用)
            leg.worldHipPos = transformLocalToWorld(bodyPos, localHipX, localHipY, localHipZ, cosYaw, sinYaw);
            leg.worldUpperPos = transformLocalToWorld(bodyPos, uLocX, localHipY, uLocZ, cosYaw, sinYaw);
            leg.worldLowerPos = transformLocalToWorld(bodyPos, lLocX, lLocY, lLocZ, cosYaw, sinYaw);
            leg.worldTipPos = transformLocalToWorld(bodyPos, tLocX, tLocY, tLocZ, cosYaw, sinYaw);

            // レイキャスト実行 (足先の真上+0.5mから下方向2.0mへ探索)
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
            } else {
                leg.groundHitPos = leg.raycastEnd;
                leg.isGrounded = false;
            }

            // -------------------------------------------------------------
            // フェーズ 5: トライポッド歩行ゲイト軌道の計算
            // -------------------------------------------------------------
            float fwd = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_FORWARD) : this.inputForward;
            float str = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_STEER) : this.inputSteer;
            boolean isMoving = Math.max(Math.abs(fwd), Math.abs(str)) > 0.05f;

            if (isIkTestMode() && type == LegType.LF) {
                // 単脚テストモード時: 左前脚(LF)を正弦波で上下・前後にテストスイング
                double time = this.tickCount * 0.15;
                leg.targetHipYaw = (float) (Math.sin(time) * 25.0);
                leg.targetUpperPitch = (float) (Math.cos(time) * 20.0);
                leg.targetLowerPitch = (float) (-Math.sin(time) * 20.0);
                leg.state = LegState.SWING;
                leg.isReachable = true;
            } else if (isMoving) {
                // プロポ操縦による歩行中 (トライポッドゲイト)
                HexapodGait.StepResult step = HexapodGait.calculateFootStep(type, this.walkPhase, fwd, str);
                leg.state = step.state();
                leg.isReachable = true;

                // スイング・スタンスのストロークを関節角度の差分へ直接変換
                // Z前後移動 ➜ Hip ヨー角スイング (±20度)
                double zStroke = step.localOffset().z;
                float swingYaw = (float) (zStroke / (HexapodGait.DEFAULT_STEP_LENGTH * 0.5) * 22.0);
                leg.targetHipYaw = type.isLeftSide() ? swingYaw : -swingYaw;

                // Y上下移動 ➜ Upper ピッチ角リフトアップ (足上げ)
                double yLift = step.localOffset().y;
                float liftPitch = (float) (yLift / HexapodGait.DEFAULT_STEP_HEIGHT * 25.0);
                leg.targetUpperPitch = liftPitch;
                leg.targetLowerPitch = -liftPitch * 0.8f;

            } else if (isTerrainAdaptMode() && leg.isGrounded) {
                // 地形接地適応時: 地面の高低差に応じて脚を自然に屈伸
                double heightDiff = leg.groundHitPos.y - (bodyPos.y);
                // 基準高さ (-0.625m) からのズレ
                double deltaY = heightDiff - (-0.625);
                float pitchAdjust = (float) (deltaY * 35.0);
                leg.targetHipYaw = 0.0f;
                leg.targetUpperPitch = Mth.clamp(pitchAdjust, -30.0f, 30.0f);
                leg.targetLowerPitch = Mth.clamp(-pitchAdjust * 0.8f, -30.0f, 30.0f);
                leg.state = LegState.STANCE;
                leg.isReachable = true;
            } else {
                // 通常静止時: Blockbenchの美しい初期ハの字ポーズを100%維持 (角度差分ゼロ)
                leg.targetHipYaw = 0.0f;
                leg.targetUpperPitch = 0.0f;
                leg.targetLowerPitch = 0.0f;
                leg.state = LegState.STANCE;
                leg.isReachable = true;
            }

            // 滑らかな関節角度の補間 (Lerp)
            leg.currentHipYaw += (leg.targetHipYaw - leg.currentHipYaw) * 0.35f;
            leg.currentUpperPitch += (leg.targetUpperPitch - leg.currentUpperPitch) * 0.35f;
            leg.currentLowerPitch += (leg.targetLowerPitch - leg.currentLowerPitch) * 0.35f;
        }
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
