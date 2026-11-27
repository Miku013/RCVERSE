package com.microdrone.mod.client.renderer.hexapod;

import com.microdrone.mod.entity.hexapod.HexapodLeg;
import com.microdrone.mod.entity.hexapod.LegState;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.OptionalDouble;

/**
 * 多脚戦車 視覚的デバッグ描画システム (3D Debug Renderer)
 * 6脚の各関節位置マーカー、骨格ライン、足先目標位置、レイキャスト探索線、接地点を色分け描画
 */
public class HexapodDebugRenderer {

    // 壁や地面を透過してどこからでも見えるデバッグライン用RenderType
    private static final RenderType DEBUG_LINES = RenderType.create(
            "hexapod_debug_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            256,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(3.0)))
                    .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(RenderStateShard.ITEM_ENTITY_TARGET)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setDepthTestState(RenderStateShard.NO_DEPTH_TEST) // 壁貫通（深度テスト無効）
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false)
    );

    public static void render(RcHexapodEntity hexapod, PoseStack poseStack, MultiBufferSource bufferSource) {
        if (!hexapod.isDebugMode()) return;

        VertexConsumer consumer = bufferSource.getBuffer(DEBUG_LINES);
        PoseStack.Pose pose = poseStack.last();
        Vec3 entityPos = hexapod.position();

        for (HexapodLeg leg : hexapod.getLegs()) {
            if (leg == null) continue;

            LegState st = leg.state;
            float r = st.getRed();
            float g = st.getGreen();
            float b = st.getBlue();
            float alpha = 0.95f;

            // GeckoLibモデルの描画位置 (ワールド座標) に完全同期
            // poseStackはエンティティ原点 (entityPos) にあるため、worldPos - entityPos で完全重合
            Vec3 rHip = leg.worldHipPos.subtract(entityPos);
            Vec3 rUpper = leg.worldUpperPos.subtract(entityPos);
            Vec3 rLower = leg.worldLowerPos.subtract(entityPos);
            Vec3 rTip = leg.worldTipPos.subtract(entityPos);

            // 1. 関節間の骨格ライン (Hip ➜ Upper ➜ Lower ➜ Tip)
            line(pose, consumer, rHip, rUpper, r, g, b, alpha);
            line(pose, consumer, rUpper, rLower, r, g, b, alpha);
            line(pose, consumer, rLower, rTip, r, g, b, alpha);

            // 2. 関節マーカーボックス (球体代わりの小さな立方体)
            renderBox(pose, consumer, rHip, 0.04f, 1.0f, 1.0f, 1.0f, 0.9f);       // Hip: 白
            renderBox(pose, consumer, rUpper, 0.035f, 1.0f, 0.8f, 0.2f, 0.9f);    // Upper: 黄色
            renderBox(pose, consumer, rLower, 0.035f, 0.2f, 0.8f, 1.0f, 0.9f);    // Lower (膝): 水色
            renderBox(pose, consumer, rTip, 0.05f, r, g, b, 1.0f);                 // Tip (足先): 状態色

            // 3. レイキャスト探索線 (動的足先の上方 +0.5m ➜ 実際の接地面)
            Vec3 rCastStart = leg.raycastStart.subtract(entityPos);
            Vec3 rHit = leg.groundHitPos.subtract(entityPos);
            line(pose, consumer, rCastStart, rHit, 0.8f, 0.8f, 0.2f, 0.5f);
            // 接地点マーカー (クロスヘア十字)
            renderCrosshair(pose, consumer, rHit, 0.08f, r, g, b, 1.0f);
        }
    }

    private static void line(PoseStack.Pose pose, VertexConsumer consumer, Vec3 p1, Vec3 p2, float r, float g, float b, float a) {
        Matrix4f mat = pose.pose();
        float nx = (float) (p2.x - p1.x);
        float ny = (float) (p2.y - p1.y);
        float nz = (float) (p2.z - p1.z);
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-4f) {
            nx /= len;
            ny /= len;
            nz /= len;
        } else {
            ny = 1.0f;
        }

        consumer.addVertex(mat, (float) p1.x, (float) p1.y, (float) p1.z).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
        consumer.addVertex(mat, (float) p2.x, (float) p2.y, (float) p2.z).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
    }

    private static void renderBox(PoseStack.Pose pose, VertexConsumer consumer, Vec3 center, float halfSize, float r, float g, float b, float a) {
        float x1 = (float) (center.x - halfSize);
        float y1 = (float) (center.y - halfSize);
        float z1 = (float) (center.z - halfSize);
        float x2 = (float) (center.x + halfSize);
        float y2 = (float) (center.y + halfSize);
        float z2 = (float) (center.z + halfSize);

        // 12辺のライン描画
        line(pose, consumer, new Vec3(x1, y1, z1), new Vec3(x2, y1, z1), r, g, b, a);
        line(pose, consumer, new Vec3(x2, y1, z1), new Vec3(x2, y1, z2), r, g, b, a);
        line(pose, consumer, new Vec3(x2, y1, z2), new Vec3(x1, y1, z2), r, g, b, a);
        line(pose, consumer, new Vec3(x1, y1, z2), new Vec3(x1, y1, z1), r, g, b, a);

        line(pose, consumer, new Vec3(x1, y2, z1), new Vec3(x2, y2, z1), r, g, b, a);
        line(pose, consumer, new Vec3(x2, y2, z1), new Vec3(x2, y2, z2), r, g, b, a);
        line(pose, consumer, new Vec3(x2, y2, z2), new Vec3(x1, y2, z2), r, g, b, a);
        line(pose, consumer, new Vec3(x1, y2, z2), new Vec3(x1, y2, z1), r, g, b, a);

        line(pose, consumer, new Vec3(x1, y1, z1), new Vec3(x1, y2, z1), r, g, b, a);
        line(pose, consumer, new Vec3(x2, y1, z1), new Vec3(x2, y2, z1), r, g, b, a);
        line(pose, consumer, new Vec3(x2, y1, z2), new Vec3(x2, y2, z2), r, g, b, a);
        line(pose, consumer, new Vec3(x1, y1, z2), new Vec3(x1, y2, z2), r, g, b, a);
    }

    private static void renderCrosshair(PoseStack.Pose pose, VertexConsumer consumer, Vec3 center, float size, float r, float g, float b, float a) {
        line(pose, consumer, center.add(-size, 0, 0), center.add(size, 0, 0), r, g, b, a);
        line(pose, consumer, center.add(0, -size, 0), center.add(0, size, 0), r, g, b, a);
        line(pose, consumer, center.add(0, 0, -size), center.add(0, 0, size), r, g, b, a);
    }
}
