package com.microdrone.mod.client.renderer;

import com.microdrone.mod.client.model.RcCarGeoModel;
import com.microdrone.mod.client.model.RcTireModel;
import com.microdrone.mod.client.renderer.item.RcTireItemRenderer;
import com.microdrone.mod.entity.RcCarEntity;
import com.microdrone.mod.item.RcTireItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.util.RenderUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RcCarGeoRenderer extends GeoEntityRenderer<RcCarEntity> {

    private record WheelReplacement(Matrix4f poseMatrix, float centerX, float centerY, float centerZ,
                                    float targetWidthX, float targetDiameterYZ, boolean isLeftSide,
                                    RcTireItem.TireType tireType) {}

    private final List<WheelReplacement> pendingWheelReplacements = new ArrayList<>(4);

    // 通常ライト／ブレーキ強発光の加算カラー (ARGB)
    private static final int EMISSIVE_COLOR_FRONT = 0xFFD8D8D8;
    private static final int EMISSIVE_COLOR_TAIL_DIM = 0xFF555555;
    private static final int EMISSIVE_COLOR_BRAKE_PRIMARY = 0xFFFFFFFF;
    private static final int EMISSIVE_COLOR_BRAKE_BOOST = 0xFF808080;

    enum RenderPass {
        BASE,
        GLASS,
        EMISSIVE
    }

    private RenderPass renderPass = RenderPass.BASE;

    private enum LightBoneType {
        NONE,
        RETRACT_BODY,
        FRONT_OR_GENERAL,
        REAR_OR_BRAKE
    }

    public RcCarGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new RcCarGeoModel());
        this.shadowRadius = 0.25F; // 1/5 RCカーの影の半径
        addRenderLayer(new RcCarGlassLayer(this));
        addRenderLayer(new RcCarEmissiveLayer(this));
        addRenderLayer(new RcCarDecalLayer(this));
    }

    void setRenderPass(RenderPass renderPass) {
        this.renderPass = renderPass;
    }

    @Override
    public void render(RcCarEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // レスキュー点滅演出: 点滅タイマー作動中は2tickおきに描画をスキップして高速点滅
        if (entity.getResyncBlinkTicks() > 0) {
            if ((entity.getResyncBlinkTicks() / 2) % 2 == 0) {
                return;
            }
        }

        poseStack.pushPose();

        float yaw;
        float roll;
        float pitch;

        if (!entity.isLocallyControlled() && !com.microdrone.mod.client.ReplayHelper.isReplayActive()) {
            // 他プレイヤー操縦・リモート車両: Snapshot Interpolation（第1段階）
            // サーバーから受信したスナップショットを 100ms 遅延バッファで滑らかに毎フレーム補間
            long renderTime = System.currentTimeMillis() - com.microdrone.mod.sync.VehicleSnapshotBuffer.DEFAULT_INTERPOLATION_DELAY_MS;
            com.microdrone.mod.sync.InterpolatedTransform transform = entity.getSnapshotBuffer().interpolate(renderTime);

            if (transform.valid()) {
                // Minecraftバニラの基準描画位置との差分をオフセット移動（物理演算やAABBを破壊せず描画のみ滑らかにする）
                double vanillaX = Mth.lerp((double) partialTick, entity.xOld, entity.getX());
                double vanillaY = Mth.lerp((double) partialTick, entity.yOld, entity.getY());
                double vanillaZ = Mth.lerp((double) partialTick, entity.zOld, entity.getZ());

                poseStack.translate(transform.x() - vanillaX, transform.y() - vanillaY, transform.z() - vanillaZ);

                yaw = transform.yaw();
                roll = transform.roll();
                pitch = transform.pitch();
            } else {
                yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
                roll = Mth.lerp(partialTick, entity.prevRollAngle, entity.getRollAngle());
                pitch = Mth.lerp(partialTick, entity.prevPitchAngle, entity.getPitchAngle());
            }
        } else {
            // 自プレイヤー操縦時: クライアント側ローカル物理演算の最新値をダイレクト描画
            yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
            roll = Mth.lerp(partialTick, entity.prevRollAngle, entity.getRollAngle());
            pitch = Mth.lerp(partialTick, entity.prevPitchAngle, entity.getPitchAngle());
        }

        // 1/5 スケールに縮小（手のひら・卓上マイクロRCカーサイズ）+ 外部コンフィグ倍率適用
        float configScale = com.microdrone.mod.config.car.CarConfigManager.getConfig(entity.getVariantId()).properties.scale;
        poseStack.scale(0.2F * configScale, 0.2F * configScale, 0.2F * configScale);

        // 車体の進行方向の回転（正面合わせ）
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));

        // サスペンション・路面追従によるロール（横傾き: 符号反転 -roll で持ち上がり/沈み込みを正常化）
        if (Math.abs(roll) > 0.01f) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(-roll));
        }

        // サスペンション・路面追従によるピッチ（前後傾き: 符号反転 -pitch で段差前上がり/ノーズダイブを正常化）
        if (Math.abs(pitch) > 0.01f) {
            poseStack.mulPose(Axis.XP.rotationDegrees(-pitch));
        }

        this.pendingWheelReplacements.clear();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        poseStack.popPose();

        // バッファ競合を防ぐため、車体本体・ガラス・発光レイヤー描画完了後に差し替え3Dタイヤを一括描画
        if (!this.pendingWheelReplacements.isEmpty()) {
            renderPendingWheels(bufferSource, packedLight);
            this.pendingWheelReplacements.clear();
        }
    }

    private void renderPendingWheels(MultiBufferSource bufferSource, int packedLight) {
        RcTireItemRenderer tireRenderer = RcTireItemRenderer.getShared();
        for (WheelReplacement wr : this.pendingWheelReplacements) {
            ItemStack tireStack = RcTireItem.createStackForType(wr.tireType());
            RcTireModel.TireModelBounds modelBounds = RcTireModel.getTireBounds(wr.tireType());

            float sx = wr.targetWidthX() / Math.max(0.05F, modelBounds.widthX());
            float syz = wr.targetDiameterYZ() / Math.max(0.05F, modelBounds.diameterYZ());

            PoseStack wheelPose = new PoseStack();
            wheelPose.last().pose().set(wr.poseMatrix());
            wheelPose.last().normal().set(wr.poseMatrix()).invert().transpose();

            wheelPose.translate(wr.centerX(), wr.centerY(), wr.centerZ());
            if (wr.isLeftSide()) {
                // 左輪はY軸180度反転し、ホイールの表側(+X)が常に車体の外側を向くように揃える
                wheelPose.mulPose(Axis.YP.rotationDegrees(180.0F));
            }
            wheelPose.scale(sx, syz, syz);

            tireRenderer.renderAttachedWheel(tireStack, wheelPose, bufferSource, packedLight, OverlayTexture.NO_OVERLAY);
        }
    }

    @Override
    public void renderRecursively(PoseStack poseStack, RcCarEntity animatable, GeoBone bone, RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        boolean isGlass = isGlassBone(bone.getName());
        boolean isBody = isBodyBone(bone.getName());
        LightBoneType lightType = classifyLightBone(bone.getName());
        boolean headlightOn = animatable.isHeadlightOn();
        boolean brakeOn = animatable.isBrakeLightOn();

        // 染料による車体塗装色 (未塗装の場合はデフォルトテクスチャ colour)
        int bodyColor = animatable.getBodyColor();
        int effectiveColour = (bodyColor != -1 && isBody) ? (0xFF000000 | (bodyColor & 0x00FFFFFF)) : colour;

        if (this.renderPass == RenderPass.GLASS) {
            int cubeColour = isGlass ? colour : 0;
            renderBoneFiltered(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour, packedLight, cubeColour, 0);
            return;
        }

        if (this.renderPass == RenderPass.EMISSIVE) {
            int primaryColor = 0;
            int boostColor = 0;

            if (lightType == LightBoneType.REAR_OR_BRAKE) {
                if (brakeOn) {
                    primaryColor = EMISSIVE_COLOR_BRAKE_PRIMARY;
                    boostColor = EMISSIVE_COLOR_BRAKE_BOOST;
                } else if (headlightOn) {
                    primaryColor = EMISSIVE_COLOR_TAIL_DIM;
                }
            } else if (lightType == LightBoneType.FRONT_OR_GENERAL && headlightOn) {
                primaryColor = EMISSIVE_COLOR_FRONT;
            }

            renderBoneFiltered(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour, LightTexture.FULL_BRIGHT, primaryColor, boostColor);
            return;
        }

        // BASEパス: 交換タイヤの3Dモデル(.geo.json)が配置されている場合、デフォルトホイール描画をスキップして後段で3D差し替え
        String lowerName = bone.getName().toLowerCase(Locale.ROOT);
        boolean isFrontWheel = "wheel_fl".equals(lowerName) || "wheel_fr".equals(lowerName);
        boolean isRearWheel = "wheel_rl".equals(lowerName) || "wheel_rr".equals(lowerName);
        if (isFrontWheel || isRearWheel) {
            RcTireItem.TireType activeTire = isFrontWheel ? animatable.getFrontTireType() : animatable.getRearTireType();
            if (activeTire != null && RcTireModel.hasTireGeoModel(activeTire)) {
                boolean isLeft = "wheel_fl".equals(lowerName) || "wheel_rl".equals(lowerName);
                recordWheelReplacement(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour, isLeft, activeTire);
                return;
            }
        }

        // BASEパス: ガラスボーンは半透明レイヤー側で描くため、ここではキューブ描画のみスキップして子ボーンへ進む
        if (isGlass) {
            renderBoneFiltered(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour, packedLight, 0, 0);
            return;
        }

        if ((headlightOn && lightType != LightBoneType.NONE)
                || (brakeOn && lightType == LightBoneType.REAR_OR_BRAKE)) {
            packedLight = LightTexture.FULL_BRIGHT;
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, effectiveColour);
    }

    /**
     * デフォルトホイールキューブ描画をスキップし、ボーンの変換行列と元タイヤ外径・幅を後段差し替えキューへ記録
     */
    private void recordWheelReplacement(PoseStack poseStack, RcCarEntity animatable, GeoBone bone,
                                        RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                        boolean isReRender, float partialTick, int packedLight, int packedOverlay,
                                        int childColour, boolean isLeft, RcTireItem.TireType tireType) {
        poseStack.pushPose();
        RenderUtil.prepMatrixForBone(poseStack, bone);

        if (!bone.isHidden()) {
            float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            boolean hasVerts = false;

            for (GeoCube cube : bone.getCubes()) {
                for (GeoQuad quad : cube.quads()) {
                    if (quad == null) continue;
                    for (GeoVertex v : quad.vertices()) {
                        Vector3f p = v.position();
                        if (p.x < minX) minX = p.x;
                        if (p.x > maxX) maxX = p.x;
                        if (p.y < minY) minY = p.y;
                        if (p.y > maxY) maxY = p.y;
                        if (p.z < minZ) minZ = p.z;
                        if (p.z > maxZ) maxZ = p.z;
                        hasVerts = true;
                    }
                }
            }

            float cx = hasVerts ? (minX + maxX) * 0.5F : 0.0F;
            float cy = hasVerts ? (minY + maxY) * 0.5F : 0.0F;
            float cz = hasVerts ? (minZ + maxZ) * 0.5F : 0.0F;
            float wx = hasVerts ? Math.max(0.08F, maxX - minX) : 0.25F;
            float dyz = hasVerts ? Math.max(0.12F, Math.max(maxY - minY, maxZ - minZ)) : 0.45F;

            this.pendingWheelReplacements.add(new WheelReplacement(
                    new Matrix4f(poseStack.last().pose()),
                    cx, cy, cz, wx, dyz, isLeft, tireType
            ));
        }

        if (!bone.isHidingChildren()) {
            renderChildBones(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, childColour);
        }
        poseStack.popPose();
    }

    /**
     * ボーンの変換行列と子ボーン再帰を維持したまま、条件を満たすボーンのキューブのみを描画する
     */
    private void renderBoneFiltered(PoseStack poseStack, RcCarEntity animatable, GeoBone bone,
                                    RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                    boolean isReRender, float partialTick, int packedLight, int packedOverlay, int childColour,
                                    int cubeLight, int primaryCubeColour, int boostCubeColour) {
        poseStack.pushPose();
        RenderUtil.prepMatrixForBone(poseStack, bone);
        if (primaryCubeColour != 0 && !bone.isHidden()) {
            renderCubesOfBone(poseStack, bone, buffer, cubeLight, packedOverlay, primaryCubeColour);
            if (boostCubeColour != 0) {
                renderCubesOfBone(poseStack, bone, buffer, cubeLight, packedOverlay, boostCubeColour);
            }
        }
        if (!bone.isHidingChildren()) {
            renderChildBones(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, childColour);
        }
        poseStack.popPose();
    }

    private static boolean isGlassBone(String boneName) {
        String name = boneName.toLowerCase(Locale.ROOT);
        return name.contains("glass") || name.contains("window");
    }

    private static boolean isBodyBone(String boneName) {
        String name = boneName.toLowerCase(Locale.ROOT);
        return name.equals("body")
                || name.equals("sidemirro")
                || name.equals("sidemirror")
                || name.startsWith("retractable")
                || name.equals("roof")
                || name.equals("hood")
                || name.equals("door")
                || name.equals("trunk")
                || name.equals("bumper")
                || name.equals("spoiler");
    }

    private static LightBoneType classifyLightBone(String boneName) {
        String name = boneName.toLowerCase(Locale.ROOT);
        if (name.contains("brake")
                || name.contains("taillight")
                || name.contains("tail_light")
                || name.contains("rear_light")
                || name.contains("rearlight")) {
            return LightBoneType.REAR_OR_BRAKE;
        }
        if (name.contains("headlight")
                || name.contains("head_light")
                || name.contains("front_light")
                || name.contains("frontlight")
                || name.contains("light")
                || name.contains("lamp")
                || name.contains("emissive")) {
            return LightBoneType.FRONT_OR_GENERAL;
        }
        if (name.contains("retract")) {
            return LightBoneType.RETRACT_BODY;
        }
        return LightBoneType.NONE;
    }
}
