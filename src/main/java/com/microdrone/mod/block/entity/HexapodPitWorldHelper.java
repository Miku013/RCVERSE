package com.microdrone.mod.block.entity;

import com.microdrone.mod.block.RcPitStationBlock;
import com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * 作業台天板上の多脚ロボットに対するワールド空間座標変換・視線レイキャスト共通ヘルパー。
 * 描画(RcPitStationBlockEntityRenderer)と操作判定(RcPitStationBlock)で100%同一の座標系を使用する。
 */
public final class HexapodPitWorldHelper {

    /** 天板上の基準Yオフセット (RcPitStationBlockEntityRenderer と完全一致) */
    public static final double TABLE_TOP_Y = 0.88;
    /** 天板上の多脚ロボット描画スケール */
    public static final float HEXAPOD_SCALE = 0.65F;
    /** 視線レイキャスト時のクリックしやすさ余裕 (ワールド空間メートル) */
    private static final double HIT_MARGIN = 0.045;
    /** 視線レイキャスト最大距離 */
    private static final double MAX_REACH = 6.0;

    private HexapodPitWorldHelper() {}

    public static float getFacingYRot(BlockState state) {
        Direction facing = state.hasProperty(RcPitStationBlock.FACING)
                ? state.getValue(RcPitStationBlock.FACING)
                : Direction.NORTH;
        return switch (facing) {
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            case EAST -> 270.0F;
            default -> 0.0F;
        };
    }

    /**
     * プレイヤーの視線（クロスヘア）から、作業台上の多脚ロボットのどのスロットを見ているか判定する。
     * (サーバー・クライアント両方で同一結果を返す)
     */
    @Nullable
    public static String raycastSlot(BlockPos pos, BlockState state, Player player) {
        Vec3 eyeWorld = player.getEyePosition();
        Vec3 lookWorld = player.getLookAngle();
        Vec3 endWorld = eyeWorld.add(lookWorld.scale(MAX_REACH));

        // ワールド座標 -> 作業台上の多脚モデルローカル座標へ逆変換
        // 描画変換: translate(pos + (0.5, TABLE_TOP_Y, 0.5)) -> rotateY(yRot) -> scale(HEXAPOD_SCALE)
        // (※RcHexapodRendererの180°とGeoEntityRendererの180°で正味0°のため追加反転なし)
        Vec3 origin = new Vec3(pos.getX() + 0.5, pos.getY() + TABLE_TOP_Y, pos.getZ() + 0.5);
        float yRotRad = (float) Math.toRadians(getFacingYRot(state));

        Vec3 localStart = worldToModelLocal(eyeWorld, origin, yRotRad);
        Vec3 localEnd = worldToModelLocal(endWorld, origin, yRotRad);

        String bestSlot = null;
        double bestDistSq = Double.POSITIVE_INFINITY;
        double localMargin = HIT_MARGIN / HEXAPOD_SCALE;

        for (HexapodModelBoundsLoader.SlotBounds slot : HexapodModelBoundsLoader.getSlots()) {
            Vec3 lc = slot.localCenter();
            double hw = slot.width() * 0.5 + localMargin;
            double hh = slot.height() * 0.5 + localMargin;
            double hl = slot.length() * 0.5 + localMargin;

            AABB box = new AABB(
                    lc.x - hw, lc.y - hh, lc.z - hl,
                    lc.x + hw, lc.y + hh, lc.z + hl
            );
            Optional<Vec3> hit = box.clip(localStart, localEnd);
            if (hit.isPresent()) {
                double dSq = hit.get().distanceToSqr(localStart);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestSlot = slot.slotName();
                }
            }
        }
        return bestSlot;
    }

    private static Vec3 worldToModelLocal(Vec3 worldPos, Vec3 origin, float yRotRad) {
        double dx = worldPos.x - origin.x;
        double dy = worldPos.y - origin.y;
        double dz = worldPos.z - origin.z;

        // rotateY(yRotRad) の逆回転: rotateY(-yRotRad)
        // 正回転: x' = x*cos + z*sin, z' = -x*sin + z*cos
        // 逆回転: x  = x'*cos - z'*sin, z = x'*sin + z'*cos
        double cos = Math.cos(yRotRad);
        double sin = Math.sin(yRotRad);
        double rx = dx * cos - dz * sin;
        double rz = dx * sin + dz * cos;

        return new Vec3(rx / HEXAPOD_SCALE, dy / HEXAPOD_SCALE, rz / HEXAPOD_SCALE);
    }
}
