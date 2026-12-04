package com.microdrone.mod.client.gui;

import com.microdrone.mod.block.entity.HexapodPitWorldHelper;
import com.microdrone.mod.block.entity.RcCarPitWorldHelper;
import com.microdrone.mod.block.entity.RcPitStationBlockEntity;
import com.microdrone.mod.item.DroneBatteryItem;
import com.microdrone.mod.item.DroneMotorItem;
import com.microdrone.mod.item.RcCarItem;
import com.microdrone.mod.item.RcHexapodItem;
import com.microdrone.mod.item.RcTireItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * インワールド3D分解整備用クロスヘアHUD。
 * 作業台上の多脚ロボットのスロットに照準を合わせたとき、部位名・装着状態・操作ガイドを画面中央下へ表示します。
 */
public class HexapodPitWorldHudOverlay {

    public static void register() {
        NeoForge.EVENT_BUS.register(new HexapodPitWorldHudOverlay());
    }

    @SubscribeEvent
    public void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.level == null) return;
        if (!(mc.hitResult instanceof BlockHitResult bhr) || mc.hitResult.getType() != HitResult.Type.BLOCK) return;

        Level level = mc.level;
        Player player = mc.player;
        BlockPos pos = bhr.getBlockPos();
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof RcPitStationBlockEntity station)) return;

        ItemStack vehicle = station.getStoredVehicle();
        if (vehicle.isEmpty()) return;

        // RCカー整備中のクロスヘアHUD
        if (vehicle.getItem() instanceof RcCarItem) {
            if (!station.isMaintenanceOpen()) return;
            renderCarTireHud(event.getGuiGraphics(), mc.font, pos, station, vehicle, player);
            return;
        }

        if (!(vehicle.getItem() instanceof RcHexapodItem)) return;
        if (!station.isMaintenanceOpen() || station.clientExteriorLift < 0.35f) return;

        String hitSlot = HexapodPitWorldHelper.raycastSlot(pos, station.getBlockState(), player);
        GuiGraphics graphics = event.getGuiGraphics();
        Font font = mc.font;
        int cx = graphics.guiWidth() / 2;
        int baseY = graphics.guiHeight() / 2 + 16;

        String line1;
        String line2;
        int borderColor;

        if (hitSlot != null) {
            CustomData customData = vehicle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            CompoundTag tag = customData.copyTag();
            ItemStack held = player.getMainHandItem();

            if ("slot_battery".equals(hitSlot)) {
                ItemStack installed = tag.contains("InstalledBattery")
                        ? ItemStack.parseOptional(level.registryAccess(), tag.getCompound("InstalledBattery"))
                        : ItemStack.EMPTY;
                line1 = "§b🔋 バッテリー §f: " + (installed.isEmpty() ? "§7[未装着]" : "§a" + installed.getHoverName().getString());
                if (held.getItem() instanceof DroneBatteryItem) {
                    line2 = "§e[右クリック] §f" + held.getHoverName().getString() + " を装着/交換";
                } else if (held.isEmpty() && !installed.isEmpty()) {
                    line2 = "§e[素手右クリック] §fバッテリーを取り外す";
                } else {
                    line2 = "§7バッテリーを持って右クリックで交換 / スニーク右クリックで確定";
                }
                borderColor = 0xFF38BDF8;
            } else if ("slot_motor".equals(hitSlot)) {
                ItemStack installed = tag.contains("InstalledMotor")
                        ? ItemStack.parseOptional(level.registryAccess(), tag.getCompound("InstalledMotor"))
                        : ItemStack.EMPTY;
                line1 = "§6⚙ モーター §f: " + (installed.isEmpty() ? "§7[未装着]" : "§a" + installed.getHoverName().getString());
                if (held.getItem() instanceof DroneMotorItem) {
                    line2 = "§e[右クリック] §f" + held.getHoverName().getString() + " を装着/交換";
                } else if (held.isEmpty() && !installed.isEmpty()) {
                    line2 = "§e[素手右クリック] §fモーターを取り外す";
                } else {
                    line2 = "§7モーターを持って右クリックで交換 / スニーク右クリックで確定";
                }
                borderColor = 0xFFF59E0B;
            } else if ("weapon_top".equals(hitSlot)) {
                line1 = "§e🔫 上面武装スロット §8[準備中]";
                line2 = "§7次期フェーズで武装換装を実装予定";
                borderColor = 0xFFF97316;
            } else {
                return;
            }
        } else {
            line1 = "§b[整備モード] §fパーツ枠に照準を合わせて右クリック";
            line2 = "§7[スニーク右クリック] 整備確定＆外装閉鎖  §8(離れるとキャンセル)";
            borderColor = 0xFF475569;
        }

        int w = Math.max(font.width(line1), font.width(line2)) + 14;
        int x = cx - w / 2;
        graphics.fill(x, baseY, x + w, baseY + 26, 0xCC0B1120);
        graphics.renderOutline(x, baseY, w, 26, borderColor);
        graphics.drawCenteredString(font, line1, cx, baseY + 4, 0xFFFFFF);
        graphics.drawCenteredString(font, line2, cx, baseY + 15, 0xCBD5E1);
    }

    private void renderCarTireHud(GuiGraphics graphics, Font font, BlockPos pos,
                                  RcPitStationBlockEntity station, ItemStack vehicle, Player player) {
        boolean includeInternal = station.clientExteriorLift > 0.35f;
        String hitSlot = RcCarPitWorldHelper.raycastAnySlot(pos, station.getBlockState(), vehicle, player, includeInternal);
        int cx = graphics.guiWidth() / 2;
        int baseY = graphics.guiHeight() / 2 + 16;

        String line1;
        String line2;
        int borderColor;

        if (hitSlot != null) {
            CustomData customData = vehicle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            CompoundTag tag = customData.copyTag();
            ItemStack held = player.getMainHandItem();

            if (RcCarPitWorldHelper.SLOT_BATTERY.equals(hitSlot)) {
                ItemStack installed = tag.contains("InstalledBattery")
                        ? ItemStack.parseOptional(player.level().registryAccess(), tag.getCompound("InstalledBattery"))
                        : ItemStack.EMPTY;
                line1 = "§b🔋 バッテリー §f: " + (installed.isEmpty() ? "§7[未装着]" : "§a" + installed.getHoverName().getString());
                if (held.getItem() instanceof DroneBatteryItem) {
                    line2 = "§e[右クリック] §f" + held.getHoverName().getString() + " を装着/交換";
                } else if (held.isEmpty() && !installed.isEmpty()) {
                    line2 = "§e[素手右クリック] §fバッテリーを取り外す";
                } else {
                    line2 = "§7バッテリーを持って右クリックで交換 / スニーク右クリックで確定";
                }
                borderColor = 0xFF38BDF8;
            } else if (RcCarPitWorldHelper.SLOT_MOTOR.equals(hitSlot)) {
                ItemStack installed = tag.contains("InstalledMotor")
                        ? ItemStack.parseOptional(player.level().registryAccess(), tag.getCompound("InstalledMotor"))
                        : ItemStack.EMPTY;
                line1 = "§6⚙ モーター §f: " + (installed.isEmpty() ? "§7[未装着]" : "§a" + installed.getHoverName().getString());
                if (held.getItem() instanceof DroneMotorItem) {
                    line2 = "§e[右クリック] §f" + held.getHoverName().getString() + " を装着/交換";
                } else if (held.isEmpty() && !installed.isEmpty()) {
                    line2 = "§e[素手右クリック] §fモーターを取り外す";
                } else {
                    line2 = "§7モーターを持って右クリックで交換 / スニーク右クリックで確定";
                }
                borderColor = 0xFFF59E0B;
            } else {
                boolean isFront = RcCarPitWorldHelper.SLOT_TIRE_FRONT.equals(hitSlot);
                String nbtKey = isFront ? "FrontTire" : "RearTire";
                String currentId = tag.contains(nbtKey) ? tag.getString(nbtKey) : "normal";
                RcTireItem.TireType currentType = RcTireItem.TireType.fromId(currentId);

                String posLabel = isFront ? "§b前輪 (FRONT)" : "§a後輪 (REAR)";
                line1 = "🛞 " + posLabel + " §f: " + currentType.getColor() + currentType.getId().toUpperCase();

                if (held.getItem() instanceof RcTireItem heldTire) {
                    if (heldTire.getTireType() == currentType) {
                        line2 = "§7すでに同じタイヤが装着されています";
                    } else {
                        line2 = "§e[右クリック] §f" + held.getHoverName().getString() + " に交換";
                    }
                } else {
                    line2 = "§7タイヤを持って右クリックで交換 / スニーク右クリックで確定";
                }
                borderColor = isFront ? 0xFF38BDF8 : 0xFF4ADE80;
            }
        } else {
            line1 = "§b[RCカー 3D分解整備] §fタイヤ・バッテリー・モーターに照準を合わせて右クリック";
            line2 = "§7[スニーク右クリック / 枠外素手クリック] 確定＆外装閉鎖  §8(離れるとロールバック)";
            borderColor = 0xFF475569;
        }

        int w = Math.max(font.width(line1), font.width(line2)) + 14;
        int x = cx - w / 2;
        graphics.fill(x, baseY, x + w, baseY + 26, 0xCC0B1120);
        graphics.renderOutline(x, baseY, w, 26, borderColor);
        graphics.drawCenteredString(font, line1, cx, baseY + 4, 0xFFFFFF);
        graphics.drawCenteredString(font, line2, cx, baseY + 15, 0xCBD5E1);
    }
}
