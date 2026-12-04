package com.microdrone.mod.network;

import com.microdrone.mod.MicroDroneMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 多脚ロボット3D分解整備ピット作業台:
 * プレイヤーの手持ちパーツと機体スロット(slot_battery / slot_motor)の交換・取り外し・機体取り出しを
 * サーバー権威で安全に同期実行するパケット
 */
public record UpdateHexapodPitPartsPayload(
        BlockPos blockPos,
        String slotName,
        int playerInvSlot
) implements CustomPacketPayload {

    public static final Type<UpdateHexapodPitPartsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "update_hexapod_pit_parts"));

    public static final StreamCodec<ByteBuf, UpdateHexapodPitPartsPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, UpdateHexapodPitPartsPayload::blockPos,
            ByteBufCodecs.STRING_UTF8, UpdateHexapodPitPartsPayload::slotName,
            ByteBufCodecs.VAR_INT, UpdateHexapodPitPartsPayload::playerInvSlot,
            UpdateHexapodPitPartsPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
