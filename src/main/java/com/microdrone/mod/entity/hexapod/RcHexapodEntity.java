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
        builder.define(DATA_DEBUG_MODE, true); // 初期状態はデバッグ表示ON（開発確認用）
        builder.define(DATA_IK_TEST_MODE, false);
        builder.define(DATA_TERRAIN_ADAPT_MODE, false);
        builder.define(DATA_PILOT_UUID, "");
        builder.define(DATA_INPUT_FORWARD, 0.0f);
        builder.define(DATA_INPUT_STEER, 0.0f);
        builder.define(DATA_WALK_PHASE, 0.0f);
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

    public HexapodLeg[] getLegs() {
        return legs;
    }

    public HexapodLeg getLeg(LegType type) {
        return legs[type.ordinal()];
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
            player.sendSystemMessage(Component.literal("§6[多脚戦車] §7モード: " + modeInfo + " §7/ 位相差: " + offsetInfo + " §7/ バッテリー: " + batInfo + " §7/ モーター: " + motInfo));
            player.sendSystemMessage(Component.literal("§8[操作] Shift+棒:デバッグ | Shift+鉄:モード | 金/銅インゴット:位相調整(Shiftで逆) | アメジスト:リセット"));
            return InteractionResult.SUCCESS;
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
        // ADAPTIVEモード時: 障害物や段差があればWAVE、平坦地ならTRIPODを自動選択
        GaitMode effectiveMode = mode;
        if (mode == GaitMode.ADAPTIVE) {
            boolean obstacleNearby = false;
            for (HexapodLeg l : legs) {
                if (l.terrainInfo != null && l.terrainInfo.hasObstacleAhead()) {
                    obstacleNearby = true;
                    break;
                }
            }
            effectiveMode = obstacleNearby ? GaitMode.WAVE : GaitMode.TRIPOD;
        }

        if (moveMagnitude > 0.05f && (!isPiloted() || (hasBattery() && getBatteryRemaining() > 0))) {
            // 歩行位相の進行: WAVEモードは6脚逐次制御のため、確実に足を運ぶテンポに調整
            float phaseStep = (effectiveMode == GaitMode.WAVE) ? (moveMagnitude * 0.055f) : (moveMagnitude * 0.075f);
            this.walkPhase += phaseStep;
            if (this.walkPhase >= 1.0f) {
                this.walkPhase -= 1.0f;
            }

            // 車体旋回
            float turnSpeed = (effectiveMode == GaitMode.WAVE) ? 1.8f : 2.5f;
            float newYaw = this.getYRot() - str * turnSpeed;
            this.setYRot(newYaw);
            this.yRotO = newYaw;

            // 前進・後退の物理推進力: WAVEモードは低速・高トルクな踏破推進
            if (Math.abs(fwd) > 0.05f) {
                float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
                double speed = fwd * (effectiveMode == GaitMode.WAVE ? 0.045 : 0.085);
                double mx = -Math.sin(yawRad) * speed;
                double mz = Math.cos(yawRad) * speed;
                this.setDeltaMovement(this.getDeltaMovement().add(mx, 0, mz));
            }
        }

        // 入力の自然減衰
        this.inputForward *= 0.80f;
        this.inputSteer *= 0.80f;

        // 6脚の各関節位置計算とレイキャスト（常時更新）
        updateLegPhysicsAndRaycasts();

        // 地形接地適応および移動時の車体高さサスペンション制御 (moveの直前に速度として滑らかに付与)
        if (isTerrainAdaptMode() || moveMagnitude > 0.05f) {
            applyBodyHeightSuspension();
        } else if (!this.isNoGravity() && !this.onGround()) {
            // 静止時かつ空中の場合の簡易重力
            this.setDeltaMovement(this.getDeltaMovement().add(0, -0.04, 0));
        }

        // 物理移動の実行 (setPosを使わずmoveのみで移動することで、補間が滑らかになり画面のガタつきを完全排除)
        this.move(MoverType.SELF, this.getDeltaMovement());
        this.setDeltaMovement(this.getDeltaMovement().multiply(0.80, 0.75, 0.80));

        // 操作キーの入力・実際の相対移動座標・回転方向のテレメトリログ出力 (0.25秒間隔)
        if (moveMagnitude > 0.05f && this.tickCount % 5 == 0) {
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
        }
    }

    /**
     * 接地している脚の平均接地Y座標に基づいて車体高さを安定化 (サスペンション制御)
     * setPosによるパケットテレポートワープを完全排除し、move()の速度ベクトルで滑らかに追従
     */
    private void applyBodyHeightSuspension() {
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
            // 基準車体高さ: 車体底面(足底)が接地面と一致するよう基準高さを適正化
            double targetBodyY = avgGroundY;
            double currentY = this.getY();
            double diffY = targetBodyY - currentY;

            // 仮想エアサスペンション: 高さ差分に応じた滑らかな垂直速度をmove直前に付与
            if (Math.abs(diffY) > 0.005 && Math.abs(diffY) < 1.0) {
                double springSpeed = Mth.clamp(diffY * 0.35, -0.20, 0.20);
                Vec3 cur = this.getDeltaMovement();
                this.setDeltaMovement(cur.x, springSpeed, cur.z);
            }
        }
    }

    /**
     * 各脚のモデルオフセットに基づきワールド座標を計算し、地面レイキャストを実行
     */
    private void updateLegPhysicsAndRaycasts() {
        // モデルの描画回転行列 (Axis.YP.rotationDegrees(-yRot)) と100%同一の基準を使用
        Matrix4f rotMat = new Matrix4f().rotate(Axis.YP.rotationDegrees(-this.getYRot()));

        Vec3 bodyPos = this.position();

        // Blockbenchモデルのスケール換算 (1ブロック = 16ユニット)
        final double BLOCK_SCALE = 1.0 / 16.0;

        float fwd = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_FORWARD) : this.inputForward;
        float str = this.level().isClientSide() ? this.entityData.get(DATA_INPUT_STEER) : this.inputSteer;
        boolean isMoving = Math.max(Math.abs(fwd), Math.abs(str)) > 0.05f;

        for (HexapodLeg leg : legs) {
            LegType type = leg.getType();

            // 1. 各動作モードに応じた目標関節角度の決定
            if (isIkTestMode() && type == LegType.LF) {
                // 単脚テストモード時: 左前脚(LF)を正弦波で上下・前後にテストスイング
                double time = this.tickCount * 0.15;
                leg.targetHipYaw = (float) (Math.sin(time) * 25.0);
                leg.targetUpperPitch = (float) (Math.cos(time) * 20.0);
                leg.targetLowerPitch = (float) (-Math.sin(time) * 20.0);
                leg.state = LegState.SWING;
                leg.isReachable = true;
            } else if (isMoving) {
                // プロポ操縦による歩行中 (GaitModeに応じたTRIPOD / WAVE / ADAPTIVE制御)
                GaitMode mode = getGaitMode();
                if (mode == GaitMode.ADAPTIVE) {
                    boolean obs = false;
                    for (HexapodLeg l : legs) {
                        if (l.terrainInfo != null && l.terrainInfo.hasObstacleAhead()) { obs = true; break; }
                    }
                    mode = obs ? GaitMode.WAVE : GaitMode.TRIPOD;
                }

                // 1. レイキャスト側: 標準位相
                HexapodGait.StepResult step = HexapodGait.calculateFootStep(type, this.walkPhase, fwd, str, mode);
                leg.state = step.state();
                leg.isReachable = true;

                double zStroke = step.localOffset().z;
                float swingYaw = (float) (zStroke / (HexapodGait.DEFAULT_STEP_LENGTH * 0.5) * 22.0);
                leg.targetHipYaw = type.isLeftSide() ? swingYaw : -swingYaw;

                double yLift = step.localOffset().y;
                float liftPitch = (float) (yLift / HexapodGait.DEFAULT_STEP_HEIGHT * 25.0);
                leg.targetUpperPitch = liftPitch;
                leg.targetLowerPitch = -liftPitch * 0.8f;

                // 2. モデル描画側: 
                // モデルとレイキャストの視覚的な左右逆転を対向脚マッピングで解消
                // ゲーム内でリアルタイム調整可能な位相オフセット (getModelPhaseOffset()) を加算
                LegType oppType = switch (type) {
                    case LF -> LegType.RF;
                    case RF -> LegType.LF;
                    case LM -> LegType.RM;
                    case RM -> LegType.LM;
                    case LR -> LegType.RR;
                    case RR -> LegType.LR;
                };
                HexapodGait.StepResult modelStep = HexapodGait.calculateFootStep(oppType, this.walkPhase + getModelPhaseOffset(), fwd, str, mode);
                double mZStroke = modelStep.localOffset().z;
                float mSwingYaw = (float) (mZStroke / (HexapodGait.DEFAULT_STEP_LENGTH * 0.5) * 22.0);
                leg.targetModelHipYaw = type.isLeftSide() ? mSwingYaw : -mSwingYaw;

                double mYLift = modelStep.localOffset().y;
                float mLiftPitch = (float) (mYLift / HexapodGait.DEFAULT_STEP_HEIGHT * 25.0);
                leg.targetModelUpperPitch = mLiftPitch;
                leg.targetModelLowerPitch = -mLiftPitch * 0.8f;
            } else if (isTerrainAdaptMode() && leg.isGrounded) {
                // 地形接地適応時: 地面の高低差に応じて脚を自然に屈伸
                double heightDiff = leg.groundHitPos.y - (bodyPos.y);
                double deltaY = heightDiff;
                float pitchAdjust = (float) (deltaY * 35.0);
                leg.targetHipYaw = 0.0f;
                leg.targetUpperPitch = Mth.clamp(pitchAdjust, -30.0f, 30.0f);
                leg.targetLowerPitch = Mth.clamp(-pitchAdjust * 0.8f, -30.0f, 30.0f);
                leg.state = LegState.STANCE;
                leg.isReachable = true;

                leg.targetModelHipYaw = leg.targetHipYaw;
                leg.targetModelUpperPitch = leg.targetUpperPitch;
                leg.targetModelLowerPitch = leg.targetLowerPitch;
            } else {
                // 通常静止時: Blockbenchの初期ハの字ポーズを維持 (角度差分ゼロ)
                leg.targetHipYaw = 0.0f;
                leg.targetUpperPitch = 0.0f;
                leg.targetLowerPitch = 0.0f;
                leg.state = LegState.STANCE;
                leg.isReachable = true;

                leg.targetModelHipYaw = 0.0f;
                leg.targetModelUpperPitch = 0.0f;
                leg.targetModelLowerPitch = 0.0f;
            }

            // 滑らかな関節角度の補間 (Lerp)
            leg.currentHipYaw += (leg.targetHipYaw - leg.currentHipYaw) * 0.35f;
            leg.currentUpperPitch += (leg.targetUpperPitch - leg.currentUpperPitch) * 0.35f;
            leg.currentLowerPitch += (leg.targetLowerPitch - leg.currentLowerPitch) * 0.35f;

            leg.modelHipYaw += (leg.targetModelHipYaw - leg.modelHipYaw) * 0.35f;
            leg.modelUpperPitch += (leg.targetModelUpperPitch - leg.modelUpperPitch) * 0.35f;
            leg.modelLowerPitch += (leg.targetModelLowerPitch - leg.modelLowerPitch) * 0.35f;

            // 2. モデル上のHipピボットローカル座標 (Blockbench基準: X, Y, Z)
            double localHipX = (type.isLeftSide() ? -8.0 : 8.0) * BLOCK_SCALE;
            double localHipY = 10.0 * BLOCK_SCALE;
            double localHipZ = switch (type) {
                case LF, RF -> 5.0 * BLOCK_SCALE;
                case LM, RM -> -1.0 * BLOCK_SCALE;
                case LR, RR -> -7.0 * BLOCK_SCALE;
            };

            // Hipからの未回転相対スパン (Blockbench geo.jsonのボーンピボット寸法に完全準拠)
            double sideSign = type.isLeftSide() ? -1.0 : 1.0;
            double upperDx = sideSign * 2.0 * BLOCK_SCALE;
            double lowerDx = sideSign * 6.24264 * BLOCK_SCALE;
            double lowerDy = 4.25685 * BLOCK_SCALE;
            double tipDx = sideSign * 10.97062 * BLOCK_SCALE;
            double tipDy = -10.05682 * BLOCK_SCALE;

            // Hipの総ヨー角 (RcHexapodGeoModelのボーン回転角と100%完全同一)
            // Blockbenchモデルのハの字展開と歩行スイングを同一の回転数式で完全同期
            double totalYawRad = (type.getBaseSpreadAngle() + leg.currentHipYaw) * Mth.DEG_TO_RAD;
            double cosYaw = Math.cos(totalYawRad);
            double sinYaw = Math.sin(totalYawRad);

            // 上下リフト (足上げ) の反映
            double liftY = (leg.currentUpperPitch / 25.0) * HexapodGait.DEFAULT_STEP_HEIGHT;

            // 各関節のローカル座標 (BlockbenchボーンのY軸回転行列 rx = dx*cos, rz = -dx*sin に100%完全同期)
            double uLocX = localHipX + upperDx * cosYaw;
            double uLocZ = localHipZ - upperDx * sinYaw;

            double lLocX = localHipX + lowerDx * cosYaw;
            double lLocY = localHipY + lowerDy + liftY * 0.5;
            double lLocZ = localHipZ - lowerDx * sinYaw;

            double tLocX = localHipX + tipDx * cosYaw;
            double tLocY = localHipY + tipDy + liftY;
            double tLocZ = localHipZ - tipDx * sinYaw;

            // ローカル座標の保存
            leg.localHipPos = new Vec3(localHipX, localHipY, localHipZ);
            leg.localUpperPos = new Vec3(uLocX, localHipY, uLocZ);
            leg.localLowerPos = new Vec3(lLocX, lLocY, lLocZ);
            leg.localTipPos = new Vec3(tLocX, tLocY, tLocZ);

            // ワールド座標への回転変換 (モデルの描画回転行列と100%完全合致)
            leg.worldHipPos = transformLocalToWorld(bodyPos, localHipX, localHipY, localHipZ, rotMat);
            leg.worldUpperPos = transformLocalToWorld(bodyPos, uLocX, localHipY, uLocZ, rotMat);
            leg.worldLowerPos = transformLocalToWorld(bodyPos, lLocX, lLocY, lLocZ, rotMat);
            leg.worldTipPos = transformLocalToWorld(bodyPos, tLocX, tLocY, tLocZ, rotMat);

            // 3. 地形認識 (TerrainAnalyzer) と 足場選択プランナー (FootPlacementPlanner)
            Vec3 moveDir = this.getDeltaMovement();
            TerrainResult terrain = TerrainAnalyzer.analyzeFootTerrain(this.level(), this, leg.worldTipPos, moveDir);
            leg.terrainInfo = terrain;

            // 周囲の複数候補地点の生成・スコアリング・最適足場計画 (FootPlacementPlanner)
            FootPlacementPlanner.PlanResult plan = FootPlacementPlanner.planFootstep(this.level(), this, leg, leg.worldTipPos, moveDir);
            leg.plannedFootPos = plan.chosenFootPos();
            leg.candidates = plan.candidates();

            if (terrain.isWalkable()) {
                leg.groundHitPos = terrain.hitPos();
                leg.isGrounded = true;
            } else if (terrain.hitPos() != null && terrain.hitPos() != Vec3.ZERO) {
                leg.groundHitPos = terrain.hitPos();
                leg.isGrounded = true;
            } else {
                leg.groundHitPos = leg.worldTipPos.subtract(0, 2.5, 0);
                leg.isGrounded = false;
            }

            double castX = leg.worldTipPos.x;
            double castZ = leg.worldTipPos.z;
            double startY = leg.worldHipPos.y + 0.8;
            leg.raycastStart = new Vec3(castX, startY, castZ);
            leg.raycastEnd = new Vec3(castX, startY - 3.3, castZ);
        }
    }

    private Vec3 transformLocalToWorld(Vec3 origin, double lx, double ly, double lz, Matrix4f rotMat) {
        Vector3f v = new Vector3f((float) lx, (float) ly, (float) lz);
        rotMat.transformPosition(v);
        return new Vec3(origin.x + v.x, origin.y + v.y, origin.z + v.z);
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

    public void dropVehicle(boolean creative) {
        if (!creative && !level().isClientSide) {
            ItemStack stack = new ItemStack(ModItems.RC_HEXAPOD_ITEM.get());
            level().addFreshEntity(new ItemEntity(level(), getX(), getY() + 0.3, getZ(), stack));

            if (!this.installedBattery.isEmpty()) {
                level().addFreshEntity(new ItemEntity(level(), getX(), getY() + 0.3, getZ(), this.installedBattery));
                this.installedBattery = ItemStack.EMPTY;
            }
            if (!this.installedMotor.isEmpty()) {
                level().addFreshEntity(new ItemEntity(level(), getX(), getY() + 0.3, getZ(), this.installedMotor));
                this.installedMotor = ItemStack.EMPTY;
            }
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
