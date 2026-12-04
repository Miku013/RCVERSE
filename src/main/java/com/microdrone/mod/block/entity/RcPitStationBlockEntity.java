package com.microdrone.mod.block.entity;

import com.microdrone.mod.item.DroneBatteryItem;
import com.microdrone.mod.item.DroneMotorItem;
import com.microdrone.mod.item.RcCarItem;
import com.microdrone.mod.item.RcHexapodItem;
import com.microdrone.mod.item.RcTireItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * RCピット作業台のブロックエンティティ。
 * チューニング・鑑賞対象のRCビークルItemStackを保管し、
 * インワールド整備セッション（外装開閉・エスクロー・距離離脱時の変更ロールバック）を管理します。
 */
public class RcPitStationBlockEntity extends BlockEntity {

    /** 整備中に自動キャンセル＆ロールバックが発動する離脱距離 (ブロック) */
    public static final double CANCEL_DISTANCE = 7.0;
    private static final double CANCEL_DISTANCE_SQR = CANCEL_DISTANCE * CANCEL_DISTANCE;

    private ItemStack storedVehicle = ItemStack.EMPTY;

    // インワールド整備セッション状態 (サーバー権威・クライアント同期)
    private boolean maintenanceOpen = false;
    @Nullable
    private UUID maintenancePlayerId = null;
    private ItemStack snapshotVehicle = ItemStack.EMPTY;
    /** 今回の整備セッション中にプレイヤーが差し込んだパーツ（ロールバック時に返却） */
    private final List<ItemStack> insertedEscrow = new ArrayList<>();
    /** 今回の整備セッション中に機体から外した元パーツ（確定時に返却・ロールバック時は破棄） */
    private final List<ItemStack> removedEscrow = new ArrayList<>();

    // クライアント側アニメーション補間用 (0.0f=外装装着, 1.0f=完全フェードアウト開放)
    public float clientExteriorLift = 0.0f;

