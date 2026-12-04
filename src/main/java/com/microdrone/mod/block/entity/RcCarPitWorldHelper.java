package com.microdrone.mod.block.entity;

import com.microdrone.mod.config.car.CarConfig;
import com.microdrone.mod.config.car.CarConfigManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * 作業台天板上のRCカーに対するワールド空間座標変換・前後輪視線レイキャスト共通ヘルパー。
 * 描画(RcPitStationBlockEntityRenderer)と操作判定(RcPitStationBlock)で100%同一の座標系を使用する。
 */
public final class RcCarPitWorldHelper {

    public static final String SLOT_TIRE_FRONT = "slot_tire_front";
    public static final String SLOT_TIRE_REAR = "slot_tire_rear";

    /** RcPitStationBlockEntityRenderer と完全一致する基準配置定数 */
    public static final double TABLE_TOP_Y = 0.88;
    public static final double CAR_DISPLAY_Y_OFFSET = 0.02;
    public static final float CAR_DISPLAY_SCALE = 0.65F;
    /** RcCarGeoRenderer の 1/5 縮小率 */
    private static final float CAR_ENTITY_BASE_SCALE = 0.20F;

    /** 視線レイキャストのクリックしやすさ余裕 (ワールド空間メートル) */
    private static final double HIT_MARGIN = 0.04;
    private static final double MAX_REACH = 6.0;

    public record WheelSlotBox(String slotName, Vec3 localCenter, double width, double height, double length) {}

    private RcCarPitWorldHelper() {}

    /**
     * アイテムNBTからRCカーのスケール倍率（CarConfig.properties.scale）を解決
     */
    public static float resolveConfigScale(ItemStack carStack) {
        String variant = "default";
        if (!carStack.isEmpty()) {
            CustomData customData = carStack.get(DataComponents.CUSTOM_DATA);
            if (customData != null) {
                CompoundTag tag = customData.copyTag();
                if (tag.contains("Variant", 8)) {
                    variant = tag.getString("Variant");
                } else if (tag.contains("VariantId", 8)) {
                    variant = tag.getString("VariantId");
                }
            }
            if ("default".equals(variant) && carStack.has(DataComponents.CUSTOM_NAME)) {
                String plain = carStack.getHoverName().getString().trim();
                if (!plain.isEmpty()) variant = plain;
            }
        }
        CarConfig cfg = CarConfigManager.getConfig(variant);
        return (cfg != null && cfg.properties != null && cfg.properties.scale > 0.1F) ? cfg.properties.scale : 1.0F;
    }

    /**
     * 作業台天板上のローカル空間（translate(0.5, 0.88, 0.5) -> rotateY(yRot) 後）における4輪ボックス一覧を返す
     */
    public static List<WheelSlotBox> getWheelBoxes(ItemStack carStack) {
        float s = CAR_DISPLAY_SCALE * CAR_ENTITY_BASE_SCALE * resolveConfigScale(carStack);
        // 標準RCカー/86のホイール座標（Blockbench px -> 1/16ブロック換算）
        double wx = (10.8 / 16.0) * s;
        double wy = CAR_DISPLAY_Y_OFFSET + (5.2 / 16.0) * s;
        double frontZ = (-17.2 / 16.0) * s;
        double rearZ = (19.5 / 16.0) * s;

        double boxW = Math.max(0.065, (6.0 / 16.0) * s);
        double boxH = Math.max(0.075, (10.5 / 16.0) * s);
        double boxL = Math.max(0.085, (11.0 / 16.0) * s);

        return List.of(
                new WheelSlotBox(SLOT_TIRE_FRONT, new Vec3(-wx, wy, frontZ), boxW, boxH, boxL),
                new WheelSlotBox(SLOT_TIRE_FRONT, new Vec3(wx, wy, frontZ), boxW, boxH, boxL),
                new WheelSlotBox(SLOT_TIRE_REAR, new Vec3(-wx, wy, rearZ), boxW, boxH, boxL),
                new WheelSlotBox(SLOT_TIRE_REAR, new Vec3(wx, wy, rearZ), boxW, boxH, boxL)
        );
    }

    /**
     * プレイヤーの視線（クロスヘア）から、作業台上のRCカーの前輪／後輪どちらを狙っているか判定する
     */
    @Nullable
    public static String raycastTireSlot(BlockPos pos, BlockState state, ItemStack carStack, Player player) {
        Vec3 eyeWorld = player.getEyePosition();
        Vec3 lookWorld = player.getLookAngle();
        Vec3 endWorld = eyeWorld.add(lookWorld.scale(MAX_REACH));

        Vec3 origin = new Vec3(pos.getX() + 0.5, pos.getY() + TABLE_TOP_Y, pos.getZ() + 0.5);
        float yRotRad = (float) Math.toRadians(HexapodPitWorldHelper.getFacingYRot(state));

        Vec3 localStart = worldToTableLocal(eyeWorld, origin, yRotRad);
        Vec3 localEnd = worldToTableLocal(endWorld, origin, yRotRad);

        String bestSlot = null;
        double bestDistSq = Double.POSITIVE_INFINITY;

        for (WheelSlotBox wb : getWheelBoxes(carStack)) {
            Vec3 lc = wb.localCenter();
            double hw = wb.width() * 0.5 + HIT_MARGIN;
            double hh = wb.height() * 0.5 + HIT_MARGIN;
            double hl = wb.length() * 0.5 + HIT_MARGIN;

            AABB box = new AABB(
                    lc.x - hw, lc.y - hh, lc.z - hl,
                    lc.x + hw, lc.y + hh, lc.z + hl
            );
            Optional<Vec3> hit = box.clip(localStart, localEnd);
            if (hit.isPresent()) {
                double dSq = hit.get().distanceToSqr(localStart);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestSlot = wb.slotName();
                }
            }
        }
        return bestSlot;
    }

    private static Vec3 worldToTableLocal(Vec3 worldPos, Vec3 origin, float yRotRad) {
        double dx = worldPos.x - origin.x;
        double dy = worldPos.y - origin.y;
        double dz = worldPos.z - origin.z;

        double cos = Math.cos(yRotRad);
        double sin = Math.sin(yRotRad);
        double rx = dx * cos - dz * sin;
        double rz = dx * sin + dz * cos;
        return new Vec3(rx, dy, rz);
    }
}
