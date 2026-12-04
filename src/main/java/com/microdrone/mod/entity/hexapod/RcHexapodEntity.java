package com.microdrone.mod.entity.hexapod;

import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.entity.ModEntities;
import com.microdrone.mod.entity.RcControllable;
import com.microdrone.mod.entity.RcVehicleManager;
import com.microdrone.mod.item.DroneBatteryItem;
import com.microdrone.mod.item.DroneMotorItem;
import com.microdrone.mod.item.ModItems;
import com.microdrone.mod.network.DronePilotStatePayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Axis;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import net.neoforged.neoforge.network.PacketDistributor;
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

    // テストステップ (0: 通常動作, 1: FLのみ, 2: FRのみ, 3: RLのみ, 4: RRのみ, 5: 前脚2本, 6: 後脚2本, 7: 左側, 8: 右側, 9: 全脚)
    private static final EntityDataAccessor<Integer> DATA_TEST_STEP =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.INT);

    // 歩行モード (0: TRIPOD, 1: WAVE, 2: ADAPTIVE)
    private static final EntityDataAccessor<Integer> DATA_GAIT_MODE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.INT);

    // モデル歩行アニメーション位相オフセット (クライアント同期)
    private static final EntityDataAccessor<Float> DATA_MODEL_PHASE_OFFSET =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);

    // 操縦者UUID同期
    private static final EntityDataAccessor<String> DATA_PILOT_UUID =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.STRING);

    // バッテリー＆モーター同期
    private static final EntityDataAccessor<Boolean> DATA_HAS_BATTERY =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_BATTERY_REMAINING =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_BATTERY_MAX =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<ItemStack> DATA_INSTALLED_BATTERY =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Integer> DATA_MOTOR_TIER =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<ItemStack> DATA_INSTALLED_MOTOR =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.ITEM_STACK);

    private ItemStack installedBattery = ItemStack.EMPTY;
    private ItemStack installedMotor = ItemStack.EMPTY;

    private UUID pilotUUID = null;
    private double startX, startY, startZ;

    // プロポ操縦入力および歩行位相 (クライアント同期)
    private static final EntityDataAccessor<Float> DATA_INPUT_FORWARD =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_INPUT_STEER =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_WALK_PHASE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_JUMP_PHASE =
            SynchedEntityData.defineId(RcHexapodEntity.class, EntityDataSerializers.INT);

    // 平地専用・前方ジャンプ状態定数 (ハエトリグモ風・しゃがみ込み溜め付き跳躍)
    public static final int JUMP_NONE = 0;
    public static final int JUMP_CROUCH = 1;
    public static final int JUMP_AIRBORNE = 2;
    public static final int JUMP_LANDING = 3;

    // プロポ入力値 (-1.0 〜 +1.0)
    public float inputForward = 0.0f;
    public float inputSteer = 0.0f;
    public boolean inputJump = false;
    public float walkPhase = 0.0f;

    // ジャンプ制御タイマー (サーバー側権威)
    private int jumpTimer = 0;
    private int jumpAirTicks = 0;
    private int jumpCooldown = 0;

    // 車体姿勢安定化 (第6段階: AdaptiveBodyStabilizer)
    public float bodyRoll = 0.0f;
    public float bodyPitch = 0.0f;
    public float targetBodyRoll = 0.0f;
    public float targetBodyPitch = 0.0f;

    // 車体適応型サスペンション沈み込みオフセット (段差乗り上げ時にヒットボックス跳ね上がりを吸収し足を接地)
    public float bodyYOffset = 0.0f;
    public float bodyYOffsetO = 0.0f;
    public float targetBodyYOffset = 0.0f;

    // ピット作業台3D分解整備プレビュー用状態 (通常ワールド走行時は常にfalse / 0.0f)
    public boolean isPitPreview = false;
    public float exteriorLiftOffset = 0.0f; // 0.0f=装着, 1.0f=外装リフトアップ完了
    public String pitHoveredSlot = null;
    public String pitSelectedSlot = null;

    public float getBodyYOffset(float partialTick) {
        return Mth.lerp(partialTick, this.bodyYOffsetO, this.bodyYOffset);
    }

    // ADAPTIVE自律適応歩行 (第7段階: Gait Blending)
    public float adaptiveBlend = 0.0f; // 0.0f=TRIPOD, 1.0f=WAVE
    public float targetAdaptiveBlend = 0.0f;

    // 脚主導移動 (Foot-driven locomotion) 接地脚推進力ベクトル & 旋回差動角
    public Vec3 footPropulsion = Vec3.ZERO;
    public int groundedStanceLegCount = 0;
    public float footDrivenYawDelta = 0.0f; // 左右脚の踏み替えストローク差から算出した旋回角 (度/tick)
    public Vec3 shadowFootPropulsion = Vec3.ZERO; // 後方互換・診断用
    public int shadowGroundedCount = 0;
    private Matrix4f prevRotMat = null;
    private float safetySpeedMultiplier = 1.0f;

    // 6本の脚インスタンス
    private final HexapodLeg[] legs = new HexapodLeg[6];

    // 胴体専用・仮想当たり判定 (VirtualBodyCollider: 地面・ブロック衝突制御用)
    private final VirtualBodyCollider bodyCollider = new VirtualBodyCollider();
    public VirtualBodyCollider getBodyCollider() { return this.bodyCollider; }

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

    @Override
    public boolean isPickable() {
        return !this.isRemoved(); // プレイヤーの視線レイキャスト＆右クリックを確実に受領！
    }

    public RcHexapodEntity(Level level, double x, double y, double z) {
        this(ModEntities.RC_HEXAPOD.get(), level);
        this.setPos(x, y, z);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_DEBUG_MODE, false); // 本番リリース標準: デバッグ表示OFF（必要時にトグル切替可能）
        builder.define(DATA_IK_TEST_MODE, false);
        builder.define(DATA_TERRAIN_ADAPT_MODE, false);
        builder.define(DATA_TEST_STEP, 0);
        builder.define(DATA_PILOT_UUID, "");
        builder.define(DATA_INPUT_FORWARD, 0.0f);
        builder.define(DATA_INPUT_STEER, 0.0f);
        builder.define(DATA_WALK_PHASE, 0.0f);
        builder.define(DATA_JUMP_PHASE, JUMP_NONE);
        builder.define(DATA_HAS_BATTERY, false);
        builder.define(DATA_BATTERY_REMAINING, 0);
        builder.define(DATA_BATTERY_MAX, 0);
        builder.define(DATA_INSTALLED_BATTERY, ItemStack.EMPTY);
        builder.define(DATA_MOTOR_TIER, 0);
        builder.define(DATA_INSTALLED_MOTOR, ItemStack.EMPTY);
        builder.define(DATA_GAIT_MODE, GaitMode.TRIPOD.getId());
        builder.define(DATA_MODEL_PHASE_OFFSET, 0.0f);
    }

    public float getModelPhaseOffset() {
        return this.entityData.get(DATA_MODEL_PHASE_OFFSET);
    }

    public void setModelPhaseOffset(float offset) {
        // -1.0f 〜 1.0f の範囲に正規化
        float norm = offset % 1.0f;
        this.entityData.set(DATA_MODEL_PHASE_OFFSET, norm);
    }

    public void adjustModelPhaseOffset(float delta) {
        float current = getModelPhaseOffset();
        float updated = (current + delta) % 1.0f;
        setModelPhaseOffset(updated);
    }

    public GaitMode getGaitMode() {
        return GaitMode.byId(this.entityData.get(DATA_GAIT_MODE));
    }

    public void setGaitMode(GaitMode mode) {
        this.entityData.set(DATA_GAIT_MODE, mode.getId());
    }

    public GaitMode cycleGaitMode() {
        GaitMode next = switch (getGaitMode()) {
            case TRIPOD -> GaitMode.WAVE;
            case WAVE -> GaitMode.ADAPTIVE;
            case ADAPTIVE -> GaitMode.TRIPOD;
        };
        setGaitMode(next);
        return next;
    }

    public boolean hasBattery() { return entityData.get(DATA_HAS_BATTERY); }
    public int getBatteryRemaining() { return entityData.get(DATA_BATTERY_REMAINING); }
    public int getBatteryMax() { return entityData.get(DATA_BATTERY_MAX); }
    public ItemStack getInstalledBattery() { return entityData.get(DATA_INSTALLED_BATTERY); }
    public int getMotorTier() { return entityData.get(DATA_MOTOR_TIER); }
    public ItemStack getInstalledMotor() { return entityData.get(DATA_INSTALLED_MOTOR); }

    public void updateBatterySyncData() {
        if (!this.installedBattery.isEmpty() && this.installedBattery.getItem() instanceof DroneBatteryItem bat) {
            this.entityData.set(DATA_HAS_BATTERY, true);
            this.entityData.set(DATA_BATTERY_MAX, bat.getMaxFlightBlocks());
            int remaining = bat.getRemainingBlocks(this.installedBattery);
            this.entityData.set(DATA_BATTERY_REMAINING, Math.max(0, remaining));
            this.entityData.set(DATA_INSTALLED_BATTERY, this.installedBattery.copy());
        } else {
            this.entityData.set(DATA_HAS_BATTERY, false);
            this.entityData.set(DATA_BATTERY_MAX, 0);
            this.entityData.set(DATA_BATTERY_REMAINING, 0);
            this.entityData.set(DATA_INSTALLED_BATTERY, ItemStack.EMPTY);
        }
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

    public int getTestStep() {
        return this.entityData.get(DATA_TEST_STEP);
    }

    public void setTestStep(int step) {
        this.entityData.set(DATA_TEST_STEP, Mth.clamp(step, 0, 9));
    }

    public int cycleTestStep() {
        int next = (getTestStep() + 1) % 10;
        setTestStep(next);
        return next;
    }

    /**
     * テスト手順 (ステップ1〜9) において、指定された脚が動作対象かどうかを判定
     */
    public boolean isLegActiveInTest(LegType type) {
        int step = getTestStep();
        if (step == 0) return true; // 通常モード: 全脚稼働
        return switch (step) {
            case 1 -> type == LegType.FRONT_LEFT;
            case 2 -> type == LegType.FRONT_RIGHT;
            case 3 -> type == LegType.REAR_LEFT;
            case 4 -> type == LegType.REAR_RIGHT;
            case 5 -> type.getPosition() == LegType.LegPosition.FRONT;
            case 6 -> type.getPosition() == LegType.LegPosition.REAR;
            case 7 -> type.getSide() == LegType.LegSide.LEFT;
            case 8 -> type.getSide() == LegType.LegSide.RIGHT;
            case 9 -> true; // 全脚テスト
            default -> true;
        };
    }

    public String getTestStepDescription(int step) {
        return switch (step) {
            case 0 -> "通常モード (全脚自律歩行)";
            case 1 -> "Step 1: 左前脚(FRONT_LEFT)のみ動作テスト";
            case 2 -> "Step 2: 右前脚(FRONT_RIGHT)のみ動作テスト";
            case 3 -> "Step 3: 左後脚(REAR_LEFT)のみ動作テスト";
            case 4 -> "Step 4: 右後脚(REAR_RIGHT)のみ動作テスト";
            case 5 -> "Step 5: 前脚2本(FRONT_LEFT + FRONT_RIGHT)同時動作テスト";
            case 6 -> "Step 6: 後脚2本(REAR_LEFT + REAR_RIGHT)同時動作テスト";
            case 7 -> "Step 7: 左側(FRONT_LEFT + MIDDLE_LEFT + REAR_LEFT)動作テスト";
            case 8 -> "Step 8: 右側(FRONT_RIGHT + MIDDLE_RIGHT + REAR_RIGHT)動作テスト";
            case 9 -> "Step 9: 全脚(6脚)同時動作テスト";
            default -> "未知のステップ";
        };
    }

    /**
     * 各脚のレイキャスト結果と対応ボーン、接地点座標の診断ログ出力
     */
    public void logLegRaycastDiagnostic(Player player) {
        MicroDroneMod.LOGGER.info("==================== [HEXAPOD LEG & RAYCAST DIAGNOSTIC] ====================");
        MicroDroneMod.LOGGER.info("Entity Yaw: {}° | Test Step: {} ({})",
                String.format("%.1f", this.getYRot()), getTestStep(), getTestStepDescription(getTestStep()));

        if (player != null) {
            player.sendSystemMessage(Component.literal("§6=== [多脚戦車 各脚レイキャスト・ボーン対応診断] ==="));
            player.sendSystemMessage(Component.literal("§e機体Yaw: §f" + String.format("%.1f°", this.getYRot()) + " §e| テスト: §a" + getTestStepDescription(getTestStep())));
        }

        for (HexapodLeg leg : legs) {
            LegType t = leg.getType();
            Vec3 hit = leg.groundHitPos;
            boolean active = isLegActiveInTest(t);

            String applied = (!leg.appliedHipBone.isEmpty()) ? leg.appliedHipBone : t.getHipBoneName();
            String logLine = String.format("%-12s -> Bone: %-6s (AppliedHip: %-13s) | RayID: %-8s | HitWorld: (X=%.2f, Y=%.2f, Z=%.2f) | LocalTip: (%.2f, %.2f, %.2f) | Active: %-5s | Grounded: %-5s",
                    t.getLegId(),
                    t.getBonePrefix(),
                    applied,
                    t.getRaycastId(),
                    hit.x, hit.y, hit.z,
                    leg.localTipPos.x, leg.localTipPos.y, leg.localTipPos.z,
                    active,
                    leg.isGrounded);

            MicroDroneMod.LOGGER.info("  " + logLine);

            if (player != null) {
                String color = active ? "§a" : "§7";
                String chatLine = String.format("%s%s §7-> §f%s §7(ボーン:§b%s§7) | 接地:(§e%.2f§7, §e%.2f§7, §e%.2f§7) | %s",
                        color, t.getLegId(), t.getBonePrefix(), applied, hit.x, hit.y, hit.z, active ? "§2[動作中]" : "§8[停止]");
                player.sendSystemMessage(Component.literal(chatLine));
            }
        }
        MicroDroneMod.LOGGER.info("============================================================================");
    }

    public HexapodLeg[] getLegs() {
        return legs;
    }

    public HexapodLeg getLeg(LegType type) {
        return legs[type.ordinal()];
    }

    /**
     * WAVE MODE において、現在スイング中の脚以外の支持脚（最大5本）が安全に車体を支えているか判定
     * 仕様書 2-2: 「脚を動かす前に、残りの脚による支持が十分であることを確認する」
     */
    public boolean isWaveSupportSufficient(LegType swingingLeg) {
        int leftGrounded = 0;
        int rightGrounded = 0;
        for (HexapodLeg leg : legs) {
            if (leg.getType() == swingingLeg) continue; // スイング中の遊脚は除外
            if (leg.isGrounded && leg.isReachable) {
                if (leg.getType().isLeftSide()) {
                    leftGrounded++;
                } else {
                    rightGrounded++;
                }
            }
        }
        // 最低3脚以上が接地し、かつ左右両側にそれぞれ1脚以上が存在すること
        return (leftGrounded + rightGrounded >= 3) && (leftGrounded >= 1 && rightGrounded >= 1);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;

        ItemStack held = player.getItemInHand(hand);

        // 0. プロポを持っていれば直接操縦開始 (または操縦終了)
        if (held.getItem() instanceof com.microdrone.mod.item.DroneControllerItem) {
            if (player instanceof ServerPlayer sp) {
                if (isPilotedBy(sp)) {
                    stopPiloting(sp);
                } else if (!isPiloted()) {
                    startPiloting(sp);
                }
                return InteractionResult.SUCCESS;
            }
        }

        // 0.5. 棒の通常右クリック: テスト手順 (ステップ1〜9) 切り替え & 診断ログ出力
        if (held.is(Items.STICK) && !player.isShiftKeyDown()) {
            int step = cycleTestStep();
            level().playSound(null, blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.7f, 1.0f + step * 0.08f);
            logLegRaycastDiagnostic(player);
            return InteractionResult.SUCCESS;
        }

        // A. スニーク右クリック
        if (player.isShiftKeyDown()) {
            // 棒を持っていればデバッグモード切り替え
            if (held.is(Items.STICK)) {
                if (!isDebugMode()) {
                    setDebugMode(true);
                    setIkTestMode(false);
                    setTerrainAdaptMode(false);
                    player.sendSystemMessage(Component.literal("§6[多脚戦車] §aデバッグ表示: ON (静止骨格・レイキャスト表示)"));
                } else if (!isIkTestMode() && !isTerrainAdaptMode()) {
                    setIkTestMode(true);
                    setTerrainAdaptMode(false);
                    player.sendSystemMessage(Component.literal("§6[多脚戦車] §e単脚IKテスト: ON (左前脚LFがサイン波で可動)"));
                } else if (isIkTestMode()) {
                    setIkTestMode(false);
                    setTerrainAdaptMode(true);
                    player.sendSystemMessage(Component.literal("§6[多脚戦車] §b6脚地形接地テスト: ON (全6脚が地形の起伏に自律接地)"));
                } else {
                    setDebugMode(false);
                    setIkTestMode(false);
                    setTerrainAdaptMode(false);
                    player.sendSystemMessage(Component.literal("§6[多脚戦車] §7デバッグ表示: OFF"));
                }
                return InteractionResult.SUCCESS;
            }

            // 鉄インゴットを持っていれば歩行モード切り替え (TRIPOD ➜ WAVE ➜ ADAPTIVE)
            if (held.is(Items.IRON_INGOT)) {
                GaitMode nextMode = cycleGaitMode();
                level().playSound(null, blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.4f);
                player.sendSystemMessage(Component.literal("§6[多脚戦車] §e歩行モード切替: §a" + nextMode.getDisplayName() + " §7(" + nextMode.getDescription() + ")"));
                return InteractionResult.SUCCESS;
            }

            // 金インゴット (Shift+右クリック): 位相オフセット -0.05f (遅らせる)
            if (held.is(Items.GOLD_INGOT)) {
                adjustModelPhaseOffset(-0.05f);
                level().playSound(null, blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                player.sendSystemMessage(Component.literal(String.format("§6[多脚戦車] §e位相オフセット(調整): §c%.3ff §7(周期比: %.1f%%)", getModelPhaseOffset(), getModelPhaseOffset() * 100.0f)));
                return InteractionResult.SUCCESS;
            }

            // 銅インゴット (Shift+右クリック): 微調整 -0.01f (微遅らせる)
            if (held.is(Items.COPPER_INGOT)) {
                adjustModelPhaseOffset(-0.01f);
                level().playSound(null, blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 0.8f);
                player.sendSystemMessage(Component.literal(String.format("§6[多脚戦車] §e位相オフセット(微調整): §c%.3ff §7(周期比: %.1f%%)", getModelPhaseOffset(), getModelPhaseOffset() * 100.0f)));
                return InteractionResult.SUCCESS;
            }

            // 操縦中でなければ機体回収（アイテム化）
            if (!isPiloted()) {
                dropVehicle(player.getAbilities().instabuild);
                level().playSound(null, blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.8f, 1.2f);
                return InteractionResult.SUCCESS;
            }
        }

        // B. バッテリー装着
        if (held.getItem() instanceof DroneBatteryItem batteryItem) {
            if (this.installedBattery.isEmpty()) {
                this.installedBattery = held.split(1);
                updateBatterySyncData();
                level().playSound(null, blockPosition(), SoundEvents.IRON_DOOR_CLOSE, SoundSource.PLAYERS, 0.7f, 1.6f);
                player.sendSystemMessage(Component.translatable("message.microdrone.battery_installed",
                        batteryItem.getRemainingBlocks(this.installedBattery), batteryItem.getMaxFlightBlocks()));
                return InteractionResult.SUCCESS;
            } else {
                player.sendSystemMessage(Component.translatable("message.microdrone.battery_already_installed"));
                return InteractionResult.CONSUME;
            }
        }

        // C. モーター装着
        if (held.getItem() instanceof DroneMotorItem motorItem) {
            this.installedMotor = held.split(1);
            entityData.set(DATA_MOTOR_TIER, motorItem.getTier());
            entityData.set(DATA_INSTALLED_MOTOR, this.installedMotor.copy());
            level().playSound(null, blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5f, 1.8f);
            player.sendSystemMessage(Component.translatable("message.microdrone.motor_installed", motorItem.getTier()));
            return InteractionResult.SUCCESS;
        }

        // D. 金インゴット (通常右クリック): 位相オフセット +0.05f (進める)
        if (held.is(Items.GOLD_INGOT)) {
            adjustModelPhaseOffset(0.05f);
            level().playSound(null, blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.2f);
            player.sendSystemMessage(Component.literal(String.format("§6[多脚戦車] §e位相オフセット(調整): §a%.3ff §7(周期比: %.1f%%)", getModelPhaseOffset(), getModelPhaseOffset() * 100.0f)));
            return InteractionResult.SUCCESS;
        }

        // E. 銅インゴット (通常右クリック): 微調整 +0.01f (微進める)
        if (held.is(Items.COPPER_INGOT)) {
            adjustModelPhaseOffset(0.01f);
            level().playSound(null, blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.5f);
            player.sendSystemMessage(Component.literal(String.format("§6[多脚戦車] §e位相オフセット(微調整): §a%.3ff §7(周期比: %.1f%%)", getModelPhaseOffset(), getModelPhaseOffset() * 100.0f)));
            return InteractionResult.SUCCESS;
        }

        // F. アメジストの欠片: 位相オフセットリセット (0.0f)
        if (held.is(Items.AMETHYST_SHARD)) {
            setModelPhaseOffset(0.0f);
            level().playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.0f);
            player.sendSystemMessage(Component.literal("§6[多脚戦車] §b位相オフセットをリセットしました (0.000f)"));
            return InteractionResult.SUCCESS;
        }

        // G. 手ぶら右クリック: バッテリー取り出し
        if (held.isEmpty() && !this.installedBattery.isEmpty()) {
            if (!player.getInventory().add(this.installedBattery)) {
                level().addFreshEntity(new ItemEntity(level(), getX(), getY(), getZ(), this.installedBattery));
            }
            this.installedBattery = ItemStack.EMPTY;
            updateBatterySyncData();
            level().playSound(null, blockPosition(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.PLAYERS, 0.7f, 1.2f);
            player.sendSystemMessage(Component.translatable("message.microdrone.battery_removed"));
            return InteractionResult.SUCCESS;
        }

        // H. 手ぶら右クリック: ステータス表示
        if (held.isEmpty()) {
            String batInfo = hasBattery() ? "§a" + getBatteryRemaining() + " / " + getBatteryMax() + " Blocks" : "§c未装着";
            String motInfo = getMotorTier() > 0 ? "§bTier " + getMotorTier() : "§7標準";
            String modeInfo = "§e" + getGaitMode().getDisplayName();
            String offsetInfo = String.format("§d%.3ff", getModelPhaseOffset());
            String testInfo = getTestStep() > 0 ? " §c[" + getTestStepDescription(getTestStep()) + "]" : "";
            player.sendSystemMessage(Component.literal("§6[多脚戦車] §7モード: " + modeInfo + testInfo + " §7/ 位相差: " + offsetInfo + " §7/ バッテリー: " + batInfo + " §7/ モーター: " + motInfo));
            player.sendSystemMessage(Component.literal("§8[操作] 棒:テスト手順切替(0-9) | Shift+棒:デバッグ切替 | Shift+鉄:歩行切替 | 金/銅:位相調整"));
            return InteractionResult.SUCCESS;
        }

        return super.interact(player, hand);
    }

    @Override
    public void tick() {
        super.tick();
        this.bodyYOffsetO = this.bodyYOffset;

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

        // 操縦中のパイロット監視＆バッテリー消費
        if (!this.level().isClientSide() && isPiloted()) {
            ServerPlayer pilot = (ServerPlayer) this.level().getPlayerByUUID(this.pilotUUID);
            if (pilot == null || !pilot.isAlive() || pilot.distanceToSqr(this) > 64.0 * 64.0) {
                stopPiloting(pilot);
            } else if (!hasBattery() || getBatteryRemaining() <= 0) {
                pilot.sendSystemMessage(Component.translatable("message.microdrone.battery_empty_failsafe"));
                stopPiloting(pilot);
            } else if (moveMagnitude > 0.05f && this.tickCount % 20 == 0) {
                if (!this.installedBattery.isEmpty() && this.installedBattery.getItem() instanceof DroneBatteryItem bat) {
                    bat.consumeFlightDistance(this.installedBattery, 1);
                    updateBatterySyncData();
                }
            }
        }

        GaitMode mode = getGaitMode();
        // ADAPTIVEモード時: 障害物や段差、支持安定性から自律的にWAVE/TRIPODブレンド比率を決定 (第7段階)
        if (mode == GaitMode.ADAPTIVE) {
            boolean obstacleNearby = false;
            for (HexapodLeg l : legs) {
                if (l.terrainInfo != null && l.terrainInfo.hasObstacleAhead()) {
                    obstacleNearby = true;
                    break;
                }
            }
            SupportAnalyzer.StabilityResult stability = SupportAnalyzer.analyzeSupport(legs);
            // 障害物がある、または支持が不安定な場合はWAVE(1.0f)へ自律遷移、平坦安定時はTRIPOD(0.0f)
            this.targetAdaptiveBlend = (obstacleNearby || !stability.isStable()) ? 1.0f : 0.0f;
        } else {
            this.targetAdaptiveBlend = (mode == GaitMode.WAVE) ? 1.0f : 0.0f;
        }

        // 滑らかなモード遷移補間 (Gait Blending)
        this.adaptiveBlend += (this.targetAdaptiveBlend - this.adaptiveBlend) * 0.12f;

        // 仕様書 2-3 要件:「安全な支持状態を確保できない場合は停止」「一部の脚が不安定な場合は歩行速度を低下」
        SupportAnalyzer.StabilityResult curStability = SupportAnalyzer.analyzeSupport(legs);
        this.safetySpeedMultiplier = 1.0f;
        if (!curStability.isStable()) {
            if (curStability.groundedCount() < 3) {
                // 接地3脚未満の危険状態: 転倒防止のため安全完全停止
                this.safetySpeedMultiplier = 0.0f;
            } else {
                // 不安定だが3脚以上接地: 速度を半減させて慎重に歩行
                this.safetySpeedMultiplier = 0.5f;
            }
        }

        if (moveMagnitude > 0.05f && this.safetySpeedMultiplier > 0.0f && (!isPiloted() || (hasBattery() && getBatteryRemaining() > 0))) {
            // 歩行位相の進行制御
            boolean canAdvance = true;
            // WAVE比率が高い場合 (blend > 0.5f) はWAVEの支持・着地インターロックを適用
            if (this.adaptiveBlend > 0.5f) {
                LegType swingingLeg = HexapodGait.getWaveSwingingLeg(this.walkPhase);
                // 1. 仕様書要件: 脚を動かす前に、残りの脚による支持が十分であることを確認する
                if (!isWaveSupportSufficient(swingingLeg)) {
                    canAdvance = false; // 安全な支持が確認できるまで位相進行を待機
                } else {
                    // 2. 仕様書要件: 接地確認後に次の脚へ進む (スロット末尾での着地待ち)
                    float slotProgress = HexapodGait.getWaveSlotProgress(this.walkPhase);
                    HexapodLeg legObj = getLeg(swingingLeg);
                    if (slotProgress >= 0.90f && legObj != null && !legObj.isGrounded) {
                        canAdvance = false; // 足が地面を捉えるまで次脚への遷移をホールド
                    }
                }
            }

            if (canAdvance) {
                // ブレンド比率に応じてTRIPOD(快活・力強いテンポ)とWAVE(低速・高トルク)のテンポを線形補間
                // 実ストローク駆動の前後進速度に合わせて歩行テンポを重厚かつ自然な歩調へ調整 (その場旋回は維持)
                boolean isPivotTurn = (Math.abs(fwd) <= 0.05f && Math.abs(str) > 0.05f);
                float tripodRate = isPivotTurn ? 0.055f : 0.085f;
                float waveRate = isPivotTurn ? 0.045f : 0.065f;
                float basePhaseStep = Mth.lerp(this.adaptiveBlend, moveMagnitude * tripodRate, moveMagnitude * waveRate);
                this.walkPhase += basePhaseStep * safetySpeedMultiplier;
                if (this.walkPhase >= 1.0f) {
                    this.walkPhase -= 1.0f;
                }
            }
        }

        // 6脚の各関節位置計算とレイキャスト（未減衰の最新入力でサーバー・クライアントを完全一致させて算出）
        updateLegPhysicsAndRaycasts();

        // 入力の自然減衰 (脚計算の後に実行し、サーバー側での0.8倍二重減衰を防止)
        this.inputForward *= 0.80f;
        this.inputSteer *= 0.80f;

        // 【平地専用・前方ジャンプ状態機械 (しゃがみ込み溜め → 大跳躍 → 着地吸収)】
        if (!this.level().isClientSide()) {
            updateJumpStateMachine();
        }
        this.inputJump = false;
        int jumpPhase = getJumpPhase();

        if (jumpPhase == JUMP_NONE) {
            // 【脚主導型旋回 (Foot-Driven Yaw Rotation)】
            // 車体だけを直接回すのではなく、左右接地脚の踏み替えストローク差から機体を旋回
            // (yRotOは上書きせず、Minecraft標準のフレーム間PartialTick補間を完全維持して滑らかに描画)
            if (moveMagnitude > 0.05f && Math.abs(this.footDrivenYawDelta) > 0.001f && this.groundedStanceLegCount > 0) {
                float newYaw = this.getYRot() - this.footDrivenYawDelta;
                this.setYRot(newYaw);
            }

            // 地形接地適応および車体高さサスペンション制御 (停止時・移動時を問わず常時作動し、車体が地面に沈むのを防止)
            applyBodyHeightSuspension();

            // 胴体専用・仮想当たり判定の更新 (車高サスペンションおよび機体姿勢に追従)
            this.bodyCollider.update(this);

            // 【脚主導型歩行 (Foot-Driven Locomotion)】
            // 従来の機体先導方式(fwd * baseSpeed加算)を完全撤廃し、接地脚の蹴り出し反力ベクトルを車速に直結！
            if (moveMagnitude > 0.05f && this.footPropulsion != Vec3.ZERO && this.groundedStanceLegCount > 0) {
                Vec3 curMove = this.getDeltaMovement();
                this.setDeltaMovement(this.footPropulsion.x, curMove.y, this.footPropulsion.z);
            } else if (moveMagnitude <= 0.05f) {
                // 停止時: 水平慣性移動を直ちにゼロにしてフットスライドを完全に停止
                Vec3 curMove = this.getDeltaMovement();
                this.setDeltaMovement(0.0, curMove.y, 0.0);
            }
        } else if (jumpPhase == JUMP_CROUCH) {
            // 予備動作: しゃがみ込み溜め (約0.25秒で胴体を低く沈め、脚に力を溜める)
            this.targetBodyYOffset = -0.22f;
            this.bodyYOffset += (this.targetBodyYOffset - this.bodyYOffset) * 0.45f;
            this.bodyPitch += (8.0f - this.bodyPitch) * 0.25f; // わずかに前傾して跳躍姿勢
            this.bodyCollider.update(this);
            this.setDeltaMovement(0.0, 0.0, 0.0);
        } else if (jumpPhase == JUMP_AIRBORNE) {
            // 跳躍・滞空: 胴体沈み込みを解除し、重力と放物線軌道で飛行
            this.targetBodyYOffset = 0.0f;
            this.bodyYOffset += (0.0f - this.bodyYOffset) * 0.35f;
            float airPitch = (float) Mth.clamp(-this.getDeltaMovement().y * 35.0, -18.0, 18.0);
            this.bodyPitch += (airPitch - this.bodyPitch) * 0.25f;
            this.bodyRoll += (0.0f - this.bodyRoll) * 0.25f;
            this.bodyCollider.update(this);
        } else if (jumpPhase == JUMP_LANDING) {
            // 着地吸収: 着地ショックをサスペンション沈み込みで吸収し、通常歩行へ復帰
            this.targetBodyYOffset = -0.18f;
            this.bodyYOffset += (this.targetBodyYOffset - this.bodyYOffset) * 0.45f;
            this.bodyPitch += (0.0f - this.bodyPitch) * 0.30f;
            this.bodyRoll += (0.0f - this.bodyRoll) * 0.30f;
            this.bodyCollider.update(this);
            this.setDeltaMovement(0.0, 0.0, 0.0);
        }

        // 物理移動の実行 (サーバー側のみで実行し、クライアント側でのジッター・二重移動を完全排除)
        if (!this.level().isClientSide()) {
            // 【仕様書 第5項・第7項 準拠】
            // 胴体専用・仮想当たり判定によるブロック衝突解決 & 壁ずりスライド移動
            // Minecraft標準の足元AABBによる段差角への誤衝突を完全にバイパス！
            Vec3 intendedMovement = this.getDeltaMovement();
            Vec3 allowedMovement = this.bodyCollider.collideAndSlide(this.level(), this, intendedMovement);

            // 補正後の確定移動量で位置を更新
            this.setPos(this.getX() + allowedMovement.x, this.getY() + allowedMovement.y, this.getZ() + allowedMovement.z);

            if (jumpPhase == JUMP_AIRBORNE) {
                // 滞空中の着地検知 (下降中に床ストッパーまたは地面に接触した瞬間)
                boolean hitGround = (intendedMovement.y < -0.02 && this.jumpAirTicks >= 4
                        && allowedMovement.y > intendedMovement.y + 0.005);
                if (hitGround) {
                    setJumpPhase(JUMP_LANDING);
                    this.jumpTimer = 5;
                    this.setDeltaMovement(Vec3.ZERO);
                    this.level().playSound(null, this.blockPosition(), SoundEvents.STONE_FALL, SoundSource.NEUTRAL, 0.8f, 0.85f);
                } else {
                    // 滞空中は放物線を維持するため水平減衰を最小限(0.97)にし、Y方向は重力のみで制御
                    this.setDeltaMovement(allowedMovement.x * 0.97, allowedMovement.y, allowedMovement.z * 0.97);
                }
            } else {
                this.setDeltaMovement(allowedMovement.multiply(0.80, 0.75, 0.80));
            }

            // 他エンティティとの判定・視認・右クリック同期のためバウンディングボックスを更新
            this.setBoundingBox(this.makeBoundingBox());
        }

        // 操作キーの入力・実際の相対移動座標・回転方向のテレメトリログ出力 (デバッグモード時のみ 0.25秒間隔)
        if (this.isDebugMode() && moveMagnitude > 0.05f && this.tickCount % 5 == 0) {
            double dx = this.getX() - this.xOld;
            double dy = this.getY() - this.yOld;
            double dz = this.getZ() - this.zOld;

            // 機体正面(LF/RF)基準の相対移動 (前進方向と横移動方向)
            float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
            double cosYaw = Math.cos(yawRad);
            double sinYaw = Math.sin(yawRad);
            double localForward = dx * (-sinYaw) + dz * cosYaw;
            double localStrafe = dx * cosYaw + dz * sinYaw;

            // 回転方向の判定 (yaw減少 -> -yaw増加 -> 左旋回/反時計回り)
            float deltaYaw = Mth.wrapDegrees(this.getYRot() - this.yRotO);
            String turnDir = (deltaYaw < -0.05f) ? "LEFT(左旋回/反時計回り)" : (deltaYaw > 0.05f) ? "RIGHT(右旋回/時計回り)" : "STRAIGHT(直進)";

            // 入力キーの表示
            String keyDesc = String.format("%s%s",
                    fwd > 0.1f ? "W[前進] " : fwd < -0.1f ? "S[後退] " : "",
                    str > 0.1f ? "A[左旋回] " : str < -0.1f ? "D[右旋回] " : "");

            MicroDroneMod.LOGGER.info("[HEXAPOD TELEMETRY] Keys: [{}] (fwd={}, str={}) | RelMove: World(dx={}, dy={}, dz={}), Local(Fwd={}, Str={}) | Rotation: CurrentYaw={}°, DeltaYaw={}° -> {} | ModelRenderYaw={}°",
                    keyDesc.isEmpty() ? "NONE" : keyDesc.trim(),
                    String.format("%.2f", fwd), String.format("%.2f", str),
                    String.format("%.3f", dx), String.format("%.3f", dy), String.format("%.3f", dz),
                    String.format("%.3f", localForward), String.format("%.3f", localStrafe),
                    String.format("%.1f", this.getYRot()), String.format("%.2f", deltaYaw),
                    turnDir,
                    String.format("%.1f", -this.getYRot()));

            if (this.shadowGroundedCount > 0) {
                double shadowSpd = Math.sqrt(this.shadowFootPropulsion.x * this.shadowFootPropulsion.x + this.shadowFootPropulsion.z * this.shadowFootPropulsion.z);
                double actualSpd = Math.sqrt(dx * dx + dz * dz);
                MicroDroneMod.LOGGER.info("[FOOT DRIVE SHADOW] Legs: {}/6 Grounded | ShadowMove: (dx={}, dz={}, spd={}) vs ActualMove: (dx={}, dz={}, spd={}) | Diff={}",
                        this.shadowGroundedCount,
                        String.format("%.3f", this.shadowFootPropulsion.x), String.format("%.3f", this.shadowFootPropulsion.z), String.format("%.3f", shadowSpd),
                        String.format("%.3f", dx), String.format("%.3f", dz), String.format("%.3f", actualSpd),
                        String.format("%.3f", shadowSpd - actualSpd));
            }
        }
    }

    public int getJumpPhase() {
        return this.entityData.get(DATA_JUMP_PHASE);
    }

    private void setJumpPhase(int phase) {
        this.entityData.set(DATA_JUMP_PHASE, phase);
    }

    /**
     * 平地のみでの前方ジャンプ発動条件を厳格判定
     * (4脚以上が水平上面に接地、高低差0.15m以内、車体傾斜10度未満)
     */
    private boolean isOnFlatGroundForJump() {
        int flatGrounded = 0;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (HexapodLeg leg : legs) {
            if (leg != null && leg.isGrounded && leg.isReachable
                    && (leg.terrainInfo == null || !leg.terrainInfo.isWallContact())) {
                flatGrounded++;
                double gy = leg.groundHitPos.y;
                if (gy < minY) minY = gy;
                if (gy > maxY) maxY = gy;
            }
        }
        if (flatGrounded < 4) return false;
        if ((maxY - minY) > 0.15) return false;
        return Math.abs(this.bodyPitch) < 10.0f && Math.abs(this.bodyRoll) < 10.0f;
    }

    /**
     * 平地専用・前方ジャンプ状態機械 (サーバー側権威)
     * 1-B: ハエトリグモ風大跳躍 (高さ約1.8ブロック / 前方約4.5ブロック)
     * 2-A: 約0.25秒(5tick)のしゃがみ込み溜め付き
     */
    private void updateJumpStateMachine() {
        int phase = getJumpPhase();

        if (phase == JUMP_NONE) {
            if (this.jumpCooldown > 0) {
                this.jumpCooldown--;
            }
            boolean hasPower = !isPiloted() || (hasBattery() && getBatteryRemaining() > 0);
            if (this.inputJump && this.jumpCooldown <= 0 && hasPower && isOnFlatGroundForJump()) {
                setJumpPhase(JUMP_CROUCH);
                this.jumpTimer = 5; // 約0.25秒のしゃがみ込み溜め
            }
        } else if (phase == JUMP_CROUCH) {
            this.jumpTimer--;
            if (this.jumpTimer <= 0) {
                // 溜め完了 ➜ 正面(Yaw)方向へハエトリグモ風の大跳躍初速を付与！
                setJumpPhase(JUMP_AIRBORNE);
                this.jumpAirTicks = 0;
                float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
                double launchFwd = 0.40; // 前方飛距離 約4.5ブロック
                double launchUp = 0.50;  // 到達高さ 約1.8ブロック
                double vx = -Math.sin(yawRad) * launchFwd;
                double vz = Math.cos(yawRad) * launchFwd;
                this.setDeltaMovement(vx, launchUp, vz);
                this.level().playSound(null, this.blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.NEUTRAL, 0.75f, 1.35f);
            }
        } else if (phase == JUMP_AIRBORNE) {
            this.jumpAirTicks++;
            Vec3 cur = this.getDeltaMovement();
            double nextVy = Math.max(cur.y - 0.08, -1.2); // Minecraft標準の自然重力
            this.setDeltaMovement(cur.x, nextVy, cur.z);

            // 高所から飛び出して3秒以上落ち続ける場合は通常の自由落下へ安全移行
            if (this.jumpAirTicks > 60) {
                setJumpPhase(JUMP_NONE);
                this.jumpCooldown = 10;
            }
        } else if (phase == JUMP_LANDING) {
            this.jumpTimer--;
            if (this.jumpTimer <= 0) {
                setJumpPhase(JUMP_NONE);
                this.jumpCooldown = 12; // 着地後 0.6秒クールダウン
            }
        }
    }

    /**
     * 接地している脚の平均接地Y座標および左右・前後の傾斜に基づいて車体姿勢・高さを安定化
     * (第6段階: AdaptiveBodyStabilizer 統合)
     * setPosによるパケットテレポートワープを完全排除し、move()の速度ベクトルで滑らかに追従
     */
    private void applyBodyHeightSuspension() {
        AdaptiveBodyStabilizer.BodyPose pose = AdaptiveBodyStabilizer.calculateAdaptivePose(legs, this.position());
        this.targetBodyRoll = pose.rollDeg();
        this.targetBodyPitch = pose.pitchDeg();

        // ロール・ピッチ角の滑らかな補間 (Lerp)
        this.bodyRoll += (this.targetBodyRoll - this.bodyRoll) * 0.20f;
        this.bodyPitch += (this.targetBodyPitch - this.bodyPitch) * 0.20f;

        // 水平上面を捉えている接地脚の有無を判定 (空中滞空または崖からの自由落下)
        boolean isAirborne = (pose.maxGroundY() == Double.NEGATIVE_INFINITY) || (this.groundedStanceLegCount < 2);

        Vec3 cur = this.getDeltaMovement();

        if (isAirborne) {
            // 【高所・空中からの自然な自由落下】
            // サスペンションを解除し、Minecraft標準の自然重力 (-0.08m/tick) で滑らかに落下
            double fallVy = Math.max(cur.y - 0.08, -1.2);
            this.setDeltaMovement(cur.x, fallVy, cur.z);
            this.targetBodyYOffset = 0.0f;
            this.bodyYOffset += (0.0f - this.bodyYOffset) * 0.20f;
            return;
        }

        // 仮想エアサスペンション: 高さ差分に応じた滑らかな垂直速度をmove直前に付与
        double targetBodyY = pose.targetCenterY();
        double currentY = this.getY();
        double diffY = targetBodyY - currentY;

        // 【適応可変車高サスペンション制御 (Adaptive Variable Body Droop)】
        // 1. 腹下クリアランスの動的保護:
        //    沈み込みすぎるとボディがブロック上面・角に接触し密着してしまうため、
        //    最高接地点(ブロック上面)から最低でも +0.30m 以上の腹下隙間を維持できるよう動的リミットを算出。
        double clearanceLimit = 0.0;
        if (pose.maxGroundY() > Double.NEGATIVE_INFINITY) {
            double distToHighest = (currentY + 0.62) - pose.maxGroundY();
            clearanceLimit = distToHighest - 0.30;
            if (clearanceLimit > 0.0) clearanceLimit = 0.0;
        }

        // 2. 適応可変沈み込み目標値:
        //    段差乗り上げ時も過度な沈み込みを抑制し(最大でも-0.22m)、クリアランスと地面接地を両立。
        double maxAllowableDroop = Math.max(-0.22, clearanceLimit);
        this.targetBodyYOffset = (float) Mth.clamp(diffY * 0.45, maxAllowableDroop, 0.05);
        if (Math.abs(this.targetBodyYOffset - this.bodyYOffset) < 0.003f) {
            this.bodyYOffset = this.targetBodyYOffset;
        } else {
            this.bodyYOffset += (this.targetBodyYOffset - this.bodyYOffset) * 0.20f;
        }

        // 仮想エアサスペンション: PD臨界減衰制御 (Proportional-Derivative Damped Suspension)
        // P項(バネ復元力)に加え、D項(現在の垂直速度を抑制する強力なダンパー)を導入し、
        // オーバーシュートによる上下自励振動(チャタリング)を完全に停止・ピタッと静止させる。
        if (Math.abs(diffY) <= 0.015) {
            // 目標車高との差が1.5cm以内の場合: 垂直速度を完全停止してオシレーションを根絶
            this.setDeltaMovement(cur.x, 0.0, cur.z);
        } else if (Math.abs(diffY) < 1.4) {
            // P項: 差分に応じた滑らかな復元速度 (段差登坂時はより力強く追従)
            double pSpeed = diffY * 0.32;
            // D項: 現在の速度に逆らう強力なダンパーブレーキ (減衰比 0.45)
            double dForce = -cur.y * 0.45;
            double springSpeed = pSpeed + dForce;

            // 【1. 壁登り・空中スタック防止リミッター (保護対策 #1: 1ブロック登坂保護付き)】
            // 胴体が壁に接触している時は壁登りを物理遮断するが、前方に登破可能な1ブロック段差(<=1.05m)を
            // 脚が捉えている正常な登坂中は誤発動させない
            if (this.bodyCollider.isColliding()) {
                boolean climbingValidStep = false;
                for (HexapodLeg leg : legs) {
                    if (leg != null && leg.terrainInfo != null && leg.terrainInfo.hasObstacleAhead()) {
                        double h = leg.terrainInfo.stepHeight();
                        if (h > 0.05 && h <= 1.05) {
                            climbingValidStep = true;
                            break;
                        }
                    }
                }
                if (!climbingValidStep) {
                    springSpeed = Math.min(springSpeed, 0.04);
                }
            }

            // 【2. 脚の幾何学的リーチ上限リミッター (宙吊り防止)】
            // 車体が最高接地点から0.40m以上高く離れた場合はこれ以上の上昇を完全に禁止
            if (pose.maxGroundY() > Double.NEGATIVE_INFINITY && (currentY - pose.maxGroundY()) > 0.40) {
                springSpeed = Math.min(springSpeed, 0.0);
            }

            // 【3. 1ブロック段差登坂時の力強い引き上げ許容】
            springSpeed = Mth.clamp(springSpeed, -0.25, 0.24);
            this.setDeltaMovement(cur.x, springSpeed, cur.z);
        }
    }

    /**
     * 各脚のモデルオフセットに基づきワールド座標を計算し、地面レイキャストを実行
     */
    private void updateLegPhysicsAndRaycasts() {
        // モデルの描画回転行列 (Axis.YP.rotationDegrees(180.0F - yRot)) と100%同一の正面合わせ基準を使用
        Matrix4f rotMat = new Matrix4f().rotate(Axis.YP.rotationDegrees(180.0F - this.getYRot()));

        Vec3 bodyPos = this.position();

        // Blockbenchモデルのスケール換算 (1ブロック = 16ユニット)
        final double BLOCK_SCALE = 1.0 / 16.0;

        float fwd = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_FORWARD) : this.inputForward;
        float str = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_STEER) : this.inputSteer;
        boolean isMoving = Math.max(Math.abs(fwd), Math.abs(str)) > 0.05f;

        for (HexapodLeg leg : legs) {
            LegType type = leg.getType();

            // =========================================================================
            // 【単一パイプライン STEP 1】歩行サイクル & 目標足先位置 (マスター座標) の算出
            // =========================================================================
            Vec3 restTipLocal = type.getInitialTipRestPos();
            Vec3 hipLocal = type.getInitialHipPos();

            HexapodGait.StepResult step;
            if (getTestStep() > 0) {
                // テスト手順 (ステップ1〜9) の動作: 対象脚のみサイン波で上下・前後に稼働
                if (isLegActiveInTest(type)) {
                    double time = this.tickCount * 0.15;
                    double zOff = Math.sin(time) * 0.25;
                    double yOff = Math.max(0, Math.cos(time) * 0.20);
                    step = new HexapodGait.StepResult(new Vec3(0, yOff, zOff), LegState.SWING);
                } else {
                    step = new HexapodGait.StepResult(Vec3.ZERO, LegState.STANCE);
                }
            } else if (isIkTestMode() && type == LegType.LF) {
                double time = this.tickCount * 0.15;
                double zOff = Math.sin(time) * 0.25;
                double yOff = Math.max(0, Math.cos(time) * 0.20);
                step = new HexapodGait.StepResult(new Vec3(0, yOff, zOff), LegState.SWING);
            } else if (isMoving) {
                leg.isStanceLocked = false;
                leg.lockedStanceWorldPos = null;
                GaitMode mode = getGaitMode();
                // 第5段階 & 第7段階: 障害物・段差高さとADAPTIVEブレンド比率を渡し、滑らかな自律適応歩行を実行
                double obsHeight = (leg.terrainInfo != null && leg.terrainInfo.hasObstacleAhead()) ? leg.terrainInfo.stepHeight() : 0.0;
                step = HexapodGait.calculateFootStep(type, this.walkPhase, fwd, str, mode, obsHeight, this.adaptiveBlend);
            } else {
                step = new HexapodGait.StepResult(Vec3.ZERO, LegState.STANCE);
            }
            leg.state = step.state();
            leg.isReachable = true;

            // 足先マスター目標ローカル座標 (Blockbench公称レスト位置 + 歩行オフセット)
            // 進行方向マトリクス(180度正面合わせ)と連動し、前進時に足先が前方に正しくスイングするよう符号を整合
            Vec3 stepOffset = new Vec3(step.localOffset().x, step.localOffset().y, -step.localOffset().z);

            // 高低差による自動ワイドスタンス展開 (低ければ低いほど、遠くの地面へ外開きに力強く展開！)
            // 18度などの壊れやすい閾値条件を撤廃し、高低差に応じた連続的・幾何学的な外開き展開
            double lastGroundY = leg.isGrounded ? (leg.groundHitPos.y - bodyPos.y) : 0.0;
            double dropDepth = Math.max(0.0, -lastGroundY);
            double autoSpreadX = 0.0;
            if (dropDepth > 0.15 && lastGroundY < -0.15) {
                // 深さに応じて外側へ滑らかに展開 (0.15m差で+0.20m、1.0m差で最大+0.55m外側へ展開)
                double spreadAmount = Mth.clamp(dropDepth * 0.52, 0.0, 0.55);
                autoSpreadX = type.isLeftSide() ? -spreadAmount : spreadAmount;
            } else if (lastGroundY >= 0.0) {
                // 山側(ブロック上面): ブロックの角から外側へ滑り落ちないよう、初期公称スタンスで安定接地
                autoSpreadX = 0.0;
            }
            Vec3 targetTipLocal = restTipLocal.add(stepOffset).add(autoSpreadX, 0, 0);

            // ワールド足場ロック機構 (Stance Foot Locking: 停止時も外開きスタンスを完全保証 & ジッター完全排除)
            if (!isMoving && getTestStep() == 0 && !isIkTestMode()) {
                // 静止時は車体ローカルの前後位置(Z)を公称レスト位置(restTipLocal.z)に厳格固定！
                // 逆変換による浮動小数点誤差ジッターを完全排除し、HipYawを0度にビタッと固定
                double targetX = restTipLocal.x + autoSpreadX;
                double targetZ = restTipLocal.z;
                targetTipLocal = new Vec3(targetX, targetTipLocal.y, targetZ);
                stepOffset = new Vec3(autoSpreadX, 0, 0);
                leg.isStanceLocked = true;
                leg.lockedStanceWorldPos = null;
            } else if (leg.lockedStanceWorldPos != null) {
                Vec3 lockedLocal = transformWorldToLocal(bodyPos, leg.lockedStanceWorldPos, rotMat);
                double distSq = Math.pow(lockedLocal.x - hipLocal.x, 2) + Math.pow(lockedLocal.z - hipLocal.z, 2);
                if (distSq <= 1.55 * 1.55 && Math.abs(lockedLocal.z - restTipLocal.z) <= 0.45) {
                    double targetX = restTipLocal.x + autoSpreadX;
                    targetTipLocal = new Vec3(targetX, lockedLocal.y, lockedLocal.z);
                    stepOffset = new Vec3(autoSpreadX, 0, -(targetTipLocal.z - restTipLocal.z));
                    leg.isStanceLocked = true;
                } else {
                    leg.isStanceLocked = false;
                    leg.lockedStanceWorldPos = null;
                }
            }

            // =========================================================================
            // 【単一パイプライン STEP 2】レイキャストによる地形情報取得 (Hipから足先への3D走査 & 下方向走査)
            // =========================================================================
            Vec3 hipWorldPos = transformLocalToWorld(bodyPos, hipLocal.x, hipLocal.y, hipLocal.z, rotMat);
            // チャタリング防止: 外開きワイドスタンスが反映された理想足先位置に向かってレイキャストを照射
            // (これにより、ブロック側面をスルーして遠くの草ブロックに直接照射される！)
            Vec3 idealTipLocal = restTipLocal.add(stepOffset).add(autoSpreadX, 0, 0);
            Vec3 idealTipWorld = transformLocalToWorld(bodyPos, idealTipLocal.x, idealTipLocal.y, idealTipLocal.z, rotMat);
            Vec3 targetTipWorld = transformLocalToWorld(bodyPos, targetTipLocal.x, targetTipLocal.y, targetTipLocal.z, rotMat);

            // 操作入力に基づく意図された進行方向ベクトル (静止時でもW/S入力があれば即座に前方段差スキャンを作動)
            Vec3 moveDir;
            if (Math.abs(fwd) > 0.05f) {
                float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
                double fwdX = -Math.sin(yawRad) * fwd;
                double fwdZ = Math.cos(yawRad) * fwd;
                moveDir = new Vec3(fwdX, this.getDeltaMovement().y, fwdZ);
            } else {
                moveDir = this.getDeltaMovement();
            }

            // 地形認識 (TerrainAnalyzer: 空間3Dレイキャストによる壁面突っ張り検知 & 足先仮想球体めり込み防止)
            TerrainResult terrain = TerrainAnalyzer.analyzeFootTerrain(this.level(), this, hipWorldPos, idealTipWorld, moveDir);
            leg.terrainInfo = terrain;

            // 足場候補探索 (FootPlacementPlanner)
            FootPlacementPlanner.PlanResult plan = FootPlacementPlanner.planFootstep(this.level(), this, leg, targetTipWorld, moveDir);
            leg.plannedFootPos = plan.chosenFootPos();
            leg.candidates = plan.candidates();

            if (terrain.isWallContact()) {
                // 壁面突っ張り接地 (ブロック垂直側面への衝突・めり込み防止スナップ)
                leg.groundHitPos = terrain.hitPos();
                leg.isGrounded = true;
                // 足先ローカル目標を壁面表面位置へ補正
                targetTipLocal = transformWorldToLocal(bodyPos, terrain.hitPos(), rotMat);
            } else if (terrain.isWalkable()) {
                leg.groundHitPos = terrain.hitPos();
                leg.isGrounded = true;
            } else if (terrain.hitPos() != null && terrain.hitPos() != Vec3.ZERO) {
                leg.groundHitPos = terrain.hitPos();
                leg.isGrounded = true;
            } else {
                leg.groundHitPos = targetTipWorld.subtract(0, 2.5, 0);
                leg.isGrounded = false;
            }

            // =========================================================================
            // 【単一パイプライン STEP 3】物理情報への変換 & サスペンション接地適応 (自然な幾何学IK)
            // =========================================================================
            double groundLocalY = leg.isGrounded ? (leg.groundHitPos.y - bodyPos.y) : targetTipLocal.y;
            if (leg.state == LegState.STANCE && leg.isGrounded) {
                // 接地中 (STANCE): 地面の凹凸に合わせて足先高さを密着追従 (関節の無理なねじれを完全排除)
                targetTipLocal = new Vec3(targetTipLocal.x, groundLocalY, targetTipLocal.z);

                // ワールド足場ロックの記憶・更新 (停止時にこの接地点を踏みしめ続ける)
                if (leg.groundHitPos != null && leg.groundHitPos != Vec3.ZERO) {
                    leg.lockedStanceWorldPos = leg.groundHitPos;
                }
            } else if (leg.state == LegState.SWING) {
                // スイング相 (SWING): ロック解除し、前方へ弧を描いて自然にスイング
                leg.lockedStanceWorldPos = null;
                leg.isStanceLocked = false;
            }

            // =========================================================================
            // 【単一パイプライン STEP 4】IK (逆運動学) & 関節目標角度の算出
            // =========================================================================
            // レイキャスト目標足先 (targetTipLocal) と100%同一のオフセット値から関節角度を算出
            double zStroke = stepOffset.z;
            float swingYaw = (float) (zStroke / (HexapodGait.DEFAULT_STEP_LENGTH * 0.5) * 30.0); // スイング角度を±30度に拡大し、ダイナミックな歩行アニメーションを実現
            leg.targetHipYaw = type.isLeftSide() ? swingYaw : -swingYaw;

            // 高低差・外側展開量(xSpread)に応じたHipYaw外開き適応 (モデルボーンと目標足先を完全に合致！)
            double xSpread = Math.abs(targetTipLocal.x) - Math.abs(restTipLocal.x);
            if (xSpread > 0.03) {
                // 外開き量に比例してHipYawを力強くハの字展開 (最大約35度外開き)
                float spreadAngle = (float) (Mth.clamp(xSpread, 0.0, 0.60) * 65.0);
                if (type.getPosition() == LegType.LegPosition.FRONT) {
                    // 前脚: 外側前方へガバッと開く (左前=+, 右前=-)
                    leg.targetHipYaw += (type.isLeftSide() ? spreadAngle : -spreadAngle);
                } else if (type.getPosition() == LegType.LegPosition.REAR) {
                    // 後脚: 外側後方へガバッと開く (左後=-, 右後=+)
                    leg.targetHipYaw -= (type.isLeftSide() ? spreadAngle : -spreadAngle);
                } else {
                    // 中脚: 外側真横へ大きく突っ張る
                    leg.targetHipYaw += (type.isLeftSide() ? (spreadAngle * 0.45f) : -(spreadAngle * 0.45f));
                }
            }

            // 安全リミッター: ハの字初期角(±30度) + 外開き展開角(±35度)がフルに発揮できるようクランプを±65度へ拡大
            leg.targetHipYaw = Mth.clamp(leg.targetHipYaw, -65.0f, 65.0f);

            double yLift = step.localOffset().y;
            float liftPitch = (float) (yLift / HexapodGait.DEFAULT_STEP_HEIGHT * 25.0);
            if (leg.state == LegState.STANCE && leg.isGrounded) {
                // 残差サスペンション方式: 車体ボディのロール・ピッチ傾斜による幾何学的足先高さを正確に差し引き、
                // 車体が傾いた後に残るわずかな凹凸 (残差) のみを変位吸収 (二重補正・めり込みの完全解消)
                double nominalGroundY = 0.0; // Blockbenchモデルの足先公称接地Yは0.0 (足元基準)
                // 車体中心から足先までの実際の幾何学的アーム長 (全幅約1.18m, 前後約0.75m)
                double rollOffsetY = (type.isLeftSide() ? -1.0 : 1.0) * Math.sin(this.bodyRoll * Mth.DEG_TO_RAD) * 1.15;
                double pitchOffsetY = (type.getPosition() == LegType.LegPosition.FRONT ? 1.0 : (type.getPosition() == LegType.LegPosition.REAR ? -1.0 : 0.0))
                        * Math.sin(this.bodyPitch * Mth.DEG_TO_RAD) * 0.75;
                // 車体自体の沈み込み(bodyYOffset)を考慮: ボディが下がった分、地面はボディに対して相対的に高くなる
                double expectedLocalGroundY = nominalGroundY + rollOffsetY + pitchOffsetY - this.bodyYOffset;
                double residualY = groundLocalY - expectedLocalGroundY;

                // 残差屈伸: 段差に応じたストローク
                float pitchAdjust = (float) (residualY * 32.0);

                if (terrain.isWallContact()) {
                    // 壁面突っ張り接地 (Climbing Bracing: ブロック垂直壁面を押し出して車体を支える)
                    leg.targetUpperPitch = Math.max(pitchAdjust, 8.0f);
                    leg.targetLowerPitch = -15.0f;
                } else if (lastGroundY >= 0.0) {
                    // 【山側ブロック上面接地 (フルブロック / ハーフブロック)】
                    // 上下ともに破綻しない自然な可動域バランス:
                    // 1. 上方向(-35度): 高段差で膝をしなやかに曲げて車体へのめり込み・跳ね上がりを防止
                    // 2. 下方向(+38度): 車体が前上がり等で傾いた際、膝下をしっかり伸ばしてブロック上面に密着接地
                    leg.targetUpperPitch = (float) Mth.clamp(pitchAdjust * 0.45f + 2.0f, -12.0f, 32.0f);
                    leg.targetLowerPitch = (float) Mth.clamp(-pitchAdjust * 0.45f - 8.0f, -35.0f, 38.0f);
                } else if (dropDepth > 0.15 && lastGroundY < -0.15) {
                    // 【谷側ワイドスタンス踏ん張り (草ブロック等の低い地面)】
                    // 車体より明らかに低い地面にいる脚のみが外側へ力強くハの字突っ張り！
                    // 1. 太もも(Upper)の外側張り出し維持 (水平〜斜め35度キープ)
                    leg.targetUpperPitch = (float) Mth.clamp(pitchAdjust * 0.15f + 6.0f, 2.0f, 18.0f);
                    // 2. 膝下(Lower)を外側斜め下へピーンと最大65度まで力強く伸ばす！
                    leg.targetLowerPitch = (float) Mth.clamp(-residualY * 46.0 + 16.0, 30.0, 65.0);
                } else {
                    // 平坦地 (通常の接地屈伸)
                    leg.targetUpperPitch = Mth.clamp(pitchAdjust, -25.0f, 25.0f);
                    leg.targetLowerPitch = -pitchAdjust * 0.5f;
                }
            } else {
                // 遊脚スイング時の足上げピッチ (段差走破リフト対応・力強い跨ぎ越し)
                float clampedPitch = Mth.clamp(liftPitch, -60.0f, 60.0f);
                leg.targetUpperPitch = clampedPitch;
                leg.targetLowerPitch = -clampedPitch * 0.85f;
            }

            // 跳躍滞空中のハエトリグモ風ジャンプポーズ (前脚を前方へ伸ばし、後脚を後方へ蹴り伸ばす)
            if (getJumpPhase() == JUMP_AIRBORNE) {
                if (type.getPosition() == LegType.LegPosition.FRONT) {
                    leg.targetHipYaw = type.isLeftSide() ? -22.0f : 22.0f;
                    leg.targetUpperPitch = 28.0f;
                    leg.targetLowerPitch = -22.0f;
                } else if (type.getPosition() == LegType.LegPosition.REAR) {
                    leg.targetHipYaw = type.isLeftSide() ? 22.0f : -22.0f;
                    leg.targetUpperPitch = -14.0f;
                    leg.targetLowerPitch = 36.0f;
                } else {
                    leg.targetHipYaw = 0.0f;
                    leg.targetUpperPitch = 14.0f;
                    leg.targetLowerPitch = -14.0f;
                }
            }

            // モデル描画側へ100%同一の関節目標角度を完全同期
            leg.targetModelHipYaw = leg.targetHipYaw;
            leg.targetModelUpperPitch = leg.targetUpperPitch;
            leg.targetModelLowerPitch = leg.targetLowerPitch;

            // 滑らかな関節角度の補間 (Lerp & デッドゾーンによる微小振動ゼロ化)
            // 描画partialTick補間用の前tick角度を保存 (車体のyRotOとフレーム同期して地面スリップを解消)
            leg.hipYawO = leg.currentHipYaw;
            // 移動中の接地脚(STANCE)は地面上の足先ズレを防ぐためHipYawの追従遅延を最小化
            float hipLerp = (isMoving && leg.state == LegState.STANCE && leg.isGrounded) ? 0.85f : 0.35f;
            leg.currentHipYaw = approachAngle(leg.currentHipYaw, leg.targetHipYaw, hipLerp, 0.05f);
            leg.currentUpperPitch = approachAngle(leg.currentUpperPitch, leg.targetUpperPitch, 0.35f, 0.05f);
            leg.currentLowerPitch = approachAngle(leg.currentLowerPitch, leg.targetLowerPitch, 0.35f, 0.05f);

            leg.modelHipYaw = approachAngle(leg.modelHipYaw, leg.targetModelHipYaw, hipLerp, 0.05f);
            leg.modelUpperPitch = approachAngle(leg.modelUpperPitch, leg.targetModelUpperPitch, 0.35f, 0.05f);
            leg.modelLowerPitch = approachAngle(leg.modelLowerPitch, leg.targetModelLowerPitch, 0.35f, 0.05f);

            // =========================================================================
            // 【単一パイプライン STEP 5】関節チェーン座標 & デバッグ描画・レイキャスト始点確定
            // =========================================================================
            leg.localHipPos = hipLocal;
            leg.localTipPos = targetTipLocal;

            // Upper / Lower 関節の自然な補間配置 (HipからTipへの骨格チェーン)
            Vec3 hipToTip = targetTipLocal.subtract(hipLocal);
            double midY = Math.max(hipLocal.y, targetTipLocal.y) + (0.25 * BLOCK_SCALE * 16.0);
            leg.localUpperPos = hipLocal.add(hipToTip.x * 0.25, 0.0, hipToTip.z * 0.25);
            leg.localLowerPos = hipLocal.add(hipToTip.x * 0.65, (targetTipLocal.y - hipLocal.y) * 0.5 + 0.15, hipToTip.z * 0.65);

            // ワールド座標への完全合致変換
            leg.worldHipPos = transformLocalToWorld(bodyPos, leg.localHipPos.x, leg.localHipPos.y, leg.localHipPos.z, rotMat);
            leg.worldUpperPos = transformLocalToWorld(bodyPos, leg.localUpperPos.x, leg.localUpperPos.y, leg.localUpperPos.z, rotMat);
            leg.worldLowerPos = transformLocalToWorld(bodyPos, leg.localLowerPos.x, leg.localLowerPos.y, leg.localLowerPos.z, rotMat);
            leg.worldTipPos = targetTipWorld;

            // レイキャスト探索線の始点・終点
            double castX = leg.worldTipPos.x;
            double castZ = leg.worldTipPos.z;
            double startY = leg.worldHipPos.y + 0.8;
            leg.raycastStart = new Vec3(castX, startY, castZ);
            leg.raycastEnd = new Vec3(castX, startY - 3.3, castZ);
        }

        // =========================================================================
        // 【脚主導移動 Step 1〜3】接地支持率に基づく推進力ベクトル & 実ストローク駆動型旋回の算出
        // (左右別の接地脚平均から純粋な差動旋回成分を抽出し、Tripodの2対1偏りによるガクつきを完全解消)
        // =========================================================================
        int groundedCount = 0;
        float leftHipDeltaSum = 0.0f;
        int leftValidCount = 0;
        float rightHipDeltaSum = 0.0f;
        int rightValidCount = 0;

        for (HexapodLeg leg : legs) {
            boolean isGroundedStance = (leg.state == LegState.STANCE && leg.isGrounded);
            if (isGroundedStance) {
                groundedCount++;
                // 前tickから継続して接地STANCEしている脚のみ、実際の股関節スイング変化量(ΔHipYaw)を左右別に集計
                // (SWING→STANCE着地直後の1tick目ジャンプを除外し、純粋な地面蹴り出し量のみを抽出)
                if (leg.wasGroundedStance) {
                    float deltaHipYaw = leg.currentHipYaw - leg.prevHipYaw;
                    if (Math.abs(deltaHipYaw) < 20.0f) {
                        if (leg.getType().isLeftSide()) {
                            leftHipDeltaSum += deltaHipYaw;
                            leftValidCount++;
                        } else {
                            rightHipDeltaSum += deltaHipYaw;
                            rightValidCount++;
                        }
                    }
                }
            }
            leg.prevHipYaw = leg.currentHipYaw;
            leg.wasGroundedStance = isGroundedStance;
        }
        this.groundedStanceLegCount = groundedCount;
        this.shadowGroundedCount = groundedCount;

        // 期待支持脚数 (Tripod=3脚, Wave=5脚)
        float expectedStanceCount = Mth.lerp(this.adaptiveBlend, 3.0f, 5.0f);
        float supportRatio = Math.min(1.0f, (float) groundedCount / expectedStanceCount);

        // 1. 実ストローク駆動型 前進・後退推進力 (Actual Hip-Stroke Driven Forward Propulsion):
        // 左脚平均と右脚平均の差/2をとることで、旋回成分(左右同符号)を相殺し純粋な前後進成分のみを抽出
        // 3Dモデルの脚実寸長 (L_leg ≈ 0.72m) から地面を蹴った実距離を算出し、S字旋回半径を100%幾何学一致させる
        if (Math.abs(fwd) > 0.05f && (leftValidCount > 0 || rightValidCount > 0)) {
            float effectiveFwdHipDelta;
            if (leftValidCount > 0 && rightValidCount > 0) {
                float avgLeft = leftHipDeltaSum / leftValidCount;
                float avgRight = rightHipDeltaSum / rightValidCount;
                effectiveFwdHipDelta = (avgLeft - avgRight) * 0.5f;
            } else {
                effectiveFwdHipDelta = (leftValidCount > 0)
                        ? (leftHipDeltaSum / leftValidCount)
                        : -(rightHipDeltaSum / rightValidCount);
            }

            final double EFFECTIVE_LEG_LENGTH = 0.72; // 3Dモデル実寸脚長 (Hip〜Tip: 中脚0.69m, 前後脚0.77mの平均)
            double rawSpeed = (effectiveFwdHipDelta * Mth.DEG_TO_RAD) * EFFECTIVE_LEG_LENGTH * supportRatio;

            // 入力方向と一致する推進成分のみを採用 (切り替わりノイズによる逆走を遮断)
            if ((fwd > 0 && rawSpeed > 0) || (fwd < 0 && rawSpeed < 0)) {
                double speed = Mth.clamp(rawSpeed, -0.25, 0.25);
                float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
                double mx = -Math.sin(yawRad) * speed;
                double mz = Math.cos(yawRad) * speed;
                this.footPropulsion = new Vec3(mx, 0.0, mz);
                this.shadowFootPropulsion = this.footPropulsion;
            } else {
                this.footPropulsion = Vec3.ZERO;
                this.shadowFootPropulsion = Vec3.ZERO;
            }
        } else {
            this.footPropulsion = Vec3.ZERO;
            this.shadowFootPropulsion = Vec3.ZERO;
        }

        // 2. 実ストローク駆動型旋回 (左右差動平均):
        // 左脚平均と右脚平均の和/2をとることで、前進成分(左右逆符号)を相殺し純粋な旋回成分のみを抽出
        // Tripodの「左2右1 / 左1右2」の半歩ごとの偏りによる3倍ガクつきを数学的に完全解消
        if (Math.abs(str) > 0.05f && (leftValidCount > 0 || rightValidCount > 0)) {
            float effectiveTurnHipDelta;
            if (leftValidCount > 0 && rightValidCount > 0) {
                float avgLeft = leftHipDeltaSum / leftValidCount;
                float avgRight = rightHipDeltaSum / rightValidCount;
                effectiveTurnHipDelta = (avgLeft + avgRight) * 0.5f;
            } else if (Math.abs(fwd) <= 0.05f) {
                // その場旋回時の片側フォールバック
                effectiveTurnHipDelta = (leftValidCount > 0) ? (leftHipDeltaSum / leftValidCount) : (rightHipDeltaSum / rightValidCount);
            } else {
                effectiveTurnHipDelta = 0.0f;
            }

            final float LEG_TO_BODY_YAW_RATIO = 0.57f; // 実寸幾何学比 (中脚0.69/1.19=0.58, 前後脚0.77/1.42=0.54)
            float rawYawDelta = -effectiveTurnHipDelta * LEG_TO_BODY_YAW_RATIO * supportRatio;

            // 入力方向と一致する推進成分のみを採用 (逆方向のノイズを遮断)
            if ((str > 0 && rawYawDelta > 0) || (str < 0 && rawYawDelta < 0)) {
                this.footDrivenYawDelta = Mth.clamp(rawYawDelta, -8.5f, 8.5f);
            } else {
                this.footDrivenYawDelta = 0.0f;
            }
        } else {
            this.footDrivenYawDelta = 0.0f;
        }
        this.prevRotMat = new Matrix4f(rotMat);

        // デバッグモード中、またはテストステップ動作中に1秒ごと(20tick)に診断ログをサーバーコンソールへ出力 (ログ重複防止)
        if (!this.level().isClientSide() && (isDebugMode() || getTestStep() > 0) && this.tickCount % 20 == 0) {
            logLegRaycastDiagnostic(null);
        }
    }

    private Vec3 transformLocalToWorld(Vec3 origin, double lx, double ly, double lz, Matrix4f rotMat) {
        Vector3f v = new Vector3f((float) lx, (float) ly, (float) lz);
        rotMat.transformPosition(v);
        return new Vec3(origin.x + v.x, origin.y + v.y, origin.z + v.z);
    }

    private Vec3 transformLocalDeltaToWorld(double lx, double ly, double lz, Matrix4f rotMat) {
        if (rotMat == null) return new Vec3(lx, ly, lz);
        Vector3f v = new Vector3f((float) lx, (float) ly, (float) lz);
        rotMat.transformPosition(v);
        return new Vec3(v.x, v.y, v.z);
    }

    private Vec3 transformWorldToLocal(Vec3 origin, Vec3 worldPos, Matrix4f rotMat) {
        Matrix4f inv = new Matrix4f(rotMat).invert();
        Vector3f v = new Vector3f((float) (worldPos.x - origin.x), (float) (worldPos.y - origin.y), (float) (worldPos.z - origin.z));
        inv.transformPosition(v);
        return new Vec3(v.x, v.y, v.z);
    }

    public boolean isMoving() {
        float f = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_FORWARD) : this.inputForward;
        float s = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_STEER) : this.inputSteer;
        return Math.max(Math.abs(f), Math.abs(s)) > 0.05f;
    }

    private static float approachAngle(float current, float target, float speed, float deadzone) {
        float diff = target - current;
        if (Math.abs(diff) < deadzone) {
            return target;
        }
        return current + diff * speed;
    }

    // -------------------------------------------------------------
    // RcControllable 実装 (プロポ操縦)
    // -------------------------------------------------------------
    @Override
    public boolean isPiloted() {
        return this.pilotUUID != null;
    }

    @Override
    public boolean isPilotedBy(ServerPlayer player) {
        return player != null && player.getUUID().equals(this.pilotUUID);
    }

    @Override
    public UUID getPilotUUID() {
        return this.pilotUUID;
    }

    @Override
    public boolean startPiloting(ServerPlayer player) {
        if (this.pilotUUID != null) return false;
        boolean creative = player.getAbilities().instabuild;
        if (!creative && (!hasBattery() || getBatteryRemaining() <= 0)) {
            player.sendSystemMessage(Component.translatable("message.microdrone.no_battery"));
            return false;
        }

        this.pilotUUID = player.getUUID();
        this.entityData.set(DATA_PILOT_UUID, this.pilotUUID.toString());
        this.startX = player.getX();
        this.startY = player.getY();
        this.startZ = player.getZ();

        RcVehicleManager.registerPiloting(this.pilotUUID, this);
        PacketDistributor.sendToPlayer(player, new DronePilotStatePayload(this.getId(), true, startX, startY, startZ));
        level().playSound(null, blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.8f, 1.5f);
        return true;
    }

    @Override
    public void stopPiloting(ServerPlayer player) {
        if (this.pilotUUID == null) return;
        UUID oldPilotUUID = this.pilotUUID;
        this.pilotUUID = null;
        this.entityData.set(DATA_PILOT_UUID, "");

        RcVehicleManager.unregisterPiloting(oldPilotUUID);

        if (player != null) {
            PacketDistributor.sendToPlayer(player, new DronePilotStatePayload(-1, false, 0, 0, 0));
        }

        this.inputForward = 0.0f;
        this.inputSteer = 0.0f;
        this.setDeltaMovement(Vec3.ZERO);
    }

    public void loadPartsFromItem(ItemStack stack, net.minecraft.core.HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty()) return;
        net.minecraft.world.item.component.CustomData customData = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (customData == null) return;
        CompoundTag tag = customData.copyTag();
        if (tag.contains("InstalledBattery")) {
            this.installedBattery = ItemStack.parseOptional(registries, tag.getCompound("InstalledBattery"));
        } else {
            this.installedBattery = ItemStack.EMPTY;
        }
        if (tag.contains("InstalledMotor")) {
            this.installedMotor = ItemStack.parseOptional(registries, tag.getCompound("InstalledMotor"));
        } else {
            this.installedMotor = ItemStack.EMPTY;
        }
        updateBatterySyncData();
        int motorTier = (this.installedMotor.getItem() instanceof DroneMotorItem dm) ? dm.getTier() : 0;
        this.entityData.set(DATA_MOTOR_TIER, motorTier);
        this.entityData.set(DATA_INSTALLED_MOTOR, this.installedMotor.copy());
    }

    public void savePartsToItem(ItemStack stack, net.minecraft.core.HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty()) return;
        net.minecraft.world.item.component.CustomData customData = stack.getOrDefault(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();
        if (!this.installedBattery.isEmpty()) {
            tag.put("InstalledBattery", this.installedBattery.save(registries));
        } else {
            tag.remove("InstalledBattery");
        }
        if (!this.installedMotor.isEmpty()) {
            tag.put("InstalledMotor", this.installedMotor.save(registries));
        } else {
            tag.remove("InstalledMotor");
        }
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
    }

    public void dropVehicle(boolean creative) {
        if (!creative && !level().isClientSide) {
            ItemStack stack = new ItemStack(ModItems.RC_HEXAPOD_ITEM.get());
            savePartsToItem(stack, level().registryAccess());
            level().addFreshEntity(new ItemEntity(level(), getX(), getY() + 0.3, getZ(), stack));
            this.installedBattery = ItemStack.EMPTY;
            this.installedMotor = ItemStack.EMPTY;
        }
        discard();
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        if (compound.contains("DebugMode")) {
            setDebugMode(compound.getBoolean("DebugMode"));
        }
        if (compound.contains("GaitMode")) {
            setGaitMode(GaitMode.byId(compound.getInt("GaitMode")));
        }
        if (compound.contains("ModelPhaseOffset")) {
            setModelPhaseOffset(compound.getFloat("ModelPhaseOffset"));
        }
        if (compound.contains("InstalledBattery", 10)) {
            this.installedBattery = ItemStack.parse(this.registryAccess(), compound.getCompound("InstalledBattery")).orElse(ItemStack.EMPTY);
            updateBatterySyncData();
        }
        if (compound.contains("InstalledMotor", 10)) {
            this.installedMotor = ItemStack.parse(this.registryAccess(), compound.getCompound("InstalledMotor")).orElse(ItemStack.EMPTY);
            if (this.installedMotor.getItem() instanceof DroneMotorItem motorItem) {
                entityData.set(DATA_MOTOR_TIER, motorItem.getTier());
                entityData.set(DATA_INSTALLED_MOTOR, this.installedMotor.copy());
            }
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        compound.putBoolean("DebugMode", isDebugMode());
        compound.putInt("GaitMode", getGaitMode().getId());
        compound.putFloat("ModelPhaseOffset", getModelPhaseOffset());
        if (!this.installedBattery.isEmpty()) {
            compound.put("InstalledBattery", this.installedBattery.save(this.registryAccess()));
        }
        if (!this.installedMotor.isEmpty()) {
            compound.put("InstalledMotor", this.installedMotor.save(this.registryAccess()));
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }
}
