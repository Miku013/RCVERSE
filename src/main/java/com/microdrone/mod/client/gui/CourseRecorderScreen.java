package com.microdrone.mod.client.gui;

import com.microdrone.mod.block.road.CourseRecorderBlockEntity;
import com.microdrone.mod.network.CourseRecorderPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * コースレコーダー操作画面 (GUI)
 * コース名の指定、既存設計図の選択、スキャン範囲設定、スキャン＆保存、コース召喚を直感的に操作可能
 */
public class CourseRecorderScreen extends Screen {

    private final BlockPos pos;
    private final CourseRecorderBlockEntity recorderBe;

    private EditBox nameEditBox;
    private int selectedRadius = 256;
    private int selectedHeight = 128;
    private boolean autoExcavate = true;
    private int rotationSteps = 0; // 0=0°(自動・ブロック向き基準), 1=+90°, 2=+180°, 3=+270°
    private boolean previewActive = true; // 確定前持続ゴーストプレビュー

    private final List<String> existingBlueprints = new ArrayList<>();
    private int selectedBlueprintIndex = -1;
    private CourseRecorderBlockEntity.BlueprintData currentBlueprint = null;

    private Button radiusBtn;
    private Button heightBtn;
    private Button excavateBtn;
    private Button rotationBtn;
    private Button previewToggleBtn;

    public BlockPos getBlockPos() {
        return this.pos;
    }

    public int getRotationSteps() {
        return this.rotationSteps;
    }

    public boolean isPreviewActive() {
        return this.previewActive;
    }

    public int getSelectedMarkerId() {
        return this.recorderBe != null ? this.recorderBe.getSelectedMarkerId() : -1;
    }

    public CourseRecorderBlockEntity.BlueprintData getCurrentBlueprint() {
        return this.currentBlueprint;
    }

    private void syncPreviewToBlockEntity() {
        if (this.recorderBe != null) {
            String cName = this.nameEditBox != null ? this.nameEditBox.getValue().trim() : this.recorderBe.getCourseName();
            this.recorderBe.setPreviewState(cName, this.rotationSteps, this.previewActive);
        }
    }

    private void updateCurrentBlueprint(String name) {
        if (name == null || name.trim().isEmpty()) {
            this.currentBlueprint = null;
            syncPreviewToBlockEntity();
            return;
        }
        try {
            Path file = FMLPaths.CONFIGDIR.get().resolve("microdrone/blueprints/" + name.trim() + ".json");
            if (Files.exists(file)) {
                try (var reader = Files.newBufferedReader(file, java.nio.charset.StandardCharsets.UTF_8)) {
                    this.currentBlueprint = new com.google.gson.Gson().fromJson(reader, CourseRecorderBlockEntity.BlueprintData.class);
                }
            } else {
                this.currentBlueprint = null;
            }
        } catch (Exception e) {
            this.currentBlueprint = null;
        }
        syncPreviewToBlockEntity();
    }

    public CourseRecorderScreen(BlockPos pos) {
        super(Component.literal("COURSE RECORDER // コース記録＆召喚コンソール"));
        this.pos = pos;
        var be = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getBlockEntity(pos) : null;
        if (be instanceof CourseRecorderBlockEntity r) {
            this.recorderBe = r;
            this.selectedRadius = r.getScanRadius();
            this.rotationSteps = r.getPreviewRotationSteps();
            this.previewActive = r.isPreviewActive();
        } else {
            this.recorderBe = null;
        }
        loadExistingBlueprints();
    }

    public static void open(BlockPos pos) {
        Minecraft.getInstance().setScreen(new CourseRecorderScreen(pos));
    }