    public RcPitStationBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.RC_PIT_STATION.get(), pos, state);
    }

    public ItemStack getStoredVehicle() {
        return this.storedVehicle;
    }

    public void setStoredVehicle(ItemStack stack) {
        this.storedVehicle = stack.copy();
        setChanged();
        syncToClients();
    }

    public boolean isMaintenanceOpen() {
        return this.maintenanceOpen;
    }

    @Nullable
    public UUID getMaintenancePlayerId() {
        return this.maintenancePlayerId;
    }

    public boolean isMaintenanceOwnedBy(Player player) {
        return this.maintenancePlayerId != null && this.maintenancePlayerId.equals(player.getUUID());
    }

    /**
     * 毎tick更新（サーバー: 距離離脱チェック＆自動ロールバック / クライアント: 外装フェード補間）
     */
    public static void tick(Level level, BlockPos pos, BlockState state, RcPitStationBlockEntity be) {
        if (level.isClientSide) {
            float target = be.maintenanceOpen ? 1.0f : 0.0f;
            be.clientExteriorLift += (target - be.clientExteriorLift) * 0.14f;
            if (Math.abs(target - be.clientExteriorLift) < 0.006f) {
                be.clientExteriorLift = target;
            }
            return;
        }

        // サーバー側: 整備中のプレイヤーが一定範囲(7m)離れたら自動で変更ロールバック＋外装閉鎖
        if (be.maintenanceOpen && be.maintenancePlayerId != null) {
            if ((level.getGameTime() & 3L) == 0L) {
                Player player = level.getPlayerByUUID(be.maintenancePlayerId);
                boolean shouldCancel = (player == null || !player.isAlive() || player.level() != level);
                if (!shouldCancel) {
                    double distSqr = player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                    if (distSqr > CANCEL_DISTANCE_SQR) {
                        shouldCancel = true;
                    }
                }
                if (shouldCancel) {
                    be.cancelMaintenanceAndRollback(player);
                }
            }
        }
    }

    /**
     * インワールド整備モードを開始（スナップショット保存＆多脚ロボは外装オープン／RCカーは4輪ハイライト開始）
     */
    public void startMaintenance(Player player) {
        if (this.level == null || this.level.isClientSide) return;
        if (this.storedVehicle.isEmpty()) return;
        boolean isHexapod = this.storedVehicle.getItem() instanceof RcHexapodItem;
        boolean isCar = this.storedVehicle.getItem() instanceof RcCarItem;
        if (!isHexapod && !isCar) return;

        this.maintenanceOpen = true;
        this.maintenancePlayerId = player.getUUID();
        this.snapshotVehicle = this.storedVehicle.copy();
        this.insertedEscrow.clear();
        this.removedEscrow.clear();

        setChanged();
        syncToClients();

        this.level.playSound(null, this.worldPosition, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7f, 1.25f);
        if (isHexapod) {
            player.displayClientMessage(Component.literal("§b[整備開始] §f部位を狙ってパーツ右クリックで交換 / 素手で取外 / スニーク右クリックで完了"), true);
        } else {
            player.displayClientMessage(Component.literal("§b[整備開始] §fタイヤ・バッテリー・モーターを狙って右クリックで交換 / スニーク右クリックで確定"), true);
        }
    }

    /**
     * RCカーの前輪／後輪へ手持ちタイヤ(rc_tire_*)を装着・交換（元タイヤは確定時までエスクロー保管）
     */
    public boolean installOrSwapCarTire(Player player, String slotName, ItemStack heldStack) {
        if (this.level == null || this.level.isClientSide || !this.maintenanceOpen) return false;
        if (this.storedVehicle.isEmpty() || !(this.storedVehicle.getItem() instanceof RcCarItem)) return false;
        if (!(heldStack.getItem() instanceof RcTireItem newTireItem)) return false;

        boolean isFront = RcCarPitWorldHelper.SLOT_TIRE_FRONT.equals(slotName);
        boolean isRear = RcCarPitWorldHelper.SLOT_TIRE_REAR.equals(slotName);
        if (!isFront && !isRear) return false;

        String nbtKey = isFront ? "FrontTire" : "RearTire";
        CustomData customData = this.storedVehicle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();

        RcTireItem.TireType oldType = RcTireItem.TireType.fromId(tag.contains(nbtKey) ? tag.getString(nbtKey) : "normal");
        RcTireItem.TireType newType = newTireItem.getTireType();
        if (oldType == newType) {
            player.displayClientMessage(Component.literal("§7すでに同じタイヤ（" + newType.getId().toUpperCase() + "）が装着されています"), true);
            return false;
        }

        ItemStack toInstall = heldStack.split(1);
        this.insertedEscrow.add(toInstall.copy());

        ItemStack oldTireStack = RcTireItem.createStackForType(oldType);
        if (!removeMatchingFromEscrow(this.insertedEscrow, oldTireStack)) {
            this.removedEscrow.add(oldTireStack);
        } else {
            giveOrDrop(player, oldTireStack);
        }

        tag.putString(nbtKey, newType.getId());
        this.storedVehicle.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        setChanged();
        syncToClients();

        this.level.playSound(null, this.worldPosition, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.75f, 1.45f);
        String posLabel = isFront ? "前輪" : "後輪";
        player.displayClientMessage(Component.literal("§a✔ " + posLabel + "に " + toInstall.getHoverName().getString() + " §fを仮装着（スニーク右クリックで確定）"), true);
        return true;
    }

    /**
     * 狙ったスロットへ手持ちパーツを装着・交換（元パーツは確定時までエスクロー保管）
     */
    public boolean installOrSwapPart(Player player, String slotName, ItemStack heldStack) {
        if (this.level == null || this.level.isClientSide || !this.maintenanceOpen) return false;
        if (this.storedVehicle.isEmpty()
                || (!(this.storedVehicle.getItem() instanceof RcHexapodItem) && !(this.storedVehicle.getItem() instanceof RcCarItem))) {
            return false;
        }

        boolean isBattery = "slot_battery".equals(slotName);
        boolean isMotor = "slot_motor".equals(slotName);
        if (!isBattery && !isMotor) return false;

        boolean validItem = (isBattery && heldStack.getItem() instanceof DroneBatteryItem)
                || (isMotor && heldStack.getItem() instanceof DroneMotorItem);
        if (!validItem) return false;

        String nbtKey = isBattery ? "InstalledBattery" : "InstalledMotor";
        HolderLookup.Provider registries = this.level.registryAccess();

        CustomData customData = this.storedVehicle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();

        ItemStack oldPart = tag.contains(nbtKey)
                ? ItemStack.parseOptional(registries, tag.getCompound(nbtKey))
                : ItemStack.EMPTY;

        // 手持ちから1個取り出して装着し、ロールバック用エスクローへ記録
        ItemStack toInstall = heldStack.split(1);
        this.insertedEscrow.add(toInstall.copy());

        // 元々付いていたパーツが「今回の整備で差し込んだもの」でなければ、確定時返却エスクローへ保管
        if (!oldPart.isEmpty()) {
            if (!removeMatchingFromEscrow(this.insertedEscrow, oldPart)) {
                this.removedEscrow.add(oldPart.copy());
            } else {
                // 今回の整備中に自分で入れたパーツを入れ替えた場合は、そのまま即返却してエスクロー整合を維持
                giveOrDrop(player, oldPart);
            }
        }

        tag.put(nbtKey, toInstall.save(registries));
        this.storedVehicle.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        setChanged();
        syncToClients();

        this.level.playSound(null, this.worldPosition, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.55f, 1.6f);
        player.displayClientMessage(Component.literal("§a✔ " + toInstall.getHoverName().getString() + " §fを仮装着（スニーク右クリックで確定）"), true);
        return true;
    }

    /**
     * 狙ったスロットのパーツを取り外す（確定時に返却、キャンセル時はロールバック復元）
     */
    public boolean removePart(Player player, String slotName) {
        if (this.level == null || this.level.isClientSide || !this.maintenanceOpen) return false;
        if (this.storedVehicle.isEmpty()
                || (!(this.storedVehicle.getItem() instanceof RcHexapodItem) && !(this.storedVehicle.getItem() instanceof RcCarItem))) {
            return false;
        }

        boolean isBattery = "slot_battery".equals(slotName);
        boolean isMotor = "slot_motor".equals(slotName);
        if (!isBattery && !isMotor) return false;

        String nbtKey = isBattery ? "InstalledBattery" : "InstalledMotor";
        HolderLookup.Provider registries = this.level.registryAccess();

        CustomData customData = this.storedVehicle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();

        ItemStack oldPart = tag.contains(nbtKey)
                ? ItemStack.parseOptional(registries, tag.getCompound(nbtKey))
                : ItemStack.EMPTY;
        if (oldPart.isEmpty()) {
            player.displayClientMessage(Component.literal("§7このスロットにはパーツが装着されていません"), true);
            return false;
        }

        tag.remove(nbtKey);
        this.storedVehicle.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

        // 今回の整備中に差し込んだパーツをすぐ外した場合は即返却、元々付いていたパーツは確定時返却エスクローへ保管
        if (removeMatchingFromEscrow(this.insertedEscrow, oldPart)) {
            giveOrDrop(player, oldPart);
        } else {
            this.removedEscrow.add(oldPart.copy());
        }

        setChanged();
        syncToClients();

        this.level.playSound(null, this.worldPosition, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.2f);
        player.displayClientMessage(Component.literal("§e⏏ " + oldPart.getHoverName().getString() + " §fを取り外し（確定時に手元へ返却）"), true);
        return true;
    }

    /**
     * 整備を確定して外装を閉じ、外した元パーツをまとめてプレイヤーへ返却する
     */
    public void commitMaintenance(Player player) {
        if (this.level == null || this.level.isClientSide || !this.maintenanceOpen) return;

        for (ItemStack removed : this.removedEscrow) {
            if (!removed.isEmpty()) {
                giveOrDrop(player, removed);
            }
        }
        this.removedEscrow.clear();
        this.insertedEscrow.clear();
        this.snapshotVehicle = ItemStack.EMPTY;
        this.maintenanceOpen = false;
        this.maintenancePlayerId = null;

        setChanged();
        syncToClients();

        this.level.playSound(null, this.worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.75f, 1.35f);
        player.displayClientMessage(Component.literal("§a✔ 整備を確定し、外装を取り付けました！"), true);
    }

    /**
     * 整備をキャンセルして変更をすべてロールバックし、差し込んだパーツを返却して外装を閉じる
     */
    public void cancelMaintenanceAndRollback(@Nullable Player player) {
        if (this.level == null || this.level.isClientSide || !this.maintenanceOpen) return;

        // 1. 機体を整備開始前のスナップショットへ完全復元
        if (!this.snapshotVehicle.isEmpty()) {
            this.storedVehicle = this.snapshotVehicle.copy();
        }

        // 2. 今回の整備でプレイヤーが差し込んだパーツをすべて返却（不在時は作業台上にドロップ）
        for (ItemStack inserted : this.insertedEscrow) {
            if (!inserted.isEmpty()) {
                if (player != null && player.isAlive() && player.level() == this.level) {
                    giveOrDrop(player, inserted);
                } else {
                    Containers.dropItemStack(this.level, this.worldPosition.getX() + 0.5, this.worldPosition.getY() + 1.0, this.worldPosition.getZ() + 0.5, inserted);
                }
            }
        }

        // 3. エスクロー破棄＆外装閉鎖
        this.insertedEscrow.clear();
        this.removedEscrow.clear();
        this.snapshotVehicle = ItemStack.EMPTY;
        this.maintenanceOpen = false;
        this.maintenancePlayerId = null;

        setChanged();
        syncToClients();

        this.level.playSound(null, this.worldPosition, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.75f, 0.9f);
        if (player != null) {
            player.displayClientMessage(Component.literal("§e⚠ 作業台から離れたため整備をキャンセルし、パーツを返却しました"), true);
        }
    }

    /**
     * ブロック破壊時の安全ドロップ（整備中ならロールバックして増殖・消失を完全防止）
     */
    public void dropAllOnBreak() {
        if (this.level == null || this.level.isClientSide) return;
        if (this.maintenanceOpen) {
            cancelMaintenanceAndRollback(null);
        }
        if (!this.storedVehicle.isEmpty()) {
            Containers.dropItemStack(this.level, this.worldPosition.getX(), this.worldPosition.getY(), this.worldPosition.getZ(), this.storedVehicle);
            this.storedVehicle = ItemStack.EMPTY;
        }
    }

    private static boolean removeMatchingFromEscrow(List<ItemStack> list, ItemStack target) {
        for (int i = 0; i < list.size(); i++) {
            if (ItemStack.isSameItemSameComponents(list.get(i), target)) {
                list.remove(i);
                return true;
            }
        }
        return false;
    }

    private void giveOrDrop(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    private void syncToClients() {
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!this.storedVehicle.isEmpty()) {
            tag.put("StoredVehicle", this.storedVehicle.save(registries));
        }
        tag.putBoolean("MaintenanceOpen", this.maintenanceOpen);
        if (this.maintenancePlayerId != null) {
            tag.putUUID("MaintenancePlayer", this.maintenancePlayerId);
        }
        if (!this.snapshotVehicle.isEmpty()) {
            tag.put("SnapshotVehicle", this.snapshotVehicle.save(registries));
        }
        if (!this.insertedEscrow.isEmpty()) {
            ListTag list = new ListTag();
            for (ItemStack st : this.insertedEscrow) {
                if (!st.isEmpty()) list.add(st.save(registries));
            }
            tag.put("InsertedEscrow", list);
        }
        if (!this.removedEscrow.isEmpty()) {
            ListTag list = new ListTag();
            for (ItemStack st : this.removedEscrow) {
                if (!st.isEmpty()) list.add(st.save(registries));
            }
            tag.put("RemovedEscrow", list);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("StoredVehicle", Tag.TAG_COMPOUND)) {
            this.storedVehicle = ItemStack.parse(registries, tag.getCompound("StoredVehicle")).orElse(ItemStack.EMPTY);
        } else {
            this.storedVehicle = ItemStack.EMPTY;
        }
        this.maintenanceOpen = tag.getBoolean("MaintenanceOpen");
        this.maintenancePlayerId = tag.hasUUID("MaintenancePlayer") ? tag.getUUID("MaintenancePlayer") : null;
        if (tag.contains("SnapshotVehicle", Tag.TAG_COMPOUND)) {
            this.snapshotVehicle = ItemStack.parse(registries, tag.getCompound("SnapshotVehicle")).orElse(ItemStack.EMPTY);
        } else {
            this.snapshotVehicle = ItemStack.EMPTY;
        }
        this.insertedEscrow.clear();
        if (tag.contains("InsertedEscrow", Tag.TAG_LIST)) {
            ListTag list = tag.getList("InsertedEscrow", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                ItemStack.parse(registries, list.getCompound(i)).ifPresent(this.insertedEscrow::add);
            }
        }
        this.removedEscrow.clear();
        if (tag.contains("RemovedEscrow", Tag.TAG_LIST)) {
            ListTag list = tag.getList("RemovedEscrow", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                ItemStack.parse(registries, list.getCompound(i)).ifPresent(this.removedEscrow::add);
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider lookupProvider) {
        CompoundTag tag = pkt.getTag();
        if (tag != null) {
            loadAdditional(tag, lookupProvider);
        }
    }
}
