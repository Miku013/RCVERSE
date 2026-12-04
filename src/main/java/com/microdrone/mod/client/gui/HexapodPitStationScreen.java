package com.microdrone.mod.client.gui;

import com.microdrone.mod.entity.ModEntities;
import com.microdrone.mod.entity.hexapod.HexapodModelBoundsLoader;
import com.microdrone.mod.entity.hexapod.RcHexapodEntity;
import com.microdrone.mod.item.DroneBatteryItem;
import com.microdrone.mod.item.DroneMotorItem;
import com.microdrone.mod.network.UpdateHexapodPitPartsPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 多脚ロボット専用：3D分解整備ピット作業台画面 (HexapodPitStationScreen)
 *
 * 【整備フロー】
 * 1. 作業台に乗せて画面を開くと、外装(exterior)が自動で上へリフトアップして内部骨格が露出
 * 2. 交換可能部位(slot_battery / slot_motor / weapon_top)の3D仮想当たり判定がハイライト表示
 * 3. マウスカーソルで3Dモデル上の部位を直接クリック選択 ➜ 手持ちパーツと入れ替え・取り外し
 * 4. 「交換完了」ボタンで外装がスーッと降りてガシャンと取り付け
 * 5. 「終了」ボタンで作業台から離脱（または「機体を取り出す」で回収）
 */
@OnlyIn(Dist.CLIENT)
public class HexapodPitStationScreen extends Screen {

    private final BlockPos blockPos;
    private final ItemStack vehicleStack;
    private RcHexapodEntity previewEntity;

    // 3Dカメラ視点 (360度ドラッグ回転 & ホイールズーム)
    private float previewYaw = -42.0f;
    private float previewPitch = 24.0f;
    private float previewZoom = 95.0f;
    private boolean isDragging = false;
    private double lastMouseX, lastMouseY;
    private boolean dragMoved = false;

    // 外装リフトアップ演出 (0.0f=装着, 1.0f=完全オープン)
    private float exteriorLift = 0.0f;
    private float exteriorLiftTarget = 1.0f; // 画面を開いた直後に自動で外装オープン！
    private boolean coverClosedDone = false;
    private boolean closeSoundPlayed = false;

    // 3Dスロット選択状態
    private String hoveredSlot = null;
    private String selectedSlot = null;
    private String statusMessage = "外装をリフトアップ中… 交換したい部位を3Dモデル上でクリックしてください";

    // 右側パーツ選択パネル用ボタン・スクロール管理
    private static final int PANEL_W = 205;
    private static final int PART_ITEM_H = 26;
    private static final int PART_ITEM_GAP = 3;

    private record PartListEntry(Button button, ItemStack stack, String titleLine, String subLine) {}

    private Button removePartButton = null;
    private final List<PartListEntry> partListEntries = new ArrayList<>();
    private double partScrollAmount = 0.0;
    private int partMaxScroll = 0;
    private boolean isScrollingPartBar = false;
    private String lastInventorySignature = "";

    private Button completeCoverButton;
    private Button takeOutButton;
    private Button exitButton;

    // 3Dビューポート中心座標キャッシュ
    private int viewCenterX;
    private int viewCenterY;

    public HexapodPitStationScreen(BlockPos blockPos, ItemStack vehicleStack) {
        super(Component.literal("多脚ロボット 3D分解整備ピット"));
        this.blockPos = blockPos;
        this.vehicleStack = vehicleStack.copy();
    }

