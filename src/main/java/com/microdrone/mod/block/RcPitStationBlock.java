package com.microdrone.mod.block;

import com.microdrone.mod.block.entity.HexapodPitWorldHelper;
import com.microdrone.mod.block.entity.ModBlockEntities;
import com.microdrone.mod.block.entity.RcCarPitWorldHelper;
import com.microdrone.mod.block.entity.RcPitStationBlockEntity;
import com.microdrone.mod.item.*;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * RCピット作業台ブロック。
 * 設置してRCマシンを載せることで、3Dビューでの鑑賞・セッティング、
 * および多脚ロボットの完全インワールド3D分解整備を行えます。
 */
public class RcPitStationBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<RcPitStationBlock> CODEC = simpleCodec(RcPitStationBlock::new);

    // 作業台の形状（厚さ14ドットの台座天板）
    protected static final VoxelShape SHAPE = Shapes.box(0.0, 0.0, 0.0, 1.0, 0.875, 1.0);
    // 多脚ロボット搭載時のインタラクション形状（天板上の機体・スロットを直接狙ってクリック可能）
    protected static final VoxelShape SHAPE_WITH_HEXAPOD = Shapes.box(0.0, 0.0, 0.0, 1.0, 1.30, 1.0);
    // RCカー搭載時のインタラクション形状（天板上の前後輪を直接狙ってクリック可能）
    protected static final VoxelShape SHAPE_WITH_CAR = Shapes.box(0.0, 0.0, 0.0, 1.0, 1.18, 1.0);

    public RcPitStationBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof RcPitStationBlockEntity station && !station.getStoredVehicle().isEmpty()) {
            if (station.getStoredVehicle().getItem() instanceof RcHexapodItem) {
                return SHAPE_WITH_HEXAPOD;
            }
            if (station.getStoredVehicle().getItem() instanceof RcCarItem) {
                return SHAPE_WITH_CAR;
            }
        }
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RcPitStationBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return type == ModBlockEntities.RC_PIT_STATION.get()
                ? (lvl, p, st, be) -> RcPitStationBlockEntity.tick(lvl, p, st, (RcPitStationBlockEntity) be)
                : null;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof RcPitStationBlockEntity station)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        // 1. 多脚ロボットが既に載っていて「インワールド整備中」の場合
        if (!station.getStoredVehicle().isEmpty()
                && station.getStoredVehicle().getItem() instanceof RcHexapodItem
                && station.isMaintenanceOpen()) {
            if (!level.isClientSide) {
                if (!station.isMaintenanceOwnedBy(player)) {
                    player.displayClientMessage(Component.literal("§c他のプレイヤーが整備中です"), true);
                    return ItemInteractionResult.SUCCESS;
                }
                // スニーク右クリック: 整備確定＆外装閉鎖
                if (player.isShiftKeyDown()) {
                    station.commitMaintenance(player);
                    return ItemInteractionResult.SUCCESS;
                }
                // バッテリー／モーターを持ってスロットを狙って右クリック: 直接換装
                boolean isBatteryItem = stack.getItem() instanceof DroneBatteryItem;
                boolean isMotorItem = stack.getItem() instanceof DroneMotorItem;
                if (isBatteryItem || isMotorItem) {
                    String hitSlot = HexapodPitWorldHelper.raycastSlot(pos, state, player);
                    if (isBatteryItem && "slot_battery".equals(hitSlot)) {
                        station.installOrSwapPart(player, "slot_battery", stack);
                    } else if (isMotorItem && "slot_motor".equals(hitSlot)) {
                        station.installOrSwapPart(player, "slot_motor", stack);
                    } else if (isBatteryItem) {
                        player.displayClientMessage(Component.literal("§eバッテリー枠（後部）に照準を合わせて右クリックしてください"), true);
                    } else {
                        player.displayClientMessage(Component.literal("§eモーター枠（中央）に照準を合わせて右クリックしてください"), true);
                    }
                    return ItemInteractionResult.SUCCESS;
                }
            } else {
                if (player.isShiftKeyDown() || stack.getItem() instanceof DroneBatteryItem || stack.getItem() instanceof DroneMotorItem) {
                    return ItemInteractionResult.SUCCESS;
                }
            }
        }

        // 1.5 RCカーが既に載っていて「インワールド整備中」の場合
        if (!station.getStoredVehicle().isEmpty()
                && station.getStoredVehicle().getItem() instanceof RcCarItem
                && station.isMaintenanceOpen()) {
            if (!level.isClientSide) {
                if (!station.isMaintenanceOwnedBy(player)) {
                    player.displayClientMessage(Component.literal("§c他のプレイヤーが整備中です"), true);
                    return ItemInteractionResult.SUCCESS;
                }
                // スニーク右クリック: 整備確定＆外装閉鎖＆元パーツ返却
                if (player.isShiftKeyDown()) {
                    station.commitMaintenance(player);
                    return ItemInteractionResult.SUCCESS;
                }
                // タイヤアイテムを持って前輪／後輪を狙って右クリック: 直接換装
                if (stack.getItem() instanceof RcTireItem) {
                    String hitSlot = RcCarPitWorldHelper.raycastAnySlot(pos, state, station.getStoredVehicle(), player, false);
                    if (RcCarPitWorldHelper.SLOT_TIRE_FRONT.equals(hitSlot) || RcCarPitWorldHelper.SLOT_TIRE_REAR.equals(hitSlot)) {
                        station.installOrSwapCarTire(player, hitSlot, stack);
                    } else {
                        player.displayClientMessage(Component.literal("§e交換したい前輪または後輪の枠に照準を合わせて右クリックしてください"), true);
                    }
                    return ItemInteractionResult.SUCCESS;
                }
                // バッテリー／モーターを持って内部スロットを狙って右クリック: 直接換装
                boolean isBatteryItem = stack.getItem() instanceof DroneBatteryItem;
                boolean isMotorItem = stack.getItem() instanceof DroneMotorItem;
                if (isBatteryItem || isMotorItem) {
                    String hitSlot = RcCarPitWorldHelper.raycastAnySlot(pos, state, station.getStoredVehicle(), player, true);
                    if (isBatteryItem && RcCarPitWorldHelper.SLOT_BATTERY.equals(hitSlot)) {
                        station.installOrSwapPart(player, RcCarPitWorldHelper.SLOT_BATTERY, stack);
                    } else if (isMotorItem && RcCarPitWorldHelper.SLOT_MOTOR.equals(hitSlot)) {
                        station.installOrSwapPart(player, RcCarPitWorldHelper.SLOT_MOTOR, stack);
                    } else if (isBatteryItem) {
                        player.displayClientMessage(Component.literal("§eシャーシ後部のバッテリー枠に照準を合わせて右クリックしてください"), true);
                    } else {
                        player.displayClientMessage(Component.literal("§eシャーシ前部のモーター枠に照準を合わせて右クリックしてください"), true);
                    }
                    return ItemInteractionResult.SUCCESS;
                }
            } else {
                if (player.isShiftKeyDown()
                        || stack.getItem() instanceof RcTireItem
                        || stack.getItem() instanceof DroneBatteryItem
                        || stack.getItem() instanceof DroneMotorItem) {
                    return ItemInteractionResult.SUCCESS;
                }
            }
        }

        // 2. 手持ちがRCビークルアイテムの場合: 作業台にセット（既存マシンと交換）
        if (isVehicleItem(stack)) {
            boolean isInWorldVehicle = (stack.getItem() instanceof RcHexapodItem) || (stack.getItem() instanceof RcCarItem);
            ItemStack vehicleToStore = stack.copyWithCount(1);
            if (!level.isClientSide) {
                // 整備中だった場合は安全にロールバックしてから入れ替え
                if (station.isMaintenanceOpen()) {
                    station.cancelMaintenanceAndRollback(player);
                }
                ItemStack oldVehicle = station.getStoredVehicle();
                station.setStoredVehicle(stack.split(1));
                level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.BLOCKS, 0.8F, 1.2F);
                if (!oldVehicle.isEmpty()) {
                    if (!player.getInventory().add(oldVehicle)) {
                        player.drop(oldVehicle, false);
                    }
                }
                // 多脚ロボット／RCカーはGUIを開かず、その場でインワールド整備モードを開始
                if (isInWorldVehicle) {
                    station.startMaintenance(player);
                }
            } else {
                station.setStoredVehicle(vehicleToStore);
                // 上記以外の既存車種は従来通りピットGUI画面を開く
                if (!isInWorldVehicle) {
                    openPitScreen(station, pos, vehicleToStore);
                }
            }
            return ItemInteractionResult.SUCCESS;
        }

        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof RcPitStationBlockEntity station)) {
            return InteractionResult.PASS;
        }

        ItemStack stored = station.getStoredVehicle();
        if (stored.isEmpty()) {
            return InteractionResult.PASS;
        }

        // 多脚ロボットが載っている場合: 完全インワールド操作（GUIは開かない）
        if (stored.getItem() instanceof RcHexapodItem) {
            if (!level.isClientSide) {
                if (station.isMaintenanceOpen()) {
                    if (!station.isMaintenanceOwnedBy(player)) {
                        player.displayClientMessage(Component.literal("§c他のプレイヤーが整備中です"), true);
                        return InteractionResult.SUCCESS;
                    }
                    // スニーク素手クリック: 整備確定＆外装閉鎖
                    if (player.isShiftKeyDown()) {
                        station.commitMaintenance(player);
                        return InteractionResult.SUCCESS;
                    }
                    // 素手でスロットを狙って右クリック: パーツ取り外し / それ以外なら整備確定＆外装閉鎖
                    String hitSlot = HexapodPitWorldHelper.raycastSlot(pos, state, player);
                    if ("slot_battery".equals(hitSlot) || "slot_motor".equals(hitSlot)) {
                        station.removePart(player, hitSlot);
                    } else if ("weapon_top".equals(hitSlot)) {
                        player.displayClientMessage(Component.literal("§7上面武装スロットは次期フェーズで実装予定です"), true);
                    } else {
                        station.commitMaintenance(player);
                    }
                } else {
                    // 外装閉鎖中: スニーク素手クリックで機体回収 / 通常素手クリックで外装を開いて整備開始
                    if (player.isShiftKeyDown()) {
                        ItemStack vehicle = station.getStoredVehicle();
                        station.setStoredVehicle(ItemStack.EMPTY);
                        level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.8F, 1.0F);
                        if (!player.getInventory().add(vehicle)) {
                            player.drop(vehicle, false);
                        }
                    } else {
                        station.startMaintenance(player);
                    }
                }
            } else {
                if (!station.isMaintenanceOpen() && player.isShiftKeyDown()) {
                    station.setStoredVehicle(ItemStack.EMPTY);
                }
            }
            return InteractionResult.SUCCESS;
        }

        // RCカーが載っている場合: 完全インワールドタイヤ整備（GUIは開かない）
        if (stored.getItem() instanceof RcCarItem) {
            if (!level.isClientSide) {
                if (station.isMaintenanceOpen()) {
                    if (!station.isMaintenanceOwnedBy(player)) {
                        player.displayClientMessage(Component.literal("§c他のプレイヤーが整備中です"), true);
                        return InteractionResult.SUCCESS;
                    }
                    // スニーク素手クリック: 整備確定＆外装閉鎖
                    if (player.isShiftKeyDown()) {
                        station.commitMaintenance(player);
                        return InteractionResult.SUCCESS;
                    }
                    // 素手でバッテリー／モーター枠を狙って右クリック: パーツ取り外し / それ以外なら整備確定＆外装閉鎖
                    String hitSlot = RcCarPitWorldHelper.raycastAnySlot(pos, state, stored, player, true);
                    if (RcCarPitWorldHelper.SLOT_BATTERY.equals(hitSlot) || RcCarPitWorldHelper.SLOT_MOTOR.equals(hitSlot)) {
                        station.removePart(player, hitSlot);
                    } else {
                        station.commitMaintenance(player);
                    }
                } else {
                    // 非整備中: スニーク素手クリックで機体回収 / 通常素手クリックでタイヤ整備開始
                    if (player.isShiftKeyDown()) {
                        ItemStack vehicle = station.getStoredVehicle();
                        station.setStoredVehicle(ItemStack.EMPTY);
                        level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.8F, 1.0F);
                        if (!player.getInventory().add(vehicle)) {
                            player.drop(vehicle, false);
                        }
                    } else {
                        station.startMaintenance(player);
                    }
                }
            } else {
                if (!station.isMaintenanceOpen() && player.isShiftKeyDown()) {
                    station.setStoredVehicle(ItemStack.EMPTY);
                }
            }
            return InteractionResult.SUCCESS;
        }

        // 他車種: スニーク素手クリックで機体を取り出す（既存動作を維持）
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                ItemStack vehicle = station.getStoredVehicle();
                station.setStoredVehicle(ItemStack.EMPTY);
                level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.8F, 1.0F);
                if (!player.getInventory().add(vehicle)) {
                    player.drop(vehicle, false);
                }
            } else {
                station.setStoredVehicle(ItemStack.EMPTY);
            }
            return InteractionResult.SUCCESS;
        }

        // 他車種: 通常素手クリックで既存ピット画面を開く
        if (level.isClientSide) {
            openPitScreen(station, pos, stored);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!state.is(newState.getBlock())) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof RcPitStationBlockEntity station) {
                station.dropAllOnBreak();
            }
            super.onRemove(state, level, pos, newState, isMoving);
        }
    }

    public static boolean isVehicleItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        return item instanceof RcCarItem
                || item instanceof RcPlaneItem
                || item instanceof RcBoatItem
                || item instanceof RcSubmarineItem
                || item instanceof RcTankItem
                || item instanceof RcHexapodItem
                || item instanceof DroneSpawnItem;
    }

    private void openPitScreen(RcPitStationBlockEntity station, BlockPos pos, ItemStack vehicleStack) {
        com.microdrone.mod.client.gui.RcPitStationOpener.open(pos, vehicleStack);
    }
}
