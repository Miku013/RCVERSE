package com.microdrone.mod.client.renderer.hexapod;

import com.microdrone.mod.entity.hexapod.HexapodLeg;
import com.microdrone.mod.entity.hexapod.LegState;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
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

        for (HexapodLeg leg : hexapod.getLegs()) {
            if (leg == null) continue;

            LegState st = leg.state;
            float r = st.getRed();
            float g = st.getGreen();
            float b = st.getBlue();
            float alpha = 0.95f;

            // モデルと100%同一の車体ローカル座標を使用 (poseStackの回転と完全同期し、旋回に100%追従)
            Vec3 rHip = leg.localHipPos;
            Vec3 rUpper = leg.localUpperPos;
            Vec3 rLower = leg.localLowerPos;
            Vec3 rTip = leg.localTipPos;

            // 1. 関節間の骨格ライン (Hip ➜ Upper ➜ Lower ➜ Tip)
            line(pose, consumer, rHip, rUpper, r, g, b, alpha);
            line(pose, consumer, rUpper, rLower, r, g, b, alpha);
            line(pose, consumer, rLower, rTip, r, g, b, alpha);

            // 2. 関節マーカーボックス (球体代わりの小さな立方体)
            renderBox(pose, consumer, rHip, 0.04f, 1.0f, 1.0f, 1.0f, 0.9f);       // Hip: 白
            renderBox(pose, consumer, rUpper, 0.035f, 1.0f, 0.8f, 0.2f, 0.9f);    // Upper: 黄色
            renderBox(pose, consumer, rLower, 0.035f, 0.2f, 0.8f, 1.0f, 0.9f);    // Lower (膝): 水色

            boolean isWall = leg.terrainInfo != null && leg.terrainInfo.isWallContact();
            if (isWall) {
                // 壁面突っ張り接触: 足先仮想球体を金色・黄色で強調表示
                renderBox(pose, consumer, rTip, 0.065f, 1.0f, 0.85f, 0.1f, 1.0f);
            } else {
                renderBox(pose, consumer, rTip, 0.05f, r, g, b, 1.0f);                 // Tip (足先): 状態色
            }

            // 3. レイキャスト探索線 (足先の上方 +0.6m ➜ 実際の接地面 rTip)
            // ワールドY差分(groundHitPos.y - hexapod.getY())による描画フレーム(PartialTick)非同期ジッターを完全排除し、
            // 完全に静止した車体ローカル座標系(rTip)に100%同期
            Vec3 rHit = rTip;
            Vec3 rCastStart = new Vec3(rTip.x, rTip.y + 0.6, rTip.z);
            line(pose, consumer, rCastStart, rHit, 0.8f, 0.8f, 0.2f, 0.6f);
            // 接地点マーカー (クロスヘア十字)
            renderCrosshair(pose, consumer, rHit, 0.08f, isWall ? 1.0f : r, isWall ? 0.85f : g, isWall ? 0.1f : b, 1.0f);

            // 4. 地形法線・障害物可視化 (TerrainAnalyzer連携)
            if (leg.terrainInfo != null && leg.terrainInfo.isWalkable()) {
                Vec3 norm = leg.terrainInfo.normal();
                Vec3 rNormEnd = rHit.add(norm.x * 0.25, norm.y * 0.25, norm.z * 0.25);
                float nR = isWall ? 1.0f : 0.2f;
                float nG = isWall ? 0.85f : 0.9f;
                float nB = isWall ? 0.1f : 1.0f;
                line(pose, consumer, rHit, rNormEnd, nR, nG, nB, 0.9f); // 法線: 壁面は黄色、地面はシアン

                if (leg.terrainInfo.hasObstacleAhead()) {
                    // 障害物警告: 接地点から前方へ赤いライン
                    Vec3 rObs = rHit.add(0, leg.terrainInfo.stepHeight(), 0.3);
                    line(pose, consumer, rHit, rObs, 1.0f, 0.1f, 0.1f, 0.9f);
                    renderBox(pose, consumer, rObs, 0.04f, 1.0f, 0.2f, 0.2f, 0.9f);
                }
            }

            // 5. 足場選択候補地点の可視化 (FootPlacementPlanner連携: 緑=最適, 黄=条件悪, 赤=不可)
            if (leg.candidates != null && !leg.candidates.isEmpty()) {
                for (com.microdrone.mod.entity.hexapod.FootCandidate cand : leg.candidates) {
                    Vec3 off = cand.localOffset();
                    Vec3 cPos = rHit.add(off.x, off.y, off.z);

                    if (cand.isBest()) {
                        // 最適な接地候補: 鮮やかな緑 + 接続線
                        renderBox(pose, consumer, cPos, 0.035f, 0.1f, 1.0f, 0.2f, 0.95f);
                        line(pose, consumer, rHit, cPos, 0.1f, 1.0f, 0.2f, 0.7f);
                    } else if (!cand.isWalkable()) {
                        // 接地不可: 赤
                        renderBox(pose, consumer, cPos, 0.025f, 1.0f, 0.1f, 0.1f, 0.8f);
                    } else if (cand.score() < 65.0) {
                        // 条件が悪い (傾斜・高低差大): 黄色
                        renderBox(pose, consumer, cPos, 0.025f, 1.0f, 0.85f, 0.1f, 0.8f);
                    } else {
                        // 良好な候補: 薄い緑
                        renderBox(pose, consumer, cPos, 0.025f, 0.4f, 0.9f, 0.4f, 0.6f);
                    }
                }
            }
        }

        // =========================================================================
        // 6. 胴体・兵装 部位別仮想当たり判定 (VirtualBodyCollider) の可視化 (保護対策 #3)
        // RcHexapodRenderer 側で既に bodyYOffset 適用済みのため二重加算せず、
        // 各部位のローカル中心(x, y, z)と実寸サイズをモデルに100%重ねて描画
        // (body=シアン, weapon_*=オレンジ, 衝突検知中=赤)
        // =========================================================================
        com.microdrone.mod.entity.hexapod.VirtualBodyCollider col = hexapod.getBodyCollider();
        if (col != null) {
            for (com.microdrone.mod.entity.hexapod.VirtualBodyCollider.ColliderPart part : col.getParts()) {
                if (!part.isEnabled()) continue;
                Vec3 lc = part.getLocalCenter();
                double hw = part.getWidth() * 0.5;
                double hh = part.getHeight() * 0.5;
                double hl = part.getLength() * 0.5;

                float cr, cg, cb;
                if (part.isColliding() || (!part.isWeapon() && col.isColliding())) {
                    cr = 1.0f; cg = 0.2f; cb = 0.2f; // 衝突検知中: 赤
                } else if (part.isWeapon()) {
                    cr = 1.0f; cg = 0.65f; cb = 0.1f; // 将来の兵装部位: オレンジ
                } else {
                    cr = 0.2f; cg = 0.9f; cb = 1.0f; // 胴体メイン: シアン(水色)
                }

                renderBoundingBox(
                        pose, consumer,
                        lc.x - hw, lc.y - hh, lc.z - hl,
                        lc.x + hw, lc.y + hh, lc.z + hl,
                        cr, cg, cb, 0.95f
                );
            }
        }
    }

    /**
     * スロット名に対応する装着中パーツ ItemStack を取得 (将来の武装・タイヤ・他パーツにも汎用拡張可能)
     */
    private static ItemStack resolveInstalledPartStack(RcHexapodEntity hexapod, String slotName) {
        return switch (slotName) {
            case "slot_battery" -> hexapod.getInstalledBattery();
            case "slot_motor" -> hexapod.getInstalledMotor();
            default -> ItemStack.EMPTY;
        };
    }

    /**
     * ピット作業台3D整備モード専用:
     * パス1: 交換可能部位(slot_battery / slot_motor / weapon_top)の仮想当たり判定ハイライト枠を描画
     * パス2: 装着中パーツの ItemStack をスロット枠中央に実物3Dアイテムとしてレンダリング
     */
    public static void renderPitSlots(RcHexapodEntity hexapod, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // 外装が半分以上開いてから交換可能部位をハイライト＆パーツ表示 (外装リフト演出との連動)
        float alphaScale = Mth.clamp((hexapod.exteriorLiftOffset - 0.15f) / 0.5f, 0.0f, 1.0f);
        if (alphaScale <= 0.01f) return;

        var slots = com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader.getSlots();

        // パス1: 全スロットのハイライト選択枠を DEBUG_LINES で一括描画
        VertexConsumer consumer = bufferSource.getBuffer(DEBUG_LINES);
        PoseStack.Pose pose = poseStack.last();

        for (com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader.SlotBounds slot : slots) {
            Vec3 lc = slot.localCenter();
            double hw = slot.width() * 0.5;
            double hh = slot.height() * 0.5;
            double hl = slot.length() * 0.5;

            boolean isSelected = slot.slotName().equals(hexapod.pitSelectedSlot);
            boolean isHovered = slot.slotName().equals(hexapod.pitHoveredSlot);
            ItemStack installedStack = resolveInstalledPartStack(hexapod, slot.slotName());
            boolean isInstalled = !installedStack.isEmpty();

            // 交換可能部位のハイライト枠 (選択中=ネオンシアン, ホバー=明るい黄色, 武装=オレンジ, 装着済=緑, 空=白シアン)
            float r, g, b;
            if (isSelected) {
                r = 0.1f; g = 0.95f; b = 1.0f;
            } else if (isHovered) {
                r = 1.0f; g = 0.92f; b = 0.2f;
            } else if ("weapon_top".equals(slot.slotName())) {
                r = 1.0f; g = 0.55f; b = 0.15f;
            } else if (isInstalled) {
                r = 0.25f; g = 0.95f; b = 0.45f;
            } else {
                r = 0.7f; g = 0.85f; b = 1.0f;
            }

            double pad = (isSelected || isHovered) ? 0.018 : 0.005;
            renderBoundingBox(
                    pose, consumer,
                    lc.x - hw - pad, lc.y - hh - pad, lc.z - hl - pad,
                    lc.x + hw + pad, lc.y + hh + pad, lc.z + hl + pad,
                    r, g, b, 0.95f * alphaScale
            );
        }

        // パス2: 装着中パーツの ItemStack をスロット枠中央に3Dレンダリング (バッファ競合を防ぐため別パスで描画)
        ItemRenderer itemRenderer = Minecraft.getInstance().getItemRenderer();
        for (com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader.SlotBounds slot : slots) {
            ItemStack installedStack = resolveInstalledPartStack(hexapod, slot.slotName());
            if (installedStack.isEmpty()) continue;

            Vec3 lc = slot.localCenter();
            // スロット枠サイズに自動フィットさせ、外装リフト連動で滑らかにスケールイン
            float fitDim = (float) Math.min(slot.width(), Math.min(slot.length(), slot.height() * 1.5));
            float baseScale = Mth.clamp(fitDim * 1.35f, 0.18f, 0.55f);
            // モータースロットのみ作業台表示サイズを1.5倍へ調整
            float slotMultiplier = "slot_motor".equals(slot.slotName()) ? 1.5f : 1.0f;
            float itemScale = baseScale * slotMultiplier * alphaScale;

            // モデルが底面Y=0基準のため、スロット枠の中央から高さの半分下げて底面を枠にジャストフィット
            double renderY = lc.y - slot.height() * 0.5;

            poseStack.pushPose();
            poseStack.translate(lc.x, renderY, lc.z);
            poseStack.scale(itemScale, itemScale, itemScale);
            itemRenderer.renderStatic(
                    installedStack,
                    ItemDisplayContext.FIXED,
                    packedLight,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    bufferSource,
                    hexapod.level(),
                    0
            );
            poseStack.popPose();
        }
    }

    /**
     * RCカーのインワールド整備モード専用:
     * パス1: 作業台天板上の前後4輪タイヤ枠＋外装開放時の内部バッテリー／モーター枠を描画
     * パス2: シャーシ内部に装着中のバッテリー・モーター実物3Dアイテムを描画
     */
    public static void renderCarPitSlots(PoseStack poseStack, MultiBufferSource bufferSource,
                                         ItemStack carStack, net.minecraft.world.level.Level level, int packedLight,
                                         @javax.annotation.Nullable String hoveredSlot, float exteriorLift) {
        var customData = carStack.getOrDefault(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY);
        net.minecraft.nbt.CompoundTag tag = customData.copyTag();
        ItemStack installedBattery = tag.contains("InstalledBattery")
                ? ItemStack.parseOptional(level.registryAccess(), tag.getCompound("InstalledBattery"))
                : ItemStack.EMPTY;
        ItemStack installedMotor = tag.contains("InstalledMotor")
                ? ItemStack.parseOptional(level.registryAccess(), tag.getCompound("InstalledMotor"))
                : ItemStack.EMPTY;

        float internalAlpha = Mth.clamp((exteriorLift - 0.15f) / 0.5f, 0.0f, 1.0f);

        // パス1: ハイライト枠を一括描画
        VertexConsumer consumer = bufferSource.getBuffer(DEBUG_LINES);
        PoseStack.Pose pose = poseStack.last();

        for (com.microdrone.mod.block.entity.RcCarPitWorldHelper.WheelSlotBox wb :
                com.microdrone.mod.block.entity.RcCarPitWorldHelper.getWheelBoxes(carStack)) {
            Vec3 lc = wb.localCenter();
            boolean isHovered = wb.slotName().equals(hoveredSlot);
            boolean isFront = com.microdrone.mod.block.entity.RcCarPitWorldHelper.SLOT_TIRE_FRONT.equals(wb.slotName());

            float r, g, b;
            if (isHovered) {
                r = 1.0f; g = 0.92f; b = 0.2f;
            } else if (isFront) {
                r = 0.2f; g = 0.9f; b = 1.0f;
            } else {
                r = 0.35f; g = 0.95f; b = 0.45f;
            }

            double pad = isHovered ? 0.012 : 0.003;
            double hw = wb.width() * 0.5 + pad;
            double hh = wb.height() * 0.5 + pad;
            double hl = wb.length() * 0.5 + pad;

            renderBoundingBox(
                    pose, consumer,
                    lc.x - hw, lc.y - hh, lc.z - hl,
                    lc.x + hw, lc.y + hh, lc.z + hl,
                    r, g, b, isHovered ? 0.98f : 0.72f
            );
        }

        var internalBoxes = com.microdrone.mod.block.entity.RcCarPitWorldHelper.getInternalSlotBoxes(carStack);
        if (internalAlpha > 0.01f) {
            for (com.microdrone.mod.block.entity.RcCarPitWorldHelper.WheelSlotBox sb : internalBoxes) {
                Vec3 lc = sb.localCenter();
                boolean isHovered = sb.slotName().equals(hoveredSlot);
                boolean isBat = com.microdrone.mod.block.entity.RcCarPitWorldHelper.SLOT_BATTERY.equals(sb.slotName());
                boolean installed = isBat ? !installedBattery.isEmpty() : !installedMotor.isEmpty();

                float r, g, b;
                if (isHovered) {
                    r = 1.0f; g = 0.92f; b = 0.2f;
                } else if (installed) {
                    r = 0.25f; g = 0.95f; b = 0.45f;
                } else if (isBat) {
                    r = 0.45f; g = 0.85f; b = 1.0f;
                } else {
                    r = 1.0f; g = 0.65f; b = 0.2f;
                }

                double pad = isHovered ? 0.010 : 0.003;
                double hw = sb.width() * 0.5 + pad;
                double hh = sb.height() * 0.5 + pad;
                double hl = sb.length() * 0.5 + pad;

                renderBoundingBox(
                        pose, consumer,
                        lc.x - hw, lc.y - hh, lc.z - hl,
                        lc.x + hw, lc.y + hh, lc.z + hl,
                        r, g, b, 0.92f * internalAlpha
                );
            }
        }

        // パス2: シャーシ内部の装着中3Dバッテリー・3Dモーターを描画 (バッファ競合を防ぐため別パス)
        if (internalAlpha > 0.01f) {
            ItemRenderer itemRenderer = Minecraft.getInstance().getItemRenderer();
            for (com.microdrone.mod.block.entity.RcCarPitWorldHelper.WheelSlotBox sb : internalBoxes) {
                boolean isBat = com.microdrone.mod.block.entity.RcCarPitWorldHelper.SLOT_BATTERY.equals(sb.slotName());
                ItemStack partStack = isBat ? installedBattery : installedMotor;
                if (partStack.isEmpty()) continue;

                Vec3 lc = sb.localCenter();
                float fitDim = (float) Math.min(sb.width(), Math.min(sb.length(), sb.height() * 1.5));
                float baseScale = Mth.clamp(fitDim * 1.35f, 0.08f, 0.35f);
                float slotMultiplier = isBat ? 1.0f : 1.5f;
                float itemScale = baseScale * slotMultiplier * internalAlpha;
                double renderY = lc.y - sb.height() * 0.5;

                poseStack.pushPose();
                poseStack.translate(lc.x, renderY, lc.z);
                poseStack.scale(itemScale, itemScale, itemScale);
                itemRenderer.renderStatic(
                        partStack,
                        ItemDisplayContext.FIXED,
                        packedLight,
                        OverlayTexture.NO_OVERLAY,
                        poseStack,
                        bufferSource,
                        level,
                        0
                );
                poseStack.popPose();
            }
        }
    }

    private static void renderBoundingBox(PoseStack.Pose pose, VertexConsumer consumer,
                                          double minX, double minY, double minZ,
                                          double maxX, double maxY, double maxZ,
                                          float r, float g, float b, float a) {
        // 底面
        line(pose, consumer, new Vec3(minX, minY, minZ), new Vec3(maxX, minY, minZ), r, g, b, a);
        line(pose, consumer, new Vec3(maxX, minY, minZ), new Vec3(maxX, minY, maxZ), r, g, b, a);
        line(pose, consumer, new Vec3(maxX, minY, maxZ), new Vec3(minX, minY, maxZ), r, g, b, a);
        line(pose, consumer, new Vec3(minX, minY, maxZ), new Vec3(minX, minY, minZ), r, g, b, a);

        // 上面
        line(pose, consumer, new Vec3(minX, maxY, minZ), new Vec3(maxX, maxY, minZ), r, g, b, a);
        line(pose, consumer, new Vec3(maxX, maxY, minZ), new Vec3(maxX, maxY, maxZ), r, g, b, a);
        line(pose, consumer, new Vec3(maxX, maxY, maxZ), new Vec3(minX, maxY, maxZ), r, g, b, a);
        line(pose, consumer, new Vec3(minX, maxY, maxZ), new Vec3(minX, maxY, minZ), r, g, b, a);

        // 垂直柱
        line(pose, consumer, new Vec3(minX, minY, minZ), new Vec3(minX, maxY, minZ), r, g, b, a);
        line(pose, consumer, new Vec3(maxX, minY, minZ), new Vec3(maxX, maxY, minZ), r, g, b, a);
        line(pose, consumer, new Vec3(maxX, minY, maxZ), new Vec3(maxX, maxY, maxZ), r, g, b, a);
        line(pose, consumer, new Vec3(minX, minY, maxZ), new Vec3(minX, maxY, maxZ), r, g, b, a);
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