    @Override
    protected void init() {
        super.init();

        Minecraft mc = Minecraft.getInstance();
        if (this.previewEntity == null && mc.level != null) {
            this.previewEntity = ModEntities.RC_HEXAPOD.get().create(mc.level);
            if (this.previewEntity != null) {
                this.previewEntity.isPitPreview = true;
                this.previewEntity.setDebugMode(false);
                this.previewEntity.setYRot(0.0f);
                this.previewEntity.yRotO = 0.0f;
                this.previewEntity.loadPartsFromItem(this.vehicleStack, mc.level.registryAccess());
            }
            // 開いた瞬間の外装リフトアップ開始音
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PISTON_EXTEND, 1.25f, 0.6f));
        }

        int panelW = 205;
        int panelX = this.width - panelW - 14;
        this.viewCenterX = (this.width - panelW) / 2;
        this.viewCenterY = this.height / 2 + 28;

        // 下部メインアクションボタン群
        int btnY = this.height - 82;

        // 1. 交換完了（外装取り付け / 再オープン切替）ボタン
        this.completeCoverButton = Button.builder(
                Component.literal(this.exteriorLiftTarget > 0.5f ? "✔ 交換完了（外装を取り付ける）" : "🔓 外装をもう一度開く"),
                btn -> toggleExteriorCover()
        ).bounds(panelX, btnY, panelW, 22).build();
        this.addRenderableWidget(this.completeCoverButton);

        // 2. 機体を取り出すボタン
        this.takeOutButton = Button.builder(
                Component.literal("📦 機体を取り出す"),
                btn -> {
                    PacketDistributor.sendToServer(new UpdateHexapodPitPartsPayload(this.blockPos, "take_out", -1));
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ITEM_PICKUP, 1.1f, 0.7f));
                    this.onClose();
                }
        ).bounds(panelX, btnY + 26, panelW / 2 - 3, 22).build();
        this.addRenderableWidget(this.takeOutButton);

        // 3. 終了（作業台から離れる）ボタン
        this.exitButton = Button.builder(
                Component.literal("✖ 終了"),
                btn -> this.onClose()
        ).bounds(panelX + panelW / 2 + 3, btnY + 26, panelW / 2 - 3, 22).build();
        this.addRenderableWidget(this.exitButton);

        rebuildPartActionButtons();
    }

    /**
     * 外装の取り付け（交換完了）／再オープンを切り替え
     */
    private void toggleExteriorCover() {
        Minecraft mc = Minecraft.getInstance();
        if (this.exteriorLiftTarget > 0.5f) {
            // 交換完了 ➜ 外装を閉める
            this.exteriorLiftTarget = 0.0f;
            this.selectedSlot = null;
            this.hoveredSlot = null;
            this.coverClosedDone = false;
            this.closeSoundPlayed = false;
            this.statusMessage = "外装を取り付けています…";
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PISTON_CONTRACT, 1.15f, 0.65f));
            if (this.completeCoverButton != null) {
                this.completeCoverButton.setMessage(Component.literal("🔓 外装をもう一度開く"));
            }
            rebuildPartActionButtons();
        } else {
            // もう一度開く
            this.exteriorLiftTarget = 1.0f;
            this.coverClosedDone = false;
            this.statusMessage = "外装を開放中… 交換したい部位をクリックしてください";
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PISTON_EXTEND, 1.25f, 0.6f));
            if (this.completeCoverButton != null) {
                this.completeCoverButton.setMessage(Component.literal("✔ 交換完了（外装を取り付ける）"));
            }
            rebuildPartActionButtons();
        }
    }

    /**
     * スクロール可能な手持ちパーツ一覧の上端Y座標を計算
     */
    private int getPartListHeaderY() {
        return (this.removePartButton != null) ? 104 : 80;
    }

    private int getPartListTop() {
        return getPartListHeaderY() + 13;
    }

    private int getPartListBottom() {
        return Math.max(getPartListTop() + 28, this.height - 90);
    }

    /**
     * インベントリ内の対応パーツ構成スナップショットを生成（サーバー同期後の自動一覧更新検知用）
     */
    private String computeInventorySignature() {
        if (this.selectedSlot == null || this.exteriorLiftTarget < 0.5f) return "";
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return "";
        boolean isBattery = "slot_battery".equals(this.selectedSlot);
        boolean isMotor = "slot_motor".equals(this.selectedSlot);
        if (!isBattery && !isMotor) return this.selectedSlot;

        StringBuilder sb = new StringBuilder();
        sb.append(this.selectedSlot).append('|');
        if (this.previewEntity != null) {
            sb.append(this.previewEntity.hasBattery()).append(',').append(this.previewEntity.getMotorTier()).append('|');
        }
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            boolean match = (isBattery && st.getItem() instanceof DroneBatteryItem)
                    || (isMotor && st.getItem() instanceof DroneMotorItem);
            if (match) {
                sb.append(i).append(':')
                        .append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem())).append(':')
                        .append(st.getCount()).append(':')
                        .append(st.getDamageValue()).append(';');
            }
        }
        return sb.toString();
    }

    /**
     * 選択中のスロットに応じて、プレイヤー手持ちの対応パーツ一覧（全件・スクロール対応）を再構築
     */
    private void rebuildPartActionButtons() {
        if (this.removePartButton != null) {
            this.removeWidget(this.removePartButton);
            this.removePartButton = null;
        }
        for (PartListEntry entry : this.partListEntries) {
            this.removeWidget(entry.button());
        }
        this.partListEntries.clear();
        this.partMaxScroll = 0;

        if (this.selectedSlot == null || this.exteriorLiftTarget < 0.5f) {
            this.partScrollAmount = 0.0;
            this.lastInventorySignature = "";
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        int panelX = this.width - PANEL_W - 14;
        boolean isBattery = "slot_battery".equals(this.selectedSlot);
        boolean isMotor = "slot_motor".equals(this.selectedSlot);

        if (!isBattery && !isMotor) {
            this.partScrollAmount = 0.0;
            this.lastInventorySignature = computeInventorySignature();
            return;
        }

        // 1. 取り外しボタン (現在パーツが装着されている場合・上部固定配置)
        boolean currentlyInstalled = (isBattery && this.previewEntity != null && this.previewEntity.hasBattery())
                || (isMotor && this.previewEntity != null && this.previewEntity.getMotorTier() > 0);
        if (currentlyInstalled) {
            this.removePartButton = Button.builder(
                    Component.literal("§c⏏ §f現在のパーツを取り外す"),
                    btn -> applyPartSwap(this.selectedSlot, -1, ItemStack.EMPTY)
            ).bounds(panelX + 6, 78, PANEL_W - 12, 20).build();
            this.addRenderableWidget(this.removePartButton);
        }

        // 2. プレイヤーインベントリ内の対応パーツを全件認識して一覧化（上限なし・スクロール対応）
        Inventory inv = mc.player.getInventory();
        int btnW = PANEL_W - 22; // 右側にスクロールバー領域を確保

        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;

            boolean match = (isBattery && st.getItem() instanceof DroneBatteryItem)
                    || (isMotor && st.getItem() instanceof DroneMotorItem);
            if (!match) continue;

            final int invSlotIndex = i;
            final ItemStack itemCopy = st.copyWithCount(1);

            String baseName = st.getHoverName().getString();
            String titleLine = (st.getCount() > 1) ? (baseName + " x" + st.getCount()) : baseName;
            String subLine;
            if (st.getItem() instanceof DroneBatteryItem bat) {
                int rem = bat.getRemainingBlocks(st);
                int max = bat.getMaxFlightBlocks();
                int pct = (int) (bat.getRemainingPercentage(st) * 100.0f);
                String color = pct > 50 ? "§a" : (pct > 20 ? "§e" : "§c");
                subLine = color + "残量 " + rem + "/" + max + " (" + pct + "%)";
            } else if (st.getItem() instanceof DroneMotorItem mot) {
                String color = switch (mot.getTier()) {
                    case 4 -> "§c";
                    case 3 -> "§6";
                    case 2 -> "§b";
                    default -> "§7";
                };
                subLine = color + "Tier " + mot.getTier() + " §7/ " + String.format("%.1f m/s", mot.getDisplaySpeedMps());
            } else {
                subLine = "§7スロット #" + (i + 1);
            }

            // シザー枠内でアイテムアイコン＋2行テキストを綺麗に自前描画するため、ボタン本体は addWidget のみ登録
            Button swapBtn = Button.builder(
                    Component.empty(),
                    btn -> applyPartSwap(this.selectedSlot, invSlotIndex, itemCopy)
            ).bounds(panelX + 6, 0, btnW, PART_ITEM_H).build();
            this.addWidget(swapBtn);
            this.partListEntries.add(new PartListEntry(swapBtn, itemCopy, titleLine, subLine));
        }

        this.lastInventorySignature = computeInventorySignature();
        updatePartListPositions();
    }

    /**
     * スクロール量に応じて各パーツボタンのY座標と表示/有効状態を更新
     */
    private void updatePartListPositions() {
        int listTop = getPartListTop();
        int listBottom = getPartListBottom();
        int visibleH = Math.max(1, listBottom - listTop);

        int totalContentH = this.partListEntries.isEmpty()
                ? 0
                : this.partListEntries.size() * (PART_ITEM_H + PART_ITEM_GAP) - PART_ITEM_GAP + 6;
        this.partMaxScroll = Math.max(0, totalContentH - visibleH);
        this.partScrollAmount = Mth.clamp(this.partScrollAmount, 0.0, this.partMaxScroll);

        int startY = listTop + 3 - (int) this.partScrollAmount;
        for (int i = 0; i < this.partListEntries.size(); i++) {
            Button btn = this.partListEntries.get(i).button();
            int y = startY + i * (PART_ITEM_H + PART_ITEM_GAP);
            btn.setY(y);
            boolean visible = (y + btn.getHeight() > listTop) && (y < listBottom);
            btn.visible = visible;
            btn.active = visible;
        }
    }

    /**
     * パーツの装着・入れ替え・取り外しをサーバーへ送信し、3Dプレビューへ即時反映
     */
    private void applyPartSwap(String slotName, int playerInvSlot, ItemStack newPartPreview) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        // サーバーへ換装リクエスト送信
        PacketDistributor.sendToServer(new UpdateHexapodPitPartsPayload(this.blockPos, slotName, playerInvSlot));

        // プレビュー用アイテムNBTとエンティティ表示を即時同期
        String nbtKey = "slot_battery".equals(slotName) ? "InstalledBattery" : "InstalledMotor";
        net.minecraft.world.item.component.CustomData customData = this.vehicleStack.getOrDefault(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY);
        net.minecraft.nbt.CompoundTag tag = customData.copyTag();
        if (!newPartPreview.isEmpty()) {
            tag.put(nbtKey, newPartPreview.save(mc.level.registryAccess()));
            this.statusMessage = newPartPreview.getHoverName().getString() + " を装着しました！";
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ANVIL_USE, 1.6f, 0.45f));
        } else {
            tag.remove(nbtKey);
            this.statusMessage = "パーツを取り外しました";
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1.2f, 0.7f));
        }
        this.vehicleStack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));

        if (this.previewEntity != null) {
            this.previewEntity.loadPartsFromItem(this.vehicleStack, mc.level.registryAccess());
        }

        // 次フレームでインベントリ同期後のボタン一覧を再構築
        mc.execute(this::rebuildPartActionButtons);
    }

    @Override
    public void tick() {
        super.tick();
        // 外装リフトアップ／閉鎖の滑らかなイージングアニメーション（上昇フェードアウト／下降フェードインが視認しやすい速度）
        float prev = this.exteriorLift;
        this.exteriorLift += (this.exteriorLiftTarget - this.exteriorLift) * 0.11f;
        if (Math.abs(this.exteriorLiftTarget - this.exteriorLift) < 0.008f) {
            this.exteriorLift = this.exteriorLiftTarget;
        }

        if (this.exteriorLiftTarget > 0.5f && this.exteriorLift >= 0.95f && prev < 0.95f) {
            this.statusMessage = "✔ 外装を取り外しました。交換したい部位を3Dモデル上でクリックしてください";
        }

        if (this.exteriorLiftTarget < 0.1f && this.exteriorLift <= 0.02f && !this.closeSoundPlayed && prev > 0.02f) {
            this.closeSoundPlayed = true;
            this.coverClosedDone = true;
            this.statusMessage = "✔ 外装の取り付けが完了しました！「終了」で作業台から離れられます";
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.IRON_DOOR_CLOSE, 1.35f, 0.75f));
        }

        if (this.previewEntity != null) {
            this.previewEntity.exteriorLiftOffset = this.exteriorLift;
            this.previewEntity.pitHoveredSlot = this.hoveredSlot;
            this.previewEntity.pitSelectedSlot = this.selectedSlot;
        }

        // サーバーからのインベントリ同期パケット到着を検知し、右側手持ちパーツ一覧を最新化
        if (this.selectedSlot != null && this.exteriorLiftTarget >= 0.5f) {
            String sig = computeInventorySignature();
            if (!sig.equals(this.lastInventorySignature)) {
                rebuildPartActionButtons();
            }
        }
    }

    /**
     * 3Dスロットのローカル座標を現在のプレビューカメラ行列で2Dスクリーン座標へ投影し、
     * マウスカーソルが指している交換可能部位を特定する
     */
    private String pickSlotAtMouse(double mouseX, double mouseY) {
        if (this.exteriorLift < 0.45f || this.exteriorLiftTarget < 0.5f) {
            return null; // 外装が閉じている間は内部部位を選択不可
        }
        int panelW = 205;
        if (mouseX > this.width - panelW - 20) {
            return null; // 右側パネル上は無視
        }

        Matrix4f viewMat = buildPreviewMatrix();
        String bestSlot = null;
        double bestDistSq = Double.POSITIVE_INFINITY;

        for (HexapodModelBoundsLoader.SlotBounds slot : HexapodModelBoundsLoader.getSlots()) {
            Vec3 lc = slot.localCenter();
            double hw = slot.width() * 0.5;
            double hh = slot.height() * 0.5;
            double hl = slot.length() * 0.5;

            double minSX = Double.POSITIVE_INFINITY, maxSX = Double.NEGATIVE_INFINITY;
            double minSY = Double.POSITIVE_INFINITY, maxSY = Double.NEGATIVE_INFINITY;
            Vector3f v = new Vector3f();

            double[] xs = {lc.x - hw, lc.x + hw};
            double[] ys = {lc.y - hh, lc.y + hh};
            double[] zs = {lc.z - hl, lc.z + hl};
            for (double x : xs) {
                for (double y : ys) {
                    for (double z : zs) {
                        v.set((float) x, (float) y, (float) z);
                        viewMat.transformPosition(v);
                        if (v.x < minSX) minSX = v.x;
                        if (v.x > maxSX) maxSX = v.x;
                        if (v.y < minSY) minSY = v.y;
                        if (v.y > maxSY) maxSY = v.y;
                    }
                }
            }

            // マウスが投影ボックス内（クリックしやすいよう6px余裕付き）にあるか判定
            double margin = 6.0;
            if (mouseX >= minSX - margin && mouseX <= maxSX + margin
                    && mouseY >= minSY - margin && mouseY <= maxSY + margin) {
                double cx = (minSX + maxSX) * 0.5;
                double cy = (minSY + maxSY) * 0.5;
                double distSq = (mouseX - cx) * (mouseX - cx) + (mouseY - cy) * (mouseY - cy);
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestSlot = slot.slotName();
                }
            }
        }
        return bestSlot;
    }

    /**
     * 3D描画と100%同一の変換行列を構築 (スクリーン投影ヒットテスト用)
     * ※ RcHexapodRenderer (180°) + GeckoLibモデル本体 (180°) = 正味0° と一致
     */
    private Matrix4f buildPreviewMatrix() {
        Matrix4f mat = new Matrix4f();
        mat.translate(this.viewCenterX, this.viewCenterY, 150.0f);
        mat.scale(this.previewZoom, -this.previewZoom, this.previewZoom);
        mat.rotate(Axis.XP.rotationDegrees(this.previewPitch));
        mat.rotate(Axis.YP.rotationDegrees(this.previewYaw));
        return mat;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Minecraft 1.21.1 標準のメニューブラー（ぼかしシェーダー）が3Dモデルやテキストに被るのを防ぐため無効化
        // 背景グラデーションは render() 先頭で描画する
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 1. 暗めのガレージ風半透明背景
        graphics.fillGradient(0, 0, this.width, this.height, 0xD8090F1D, 0xE8060A14);

        // 2. マウスホバー部位のリアルタイム更新
        if (!this.isDragging) {
            this.hoveredSlot = pickSlotAtMouse(mouseX, mouseY);
            if (this.previewEntity != null) {
                this.previewEntity.pitHoveredSlot = this.hoveredSlot;
                this.previewEntity.pitSelectedSlot = this.selectedSlot;
            }
        }

        // 3. 左側ヘッダー & 操作ヒント
        graphics.drawString(this.font, "§b§lHEXAPOD 3D PIT STATION §7- パーツ分解整備", 16, 14, 0xFFFFFF, true);
        graphics.drawString(this.font, "§7[左ドラッグ] 360°回転  [ホイール] ズーム  [部位クリック] パーツ交換", 16, 28, 0x94A3B8, false);
        graphics.drawString(this.font, "§e" + this.statusMessage, 16, this.height - 20, 0xFDE047, true);

        // 4. 3D多脚ロボットプレビュー描画 (外装リフトアップ＋ハイライト枠＋仮パーツ)
        if (this.previewEntity != null) {
            renderHexapodInGui(graphics, this.viewCenterX, this.viewCenterY, this.previewZoom, this.previewYaw, this.previewPitch, this.previewEntity);
        }

        // 5. 選択中またはホバー中の部位ラベルを3Dビューポート上部（ヘッダー直下）に見やすく表示
        if (this.exteriorLift > 0.45f && this.exteriorLiftTarget > 0.5f) {
            String displaySlot = (this.hoveredSlot != null) ? this.hoveredSlot : this.selectedSlot;
            if (displaySlot != null) {
                boolean isSel = displaySlot.equals(this.selectedSlot);
                String prefix = isSel ? "§b[選択中] §f" : "§e[部位] §f";
                String slotDesc = switch (displaySlot) {
                    case "slot_battery" -> "🔋 バッテリー" + (this.previewEntity != null && this.previewEntity.hasBattery() ? " §a[装着済]" : " §7[空]");
                    case "slot_motor" -> "⚙ モーター" + (this.previewEntity != null && this.previewEntity.getMotorTier() > 0 ? " §a[Tier " + this.previewEntity.getMotorTier() + "]" : " §7[空]");
                    case "weapon_top" -> "🔫 上面武装 §8[準備中]";
                    default -> displaySlot;
                };
                String banner = prefix + slotDesc;
                int tw = this.font.width(banner);
                int bx = 16;
                int by = 46;
                int bg = isSel ? 0xDD0C4A6E : 0xDD422006;
                int border = isSel ? 0xFF38BDF8 : 0xFFFDE047;

                graphics.pose().pushPose();
                graphics.pose().translate(0, 0, 250.0f);
                graphics.fill(bx - 5, by - 3, bx + tw + 6, by + 12, bg);
                graphics.renderOutline(bx - 5, by - 3, tw + 11, 15, border);
                graphics.drawString(this.font, banner, bx, by, 0xFFFFFF, true);
                graphics.pose().popPose();
            }
        }

        // 6. 右側パーツ交換パネル背景
        int panelW = 205;
        int panelX = this.width - panelW - 14;
        graphics.fill(panelX - 4, 14, panelX + panelW + 4, this.height - 14, 0xCC0F172A);
        graphics.renderOutline(panelX - 4, 14, panelW + 8, this.height - 28, 0xFF334155);

        graphics.drawString(this.font, "§b§l[ 選択部位のパーツ換装 ]", panelX + 8, 24, 0xFFFFFF, true);

        if (this.exteriorLiftTarget < 0.5f) {
            graphics.drawString(this.font, "§a外装カバー装着状態", panelX + 8, 48, 0x4ADE80, false);
            graphics.drawString(this.font, "§7再調整したい場合は下の", panelX + 8, 66, 0x94A3B8, false);
            graphics.drawString(this.font, "§7「外装をもう一度開く」を押してください", panelX + 8, 78, 0x94A3B8, false);
        } else if (this.selectedSlot == null) {
            graphics.drawString(this.font, "§e◀ 左の3Dモデル上で", panelX + 8, 48, 0xFDE047, false);
            graphics.drawString(this.font, "§e   ハイライト部位をクリック！", panelX + 8, 62, 0xFDE047, false);
            graphics.drawString(this.font, "§7・バッテリー (slot_battery)", panelX + 8, 86, 0xCBD5E1, false);
            graphics.drawString(this.font, "§7・モーター (slot_motor)", panelX + 8, 100, 0xCBD5E1, false);
            graphics.drawString(this.font, "§8・上面武装 (weapon_top: 次期実装)", panelX + 8, 114, 0x64748B, false);
        } else {
            String slotTitle = switch (this.selectedSlot) {
                case "slot_battery" -> "🔋 バッテリー スロット";
                case "slot_motor" -> "⚙ モーター スロット";
                case "weapon_top" -> "🔫 上面武装スロット (準備中)";
                default -> this.selectedSlot;
            };
            graphics.drawString(this.font, "§f§l" + slotTitle, panelX + 8, 46, 0xFFFFFF, false);

            String currentDesc = "未装着";
            if ("slot_battery".equals(this.selectedSlot) && this.previewEntity != null && this.previewEntity.hasBattery()) {
                currentDesc = "装着済 (" + this.previewEntity.getBatteryRemaining() + "/" + this.previewEntity.getBatteryMax() + ")";
            } else if ("slot_motor".equals(this.selectedSlot) && this.previewEntity != null && this.previewEntity.getMotorTier() > 0) {
                currentDesc = "装着済 (Tier " + this.previewEntity.getMotorTier() + ")";
            } else if ("weapon_top".equals(this.selectedSlot)) {
                currentDesc = "次期フェーズで武装実装予定";
            }
            graphics.drawString(this.font, "§7現在: §a" + currentDesc, panelX + 8, 64, 0x4ADE80, false);

            if ("slot_battery".equals(this.selectedSlot) || "slot_motor".equals(this.selectedSlot)) {
                int headerY = getPartListHeaderY();
                int listTop = getPartListTop();
                int listBottom = getPartListBottom();
                int listLeft = panelX + 2;
                int listRight = panelX + PANEL_W - 2;

                String countLabel = "§7手持ちパーツ (" + this.partListEntries.size() + "件):";
                graphics.drawString(this.font, countLabel, panelX + 6, headerY, 0x94A3B8, false);
                if (this.partMaxScroll > 0) {
                    String hint = "§8↕スクロール";
                    graphics.drawString(this.font, hint, listRight - this.font.width(hint) - 2, headerY, 0x64748B, false);
                }

                // スクロール一覧の背景枠
                graphics.fill(listLeft, listTop, listRight, listBottom, 0x88070B14);
                graphics.renderOutline(listLeft, listTop, listRight - listLeft, listBottom - listTop, 0xFF1E293B);

                if (this.partListEntries.isEmpty()) {
                    graphics.drawString(this.font, "§8インベントリに対応する", panelX + 10, listTop + 10, 0x94A3B8, false);
                    graphics.drawString(this.font, "§8パーツがありません", panelX + 10, listTop + 24, 0x94A3B8, false);
                } else {
                    // シザークリッピング内でスクロール対応ボタン＋アイテムアイコン＋2行テキストを描画
                    graphics.enableScissor(listLeft + 1, listTop + 1, listRight - 1, listBottom - 1);
                    int maxTextW = (PANEL_W - 22) - 28;
                    for (PartListEntry entry : this.partListEntries) {
                        Button btn = entry.button();
                        if (!btn.visible) continue;

                        // マウスがリスト枠外にいる場合はホバー強調を抑止
                        int effMX = (mouseY >= listTop && mouseY <= listBottom) ? mouseX : -1;
                        int effMY = (mouseY >= listTop && mouseY <= listBottom) ? mouseY : -1;
                        btn.render(graphics, effMX, effMY, partialTick);

                        int bx = btn.getX();
                        int by = btn.getY();
                        graphics.renderItem(entry.stack(), bx + 4, by + 5);

                        String clippedTitle = this.font.plainSubstrByWidth(entry.titleLine(), maxTextW);
                        graphics.drawString(this.font, clippedTitle, bx + 24, by + 4, 0xFFFFFF, true);
                        graphics.drawString(this.font, entry.subLine(), bx + 24, by + 15, 0xCBD5E1, false);
                    }
                    graphics.disableScissor();

                    // スクロールバー描画 (件数が枠を超える場合のみ)
                    if (this.partMaxScroll > 0) {
                        int barX = listRight - 6;
                        int barTop = listTop + 2;
                        int barH = Math.max(12, (listBottom - listTop) - 4);
                        graphics.fill(barX, barTop, barX + 4, barTop + barH, 0x661E293B);

                        int visibleH = listBottom - listTop;
                        int totalH = visibleH + this.partMaxScroll;
                        int thumbH = Math.max(16, (int) ((float) barH * visibleH / totalH));
                        int thumbY = barTop + (int) ((barH - thumbH) * (this.partScrollAmount / this.partMaxScroll));
                        int thumbColor = this.isScrollingPartBar ? 0xFF38BDF8 : 0xFF64748B;
                        graphics.fill(barX, thumbY, barX + 4, thumbY + thumbH, thumbColor);
                    }
                }
            }
        }

        // 7. ウィジェット（固定ボタン群）描画
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static void renderHexapodInGui(GuiGraphics graphics, int centerX, int centerY, float scale, float yaw, float pitch, RcHexapodEntity entity) {
        PoseStack poseStack = graphics.pose();
        poseStack.pushPose();
        poseStack.translate(centerX, centerY, 150.0);
        poseStack.scale(scale, -scale, scale);
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));

        RenderSystem.enableDepthTest();
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        dispatcher.setRenderShadow(false);
        dispatcher.render(entity, 0.0, 0.0, 0.0, 0.0F, 1.0F, poseStack, graphics.bufferSource(), 15728880);
        graphics.flush();
        dispatcher.setRenderShadow(true);
        RenderSystem.disableDepthTest();

        poseStack.popPose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int panelX = this.width - PANEL_W - 14;
        int listTop = getPartListTop();
        int listBottom = getPartListBottom();
        int listRight = panelX + PANEL_W - 2;

        // 1. スクロールバーのクリック・ドラッグ開始判定
        if (button == 0 && this.partMaxScroll > 0
                && mouseX >= listRight - 8 && mouseX <= listRight + 2
                && mouseY >= listTop && mouseY <= listBottom) {
            this.isScrollingPartBar = true;
            updateScrollFromMouseY(mouseY);
            return true;
        }

        // 2. スクロール対象パーツボタンがリスト枠外の見切れ領域で誤クリックされないよう一時ガード
        boolean insideListClip = (mouseX >= panelX + 2 && mouseX <= listRight - 6 && mouseY >= listTop && mouseY <= listBottom);
        for (PartListEntry entry : this.partListEntries) {
            entry.button().active = entry.button().visible && insideListClip;
        }
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        for (PartListEntry entry : this.partListEntries) {
            entry.button().active = entry.button().visible;
        }
        if (handled) {
            return true;
        }

        // 3. 3Dビューポート上の左ドラッグ回転／部位クリック開始
        if (button == 0 && mouseX < panelX - 6) {
            this.isDragging = true;
            this.dragMoved = false;
            this.lastMouseX = mouseX;
            this.lastMouseY = mouseY;
            return true;
        }
        return false;
    }

    private void updateScrollFromMouseY(double mouseY) {
        if (this.partMaxScroll <= 0) return;
        int listTop = getPartListTop() + 2;
        int listBottom = getPartListBottom() - 2;
        int barH = Math.max(12, listBottom - listTop);
        double ratio = Mth.clamp((mouseY - listTop) / (double) barH, 0.0, 1.0);
        this.partScrollAmount = ratio * this.partMaxScroll;
        updatePartListPositions();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.isScrollingPartBar && button == 0) {
            updateScrollFromMouseY(mouseY);
            return true;
        }
        if (this.isDragging && button == 0) {
            double dx = mouseX - this.lastMouseX;
            double dy = mouseY - this.lastMouseY;
            if (Math.abs(dx) > 2.0 || Math.abs(dy) > 2.0) {
                this.dragMoved = true;
            }
            this.previewYaw += (float) dx * 0.7f;
            this.previewPitch = Mth.clamp(this.previewPitch + (float) dy * 0.5f, -30.0f, 75.0f);
            this.lastMouseX = mouseX;
            this.lastMouseY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.isScrollingPartBar && button == 0) {
            this.isScrollingPartBar = false;
            return true;
        }
        if (this.isDragging && button == 0) {
            this.isDragging = false;
            if (!this.dragMoved) {
                // ドラッグせずにクリックした場合 ➜ 3D部位ヒット判定でスロット選択！
                String clickedSlot = pickSlotAtMouse(mouseX, mouseY);
                if (clickedSlot != null) {
                    if (!clickedSlot.equals(this.selectedSlot)) {
                        this.partScrollAmount = 0.0;
                    }
                    this.selectedSlot = clickedSlot;
                    this.statusMessage = clickedSlot + " を選択しました。右側パネルからパーツを交換できます";
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.2f, 0.5f));
                    rebuildPartActionButtons();
                }
            }
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int panelX = this.width - PANEL_W - 14;
        // 右側パネル上にカーソルがある場合はパーツ一覧をスクロール
        if (mouseX >= panelX - 4 && this.partMaxScroll > 0) {
            this.partScrollAmount = Mth.clamp(this.partScrollAmount - scrollY * 22.0, 0.0, this.partMaxScroll);
            updatePartListPositions();
            return true;
        }
        // それ以外の3Dビューポート領域では3Dモデルをズーム
        this.previewZoom = Mth.clamp(this.previewZoom + (float) scrollY * 10.0f, 45.0f, 180.0f);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
