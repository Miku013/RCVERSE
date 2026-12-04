package com.microdrone.mod.network;

import com.microdrone.mod.MicroDroneMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * コースレコーダー操作パケット (クライアント -> サーバー)
 */
public record CourseRecorderPayload(
        BlockPos pos,
        String courseName,
        int scanRadius,
        int scanHeight,
        boolean autoExcavate,
        int rotationSteps, // 0=0°(ブロック向き自動), 1=+90°時計回り, 2=+180°反転, 3=+270°反時計回り
        int action // 0=設定保存, 1=スキャン＆記録保存, 2=コース召喚展開
) implements CustomPacketPayload {

    // 互換性フェイルセーフ: 古い引数6個の呼び出しにも対応
    public CourseRecorderPayload(BlockPos pos, String courseName, int scanRadius, int scanHeight, boolean autoExcavate, int action) {
        this(pos, courseName, scanRadius, scanHeight, autoExcavate, 0, action);
    }

    public static final Type<CourseRecorderPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "course_recorder"));

    public static final StreamCodec<ByteBuf, CourseRecorderPayload> STREAM_CODEC = StreamCodec.of(
            (buf, val) -> {
                BlockPos.STREAM_CODEC.encode(buf, val.pos());
                ByteBufCodecs.STRING_UTF8.encode(buf, val.courseName());
                buf.writeInt(val.scanRadius());
                buf.writeInt(val.scanHeight());
                buf.writeBoolean(val.autoExcavate());
                buf.writeInt(val.rotationSteps());
                buf.writeInt(val.action());
            },
            buf -> new CourseRecorderPayload(
                    BlockPos.STREAM_CODEC.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readBoolean(),
                    buf.readInt(),
                    buf.readInt()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
