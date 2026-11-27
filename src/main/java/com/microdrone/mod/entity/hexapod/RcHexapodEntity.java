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
            } else {
                leg.groundHitPos = leg.raycastEnd;
                leg.isGrounded = false;
            }

            // -------------------------------------------------------------
            // フェーズ 5: トライポッド歩行ゲイト軌道の計算
            // -------------------------------------------------------------
            float fwd = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_FORWARD) : this.inputForward;
            float str = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_STEER) : this.inputSteer;
            HexapodGait.StepResult step = HexapodGait.calculateFootStep(type, this.walkPhase, fwd, str);

            // 歩行ステップオフセットを車体Yawに合わせてワールドベクトルへ変換
            double stepOffX = step.localOffset().x * cosYaw - step.localOffset().z * sinYaw;
            double stepOffY = step.localOffset().y;
            double stepOffZ = step.localOffset().x * sinYaw + step.localOffset().z * cosYaw;
            Vec3 stepWorldVec = new Vec3(stepOffX, stepOffY, stepOffZ);

            Vec3 targetFootPos;

            if (isIkTestMode() && type == LegType.LF) {
                // 単脚テストモード時: 左前脚(LF)を正弦波で上下・前後にテストスイング
                double time = this.tickCount * 0.15;
                double waveY = Math.sin(time) * 0.25;
                double waveZ = Math.cos(time) * 0.30;
                targetFootPos = leg.worldTipPos.add(0, waveY, waveZ);
                leg.state = LegState.SWING;
                leg.isReachable = true;
            } else if (Math.max(Math.abs(fwd), Math.abs(str)) > 0.05f) {
                // プロポ操縦による歩行中 (トライポッドゲイト)
                if (step.state() == LegState.SWING) {
                    // 遊脚スイング: 足を持ち上げて前方に振り出す
                    targetFootPos = leg.worldTipPos.add(stepWorldVec);
                    leg.state = LegState.SWING;
                    leg.isReachable = true;
                } else {
                    // 接地スタンス: 地面を踏みしめて車体を推進
                    Vec3 basePos = leg.isGrounded ? leg.groundHitPos : leg.worldTipPos;
                    targetFootPos = basePos.add(stepOffX, 0, stepOffZ);
                    leg.state = LegState.STANCE;
                    leg.isReachable = true;
                }
            } else if (isTerrainAdaptMode() || leg.isGrounded) {
                // 地形接地モード時、または接地可能な場合: 地面接地点に足先を吸着
                if (leg.isGrounded) {
                    targetFootPos = leg.groundHitPos;
                    // Hipピボットから接地点までの距離を判定 (最大リーチ制限)
                    double distToGround = targetFootPos.distanceTo(leg.worldHipPos);
                    if (distToGround <= HexapodIK.MAX_REACH && distToGround >= HexapodIK.MIN_REACH) {
                        leg.state = LegState.STANCE;
                        leg.isReachable = true;
                    } else {
                        // リーチ限界外（届かないか近すぎる）
                        leg.state = LegState.SEARCHING;
                        leg.isReachable = false;
                        targetFootPos = leg.worldTipPos; // 基準姿勢で保持
                    }
                } else {
                    // 崖・穴等で地面が見つからない場合
                    targetFootPos = leg.worldTipPos;
                    leg.state = LegState.ERROR;
                    leg.isReachable = false;
                }
            } else {
                // 空中または通常静止時
                targetFootPos = leg.worldTipPos;
                leg.state = LegState.STANCE;
                leg.isReachable = true;
            }

            leg.targetTipPos = targetFootPos;

            // 足先位置の滑らかな追従補間 (Lerpダンピング)
            if (leg.currentFootWorldPos == null || leg.currentFootWorldPos.equals(Vec3.ZERO)) {
                leg.currentFootWorldPos = targetFootPos;
            } else {
                leg.currentFootWorldPos = leg.currentFootWorldPos.lerp(targetFootPos, 0.4);
            }

            // ワールド追従座標から車体ローカルオフセット (Hip原点相対) への逆変換
            Vec3 hipRelWorld = leg.currentFootWorldPos.subtract(leg.worldHipPos);
            // 車体のYaw回転を打ち消してローカルオフセットを取得
            double localX = hipRelWorld.x * cosYaw + hipRelWorld.z * sinYaw;
            double localY = hipRelWorld.y;
            double localZ = -hipRelWorld.x * sinYaw + hipRelWorld.z * cosYaw;

            // 2リンクIKエンジンで3関節の角度を逆算
            HexapodIK.IKResult ik = HexapodIK.solve(type, new Vec3(localX, localY, localZ));
            leg.targetHipYaw = ik.hipYawDeg();
            leg.targetUpperPitch = ik.upperPitchDeg();
            leg.targetLowerPitch = ik.lowerPitchDeg();

            // 滑らかな関節角度の補間 (Lerp)
            leg.currentHipYaw += (leg.targetHipYaw - leg.currentHipYaw) * 0.40f;
            leg.currentUpperPitch += (leg.targetUpperPitch - leg.currentUpperPitch) * 0.40f;
            leg.currentLowerPitch += (leg.targetLowerPitch - leg.currentLowerPitch) * 0.40f;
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