    private void loadExistingBlueprints() {
        existingBlueprints.clear();
        try {
            Path dir = FMLPaths.CONFIGDIR.get().resolve("microdrone/blueprints");
            if (Files.exists(dir)) {
                try (var stream = Files.list(dir)) {
                    stream.filter(p -> p.toString().endsWith(".json"))
                            .map(p -> p.getFileName().toString().replace(".json", ""))
                            .sorted()
                            .forEach(existingBlueprints::add);
                }
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void init() {
        super.init();

        int panelW = 280;
        int panelH = 248;
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;

        String initName = this.recorderBe != null ? this.recorderBe.getCourseName() : "default_course";

        // コース名入力欄
        this.nameEditBox = new EditBox(this.font, left + 20, top + 42, panelW - 40, 18, Component.literal("Course Name"));
        this.nameEditBox.setMaxLength(32);
        this.nameEditBox.setValue(initName);
        this.nameEditBox.setResponder(this::updateCurrentBlueprint);
        this.addRenderableWidget(this.nameEditBox);
        updateCurrentBlueprint(initName);

        // 既存設計図の前後選択ボタン
        this.addRenderableWidget(Button.builder(Component.literal("◀ 前の設計図"), btn -> {
            if (!existingBlueprints.isEmpty()) {
                selectedBlueprintIndex--;
                if (selectedBlueprintIndex < 0) selectedBlueprintIndex = existingBlueprints.size() - 1;
                nameEditBox.setValue(existingBlueprints.get(selectedBlueprintIndex));
            }
        }).bounds(left + 20, top + 66, (panelW - 45) / 2, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("次の設計図 ▶"), btn -> {
            if (!existingBlueprints.isEmpty()) {
                selectedBlueprintIndex = (selectedBlueprintIndex + 1) % existingBlueprints.size();
                nameEditBox.setValue(existingBlueprints.get(selectedBlueprintIndex));
            }
        }).bounds(left + 25 + (panelW - 45) / 2, top + 66, (panelW - 45) / 2, 20).build());

        // スキャン範囲切り替えボタン
        this.radiusBtn = Button.builder(Component.literal("スキャン半径: " + selectedRadius + "m"), btn -> {
            if (selectedRadius == 64) selectedRadius = 128;
            else if (selectedRadius == 128) selectedRadius = 256;
            else if (selectedRadius == 256) selectedRadius = 512;
            else selectedRadius = 64;
            btn.setMessage(Component.literal("スキャン半径: " + selectedRadius + "m"));
        }).bounds(left + 20, top + 94, (panelW - 45) / 2, 20).build();
        this.addRenderableWidget(this.radiusBtn);

        // スキャン高低差切り替えボタン
        this.heightBtn = Button.builder(Component.literal("スキャン高低差: ±" + selectedHeight + "m"), btn -> {
            if (selectedHeight == 32) selectedHeight = 64;
            else if (selectedHeight == 64) selectedHeight = 128;
            else if (selectedHeight == 128) selectedHeight = 256;
            else selectedHeight = 32;
            btn.setMessage(Component.literal("スキャン高低差: ±" + selectedHeight + "m"));
        }).bounds(left + 25 + (panelW - 45) / 2, top + 94, (panelW - 45) / 2, 20).build();
        this.addRenderableWidget(this.heightBtn);

        // トンネル自動採掘＆シーリング トグルボタン
        this.excavateBtn = Button.builder(Component.literal("トンネル防壁: " + (autoExcavate ? "§aON" : "§7OFF")), btn -> {
            autoExcavate = !autoExcavate;
            btn.setMessage(Component.literal("トンネル防壁: " + (autoExcavate ? "§aON" : "§7OFF")));
        }).bounds(left + 20, top + 120, (panelW - 45) / 2, 20).build();
        this.addRenderableWidget(this.excavateBtn);

        // コース方角回転ボタン (0° / +90° / +180° / +270°)
        this.rotationBtn = Button.builder(Component.literal("回転: " + getRotationText()), btn -> {
            rotationSteps = (rotationSteps + 1) % 4;
            btn.setMessage(Component.literal("回転: " + getRotationText()));
            this.previewActive = true;
            if (this.previewToggleBtn != null) {
                this.previewToggleBtn.setMessage(Component.literal("ゴースト: §a表示中"));
            }
            syncPreviewToBlockEntity();
        }).bounds(left + 25 + (panelW - 45) / 2, top + 120, (panelW - 45) / 2, 20).build();
        this.addRenderableWidget(this.rotationBtn);

        // アクションボタン: スキャン＆記録保存
        this.addRenderableWidget(Button.builder(Component.literal("§e💾 周囲をスキャンして記録保存"), btn -> {
            sendPayload(1);
            this.onClose();
        }).bounds(left + 20, top + 146, panelW - 40, 20).build());

        // アクションボタン: 各区間（セグメント）設定一覧＆エディタ画面を開く
        this.addRenderableWidget(Button.builder(Component.literal("§6📑 各区間（セグメント）設定一覧・編集"), btn -> {
            if (this.currentBlueprint != null && this.currentBlueprint.markers != null && !this.currentBlueprint.markers.isEmpty()) {
                String cName = this.nameEditBox != null ? this.nameEditBox.getValue().trim() : "default_course";
                if (this.minecraft != null) {
                    this.minecraft.setScreen(new CourseSegmentEditScreen(this, this.pos, this.recorderBe, this.currentBlueprint, cName));
                }
            } else {
                if (this.minecraft != null && this.minecraft.player != null) {
                    this.minecraft.player.displayClientMessage(Component.literal("§c[注意] 設計図が読み込まれていないか、セグメントが存在しません。"), false);
                }
            }
        }).bounds(left + 20, top + 170, panelW - 40, 20).build());

        // アクションボタン: この場所にコースを召喚
        this.addRenderableWidget(Button.builder(Component.literal("§a🚀 この場所にコースを自動召喚"), btn -> {
            this.previewActive = false;
            syncPreviewToBlockEntity();
            sendPayload(2);
            this.onClose();
        }).bounds(left + 20, top + 194, panelW - 40, 22).build());

        // ゴーストプレビュートグルボタン（確定前ならGUIを閉じてもワールド上にゴーストを維持）
        this.previewToggleBtn = Button.builder(Component.literal("ゴースト: " + (previewActive ? "§a表示中" : "§7非表示")), btn -> {
            previewActive = !previewActive;
            btn.setMessage(Component.literal("ゴースト: " + (previewActive ? "§a表示中" : "§7非表示")));
            syncPreviewToBlockEntity();
        }).bounds(left + 20, top + 220, (panelW - 45) / 2, 18).build();
        this.addRenderableWidget(this.previewToggleBtn);

        // 閉じるボタン
        this.addRenderableWidget(Button.builder(Component.literal("閉じる"), btn -> this.onClose())
                .bounds(left + 25 + (panelW - 45) / 2, top + 220, (panelW - 45) / 2, 18).build());
    }

    @Override
    public void onClose() {
        super.onClose();
        if (this.previewActive && this.currentBlueprint != null && this.currentBlueprint.markers != null && !this.currentBlueprint.markers.isEmpty()) {
            if (this.minecraft != null && this.minecraft.gui != null) {
                this.minecraft.gui.setOverlayMessage(Component.literal("§e[コースプレビュー] ゴースト表示中 // 周囲を歩いて向きと配置を確認できます"), false);
            }
        }
    }

    private String getRotationText() {
        return switch (rotationSteps) {
            case 1 -> "+90° 時計回り";
            case 2 -> "+180° 反転";
            case 3 -> "+270° 反時計";
            default -> "0° (自動連動)";
        };
    }

    private void sendPayload(int action) {
        String cName = this.nameEditBox.getValue().trim();
        if (cName.isEmpty()) cName = "recorded_course";
        PacketDistributor.sendToServer(new CourseRecorderPayload(
                this.pos,
                cName,
                this.selectedRadius,
                this.selectedHeight,
                this.autoExcavate,
                this.rotationSteps,
                action
        ));
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // 背景ブラー（ぼやけシェーダー）を無効化し、背後のワールドをクリアなまま維持
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // 背景ブラー処理は呼ばず、GUIパネルのみを描画
        int panelW = 280;
        int panelH = 248;
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;

        // 半透明サイバーダーク背景
        guiGraphics.fill(left, top, left + panelW, top + panelH, 0xEE101622);
        // サイアンアクセント外枠
        guiGraphics.renderOutline(left, top, panelW, panelH, 0xFF00E5FF);

        // ヘッダータイトル
        guiGraphics.drawString(this.font, "§b§lCOURSE RECORDER", left + 20, top + 12, 0xFFFFFFFF, false);
        guiGraphics.drawString(this.font, "§7コース相対記録・設計図管理システム", left + 20, top + 22, 0xFFAAAAAA, false);

        // 入力ラベル
        guiGraphics.drawString(this.font, "§fコース名 / 設計図ファイル名:", left + 20, top + 33, 0xFFCCCCCC, false);

        super.render(guiGraphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
