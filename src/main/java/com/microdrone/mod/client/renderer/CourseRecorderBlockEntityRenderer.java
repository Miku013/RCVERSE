package com.microdrone.mod.client.renderer;

import com.microdrone.mod.block.road.CourseRecorderBlock;
import com.microdrone.mod.block.road.CourseRecorderBlockEntity;
import com.microdrone.mod.client.gui.CourseRecorderScreen;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/**
 * コースレコーダーのゴーストプレビューレンダラー
 * GUI（CourseRecorderScreen）を開いている間、ワールド上に回転・オフセットを反映した
 * 各マーカー位置（始点・終点・土台・接続軌道）を半透明ゴーストとしてリアルタイム描画
 */
public class CourseRecorderBlockEntityRenderer implements BlockEntityRenderer<CourseRecorderBlockEntity> {

    // どこからでも壁や地形を透過（深度無視）して見えるハイライトライン用RenderType
    private static final RenderType SEE_THROUGH_LINES = RenderType.create(
            "course_marker_highlight",
            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR_NORMAL,
            com.mojang.blaze3d.vertex.VertexFormat.Mode.LINES,
            256,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(net.minecraft.client.renderer.RenderStateShard.RENDERTYPE_LINES_SHADER)
                    .setLineState(new net.minecraft.client.renderer.RenderStateShard.LineStateShard(java.util.OptionalDouble.of(4.0)))
                    .setLayeringState(net.minecraft.client.renderer.RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(net.minecraft.client.renderer.RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(net.minecraft.client.renderer.RenderStateShard.ITEM_ENTITY_TARGET)
                    .setWriteMaskState(net.minecraft.client.renderer.RenderStateShard.COLOR_WRITE)
                    .setDepthTestState(net.minecraft.client.renderer.RenderStateShard.NO_DEPTH_TEST) // 壁貫通（深度テスト無効）！
                    .setCullState(net.minecraft.client.renderer.RenderStateShard.NO_CULL)
                    .createCompositeState(false)
    );

    public CourseRecorderBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public boolean shouldRenderOffScreen(CourseRecorderBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 512;
    }

    @Override
    public AABB getRenderBoundingBox(CourseRecorderBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(512);
    }

    @Override
    public void render(CourseRecorderBlockEntity be, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Minecraft mc = Minecraft.getInstance();
        CourseRecorderBlockEntity.BlueprintData bp = null;
        int manualRotation = 0;

        if (mc.screen instanceof CourseRecorderScreen screen && screen.getBlockPos().equals(be.getBlockPos())) {
            // GUI操作中はGUI画面の選択・回転状態をリアルタイム表示
            bp = screen.getCurrentBlueprint();
            manualRotation = screen.getRotationSteps();
        } else if (mc.screen instanceof com.microdrone.mod.client.gui.CourseSegmentEditScreen segScreen && segScreen.getRecorderPos().equals(be.getBlockPos())) {
            // 区間編集画面操作中も設計図と回転をリアルタイム表示
            bp = segScreen.getBlueprint();
            manualRotation = be.getPreviewRotationSteps();
        } else if (be.isPreviewActive()) {
            // GUIを閉じた後も確定前なら持続的にゴーストを表示して周囲を歩いて確認可能
            bp = be.getCachedPreviewBlueprint();
            manualRotation = be.getPreviewRotationSteps();
        }

        if (bp == null || bp.markers == null || bp.markers.isEmpty()) return;

        // 回転ステップ数の計算
        Direction recordedFacing = Direction.byName(bp.recorderFacing);
        if (recordedFacing == null) recordedFacing = Direction.NORTH;

        Direction currentFacing = be.getBlockState().hasProperty(CourseRecorderBlock.FACING)
                ? be.getBlockState().getValue(CourseRecorderBlock.FACING)
                : Direction.NORTH;

        int baseSteps = 0;
        Direction temp = recordedFacing;
        while (temp != currentFacing && baseSteps < 4) {
            temp = temp.getClockWise();
            baseSteps++;
        }
        int totalSteps = (baseSteps + manualRotation) % 4;

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());
        PoseStack.Pose pose = poseStack.last();

        // 終点マーカーの回転後座標をIDごとにキャッシュ（接続線描画用）
        Map<Integer, double[]> endCoords = new HashMap<>();
        for (CourseRecorderBlockEntity.MarkerEntry marker : bp.markers) {
            if ("end".equalsIgnoreCase(marker.type)) {
                int[] rot = CourseRecorderBlockEntity.rotateCoords(marker.relX, marker.relZ, totalSteps);
                endCoords.put(marker.id, new double[]{rot[0], marker.relY, rot[1]});
            }
        }

        // 選択中マーカーIDの取得
        int selectedMarkerId = (mc.screen instanceof CourseRecorderScreen sc && sc.getBlockPos().equals(be.getBlockPos()))
                ? sc.getSelectedMarkerId()
                : be.getSelectedMarkerId();

        // 各マーカーおよび土台のゴースト枠線を描画
        for (CourseRecorderBlockEntity.MarkerEntry marker : bp.markers) {
            int[] rot = CourseRecorderBlockEntity.rotateCoords(marker.relX, marker.relZ, totalSteps);
            float rx = (float) rot[0];
            float ry = (float) marker.relY;
            float rz = (float) rot[1];

            Direction origFacing = Direction.byName(marker.facing);
            Direction facing = CourseRecorderBlockEntity.rotateFacing(origFacing, totalSteps);

            boolean isStart = "start".equalsIgnoreCase(marker.type);

            // マーカー本体ボックス
            // 始点: 蛍光イエロー (1.0, 0.9, 0.1), 終点: シアン (0.0, 0.9, 1.0)
            float mr = isStart ? 1.0f : 0.0f;
            float mg = 0.9f;
            float mb = isStart ? 0.1f : 1.0f;
            float ma = 0.85f;

            renderBox(pose, consumer, rx, ry, rz, rx + 1.0f, ry + 0.2f, rz + 1.0f, mr, mg, mb, ma);

            // 直下の土台ブロック枠（薄いストーングレー）
            renderBox(pose, consumer, rx, ry - 1.0f, rz, rx + 1.0f, ry, rz + 1.0f, 0.6f, 0.7f, 0.85f, 0.45f);

            // マーカー進行方向を示す矢印インジケータ（上面に描画）
            renderFacingArrow(pose, consumer, rx + 0.5f, ry + 0.22f, rz + 0.5f, facing, mr, mg, mb, 0.9f);

            // 始点から終点への接続ライン（グリーン）
            if (isStart && marker.linkedEndId != null && endCoords.containsKey(marker.linkedEndId)) {
                double[] endPos = endCoords.get(marker.linkedEndId);
                float ex = (float) endPos[0] + 0.5f;
                float ey = (float) endPos[1] + 0.1f;
                float ez = (float) endPos[2] + 0.5f;

                float sx = rx + 0.5f;
                float sy = ry + 0.1f;
                float sz = rz + 0.5f;

                line(pose, consumer, sx, sy, sz, ex, ey, ez, 0.2f, 1.0f, 0.5f, 0.75f);
            }

            // ★ 選択中マーカー: どこからでも壁や山・地下を透過して見える目印枠＆光柱ビーコン！
            if (marker.id == selectedMarkerId) {
                VertexConsumer seeThrough = bufferSource.getBuffer(SEE_THROUGH_LINES);
                float pulse = (float) (0.8 + 0.2 * Math.sin((System.currentTimeMillis() % 1500) / 1500.0 * Math.PI * 2));
                // ビビッドなネオンゴールドの壁貫通枠線
                renderBox(pose, seeThrough, rx - 0.06f, ry - 0.06f, rz - 0.06f, rx + 1.06f, ry + 0.32f, rz + 1.06f, 1.0f, 0.7f, 0.0f, pulse);
                // 上空へ伸びる光の柱（高さ30mビーコンライン）
                line(pose, seeThrough, rx + 0.5f, ry + 0.32f, rz + 0.5f, rx + 0.5f, ry + 30.0f, rz + 0.5f, 1.0f, 0.8f, 0.1f, pulse * 0.9f);
                // 進行方向の矢印（壁貫通）
                renderFacingArrow(pose, seeThrough, rx + 0.5f, ry + 0.34f, rz + 0.5f, facing, 1.0f, 0.85f, 0.2f, pulse);
            }
        }
    }

    private void renderFacingArrow(PoseStack.Pose pose, VertexConsumer consumer, float cx, float cy, float cz, Direction facing, float r, float g, float b, float a) {
        float fwdX = facing.getStepX() * 0.4f;
        float fwdZ = facing.getStepZ() * 0.4f;
        float tipX = cx + fwdX;
        float tipZ = cz + fwdZ;

        // 矢印の主線
        line(pose, consumer, cx, cy, cz, tipX, cy, tipZ, r, g, b, a);

        // 矢印の先端の羽
        float sideX = -facing.getStepZ() * 0.15f;
        float sideZ = facing.getStepX() * 0.15f;
        line(pose, consumer, tipX, cy, tipZ, tipX - fwdX * 0.35f + sideX, cy, tipZ - fwdZ * 0.35f + sideZ, r, g, b, a);
        line(pose, consumer, tipX, cy, tipZ, tipX - fwdX * 0.35f - sideX, cy, tipZ - fwdZ * 0.35f - sideZ, r, g, b, a);
    }

    private void renderBox(PoseStack.Pose pose, VertexConsumer consumer,
                           float minX, float minY, float minZ,
                           float maxX, float maxY, float maxZ,
                           float r, float g, float b, float a) {
        // 下面 4本
        line(pose, consumer, minX, minY, minZ, maxX, minY, minZ, r, g, b, a);
        line(pose, consumer, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, a);
        line(pose, consumer, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
        line(pose, consumer, minX, minY, maxZ, minX, minY, minZ, r, g, b, a);

        // 上面 4本
        line(pose, consumer, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, a);
        line(pose, consumer, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, a);
        line(pose, consumer, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
        line(pose, consumer, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, a);

        // 垂直の柱 4本
        line(pose, consumer, minX, minY, minZ, minX, maxY, minZ, r, g, b, a);
        line(pose, consumer, maxX, minY, minZ, maxX, maxY, minZ, r, g, b, a);
        line(pose, consumer, maxX, minY, maxZ, maxX, maxY, maxZ, r, g, b, a);
        line(pose, consumer, minX, minY, maxZ, minX, maxY, maxZ, r, g, b, a);
    }

    private void line(PoseStack.Pose pose, VertexConsumer consumer,
                      float x1, float y1, float z1,
                      float x2, float y2, float z2,
                      float r, float g, float b, float a) {
        Matrix4f mat = pose.pose();
        float nx = x2 - x1;
        float ny = y2 - y1;
        float nz = z2 - z1;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-5f) {
            nx /= len;
            ny /= len;
            nz /= len;
        } else {
            ny = 1.0f;
        }
        consumer.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
        consumer.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
    }
}
