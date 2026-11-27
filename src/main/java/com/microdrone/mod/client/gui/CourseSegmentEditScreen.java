package com.microdrone.mod.client.gui;

import com.microdrone.mod.block.road.CourseRecorderBlockEntity;
import com.microdrone.mod.block.road.RoadSplineData;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * コース各区間（セグメント）設定一覧＆エディタ画面
 * 道幅・バンク角のスライダー調整、全コース種類（通常・ジャンプ台・360°ループ）、曲線フィット等の詳細設定に対応
 * 設定中のマーカーはGUIを閉じた後も壁貫通目印枠＆ビーム光柱が点灯維持される
 */
public class CourseSegmentEditScreen extends Screen {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Screen parentScreen;
    private final BlockPos recorderPos;
    private final CourseRecorderBlockEntity recorderBe;
    private final CourseRecorderBlockEntity.BlueprintData blueprint;
    private final String blueprintName;

    // 始点マーカーのエントリリスト（セグメントリスト）
    private final List<CourseRecorderBlockEntity.MarkerEntry> startSegments = new ArrayList<>();
    private int currentSegmentIndex = 0;

    // 編集用ウィジェット
    private Button prevSegBtn;
    private Button nextSegBtn;
    private Button modeBtn;
    private Button arcFitBtn;
    private Button turnDirBtn;
    private Button surfaceBtn;
    private AbstractSliderButton widthSlider;
    private AbstractSliderButton bankSlider;

    public BlockPos getRecorderPos() {
        return this.recorderPos;
    }

    public CourseRecorderBlockEntity.BlueprintData getBlueprint() {
        return this.blueprint;
    }

    public CourseSegmentEditScreen(Screen parentScreen, BlockPos recorderPos, CourseRecorderBlockEntity recorderBe, CourseRecorderBlockEntity.BlueprintData blueprint, String blueprintName) {
        super(Component.literal("COURSE SEGMENT EDITOR // 区間設定＆マーカーエディタ"));
        this.parentScreen = parentScreen;
        this.recorderPos = recorderPos;
        this.recorderBe = recorderBe;
        this.blueprint = blueprint;
        this.blueprintName = blueprintName;

        // 設計図から始点マーカー（セグメント）を抽出
        if (blueprint != null && blueprint.markers != null) {
            for (CourseRecorderBlockEntity.MarkerEntry m : blueprint.markers) {
                if ("start".equalsIgnoreCase(m.type)) {
                    startSegments.add(m);
                }
            }
        }
        updateSelectedMarkerHighlight();
    }

    private void updateSelectedMarkerHighlight() {
        if (!startSegments.isEmpty() && currentSegmentIndex >= 0 && currentSegmentIndex < startSegments.size()) {
            int markerId = startSegments.get(currentSegmentIndex).id;
            if (this.recorderBe != null) {
                this.recorderBe.setSelectedMarkerId(markerId);
            }
        }
    }

    @Override
    protected void init() {
        super.init();

        int panelW = 330;
        int panelH = 248;
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;

        if (startSegments.isEmpty()) {
            this.addRenderableWidget(Button.builder(Component.literal("戻る"), btn -> this.onClose())
                    .bounds(left + 60, top + 100, panelW - 120, 20).build());
            return;
        }

        // 1. 上部: セグメント前後ナビゲーション
        this.prevSegBtn = Button.builder(Component.literal("◀ 前の区間"), btn -> {
            currentSegmentIndex--;
            if (currentSegmentIndex < 0) currentSegmentIndex = startSegments.size() - 1;
            updateSelectedMarkerHighlight();
            rebuildWidgets();
        }).bounds(left + 20, top + 36, 80, 20).build();
        this.addRenderableWidget(this.prevSegBtn);

        this.nextSegBtn = Button.builder(Component.literal("次の区間 ▶"), btn -> {
            currentSegmentIndex = (currentSegmentIndex + 1) % startSegments.size();
            updateSelectedMarkerHighlight();
            rebuildWidgets();
        }).bounds(left + panelW - 100, top + 36, 80, 20).build();
        this.addRenderableWidget(this.nextSegBtn);

        var seg = getCurrentSegment();
        if (seg == null) return;

        int rowW = panelW - 40;
        int halfW = (rowW - 10) / 2;

        // 2. コースの種類（全モード対応: 通常道路 ⇄ ジャンプ台 ⇄ 360°ループ）
        this.modeBtn = Button.builder(getModeText(seg), btn -> {
            // 0=ROAD, 1=JUMP_RAMP, 2=LOOP_360
            seg.roadMode = (seg.roadMode + 1) % 3;
            btn.setMessage(getModeText(seg));
        }).bounds(left + 20, top + 62, halfW, 20).build();
        this.addRenderableWidget(this.modeBtn);

        // 3. 曲線フィットモード（真円フィット ⇄ 手動ベジェ）
        this.arcFitBtn = Button.builder(getArcFitText(seg), btn -> {
            seg.arcFitMode = !seg.arcFitMode;
            btn.setMessage(getArcFitText(seg));
        }).bounds(left + 30 + halfW, top + 62, halfW, 20).build();
        this.addRenderableWidget(this.arcFitBtn);

        // 4. 路面タイプ（全4種: アスファルト ⇄ ダート ⇄ アイス ⇄ 水たまり）
        this.surfaceBtn = Button.builder(getSurfaceText(seg), btn -> {
            seg.surfaceType = (seg.surfaceType + 1) % 4;
            btn.setMessage(getSurfaceText(seg));
        }).bounds(left + 20, top + 86, halfW, 20).build();
        this.addRenderableWidget(this.surfaceBtn);

        // 5. カーブ進行方向（左カーブ ⇄ 右カーブ）
        this.turnDirBtn = Button.builder(getTurnDirText(seg), btn -> {
            seg.turnDirection = (seg.turnDirection == 0) ? 1 : 0;
            btn.setMessage(getTurnDirText(seg));
        }).bounds(left + 30 + halfW, top + 86, halfW, 20).build();
        this.addRenderableWidget(this.turnDirBtn);

        // 6. 道幅スライダー (4.0m 〜 9.0m, 0.5m刻み - マーカー仕様準拠)
        float minW = RoadSplineData.MIN_ROAD_WIDTH;
        float maxW = RoadSplineData.MAX_ROAD_WIDTH;
        float curWidth = Math.max(minW, Math.min(maxW, seg.roadWidth));
        double widthSliderVal = (curWidth - minW) / (maxW - minW);
        this.widthSlider = new AbstractSliderButton(left + 20, top + 110, halfW, 20,
                Component.literal("道幅: " + String.format("%.1f", curWidth) + "m"), widthSliderVal) {
            @Override
            protected void updateMessage() {
                var s = getCurrentSegment();
                if (s != null) {
                    setMessage(Component.literal("道幅: " + String.format("%.1f", s.roadWidth) + "m"));
                }
            }

            @Override
            protected void applyValue() {
                var s = getCurrentSegment();
                if (s != null) {
                    float w = minW + (float) this.value * (maxW - minW);
                    s.roadWidth = Math.round(w * 2.0f) / 2.0f; // 0.5m刻み
                }
            }
        };
        this.addRenderableWidget(this.widthSlider);

        // 7. 最大バンク角スライダー (0° 〜 60°, 1°刻み)
        float curBank = Math.max(0.0f, Math.min(60.0f, seg.maxBankAngle));
        double bankSliderVal = curBank / 60.0f;
        this.bankSlider = new AbstractSliderButton(left + 30 + halfW, top + 110, halfW, 20,
                Component.literal("バンク角: " + (int) curBank + "°"), bankSliderVal) {
            @Override
            protected void updateMessage() {
                var s = getCurrentSegment();
                if (s != null) {
                    setMessage(Component.literal("バンク角: " + (int) s.maxBankAngle + "°"));
                }
            }

            @Override
            protected void applyValue() {
                var s = getCurrentSegment();
                if (s != null) {
                    s.maxBankAngle = Math.round((float) this.value * 60.0f);
                }
            }
        };
        this.addRenderableWidget(this.bankSlider);

        // 8. 一括変更ボタン群
        this.addRenderableWidget(Button.builder(Component.literal("🏁 全区間アスファルト"), btn -> {
            for (var s : startSegments) s.surfaceType = 0;
            surfaceBtn.setMessage(getSurfaceText(seg));
        }).bounds(left + 20, top + 136, halfW, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("❄️ 全区間アイス(氷)"), btn -> {
            for (var s : startSegments) s.surfaceType = 2; // 2=ICE
            surfaceBtn.setMessage(getSurfaceText(seg));
        }).bounds(left + 30 + halfW, top + 136, halfW, 18).build());

        // 9. 一括道幅 (+1m / -1m)
        this.addRenderableWidget(Button.builder(Component.literal("↔️ 全道幅 +1m"), btn -> {
            for (var s : startSegments) s.roadWidth = Math.min(RoadSplineData.MAX_ROAD_WIDTH, s.roadWidth + 1.0f);
            rebuildWidgets();
        }).bounds(left + 20, top + 158, halfW, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("↔️ 全道幅 -1m"), btn -> {
            for (var s : startSegments) s.roadWidth = Math.max(RoadSplineData.MIN_ROAD_WIDTH, s.roadWidth - 1.0f);
            rebuildWidgets();
        }).bounds(left + 30 + halfW, top + 158, halfW, 18).build());

        // 10. 保存ボタン & 完了ボタン
        this.addRenderableWidget(Button.builder(Component.literal("§e💾 設計図に保存"), btn -> {
            saveChangesToFile();
        }).bounds(left + 20, top + 184, halfW, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("§a✔ 完了 (戻る)"), btn -> {
            this.onClose();
        }).bounds(left + 30 + halfW, top + 184, halfW, 22).build());

        // 11. 閉じるボタン（※設定中ビームは点灯したまま保持！）
        this.addRenderableWidget(Button.builder(Component.literal("閉じて周囲を確認 (ビーム点灯中)"), btn -> {
            updateSelectedMarkerHighlight();
            if (this.recorderBe != null) {
                this.recorderBe.setPreviewBlueprintData(this.blueprint, this.recorderBe.getPreviewRotationSteps(), true);
            }
            if (this.minecraft != null) {
                this.minecraft.setScreen(null);
                if (this.minecraft.gui != null) {
                    this.minecraft.gui.setOverlayMessage(Component.literal("§6[設定中ビーム点灯中] 選択中マーカーに透過枠＆光柱が表示されています"), false);
                }
            }
        }).bounds(left + 20, top + 212, rowW, 18).build());
    }

    private CourseRecorderBlockEntity.MarkerEntry getCurrentSegment() {
        if (!startSegments.isEmpty() && currentSegmentIndex >= 0 && currentSegmentIndex < startSegments.size()) {
            return startSegments.get(currentSegmentIndex);
        }
        return null;
    }

    private Component getModeText(CourseRecorderBlockEntity.MarkerEntry seg) {
        String name = switch (seg.roadMode) {
            case 1 -> "§eジャンプ台";
            case 2 -> "§6360°縦ループ";
            default -> "§f通常道路";
        };
        return Component.literal("種類: " + name);
    }

    private Component getArcFitText(CourseRecorderBlockEntity.MarkerEntry seg) {
        return Component.literal("曲線: " + (seg.arcFitMode ? "真円フィット" : "手動ベジェ"));
    }

    private Component getSurfaceText(CourseRecorderBlockEntity.MarkerEntry seg) {
        String surf = switch (seg.surfaceType) {
            case 1 -> "ダート (土)";
            case 2 -> "§bアイス (氷)";
            case 3 -> "§9水たまり";
            default -> "アスファルト";
        };
        return Component.literal("路面: " + surf);
    }

    private Component getTurnDirText(CourseRecorderBlockEntity.MarkerEntry seg) {
        return Component.literal("カーブ: " + (seg.turnDirection == 0 ? "左カーブ" : "右カーブ"));
    }

    private void saveChangesToFile() {
        if (this.blueprint == null || this.blueprintName == null || this.blueprintName.isEmpty()) return;
        try {
            Path blueprintDir = FMLPaths.CONFIGDIR.get().resolve("microdrone/blueprints");
            Files.createDirectories(blueprintDir);
            Path file = blueprintDir.resolve(this.blueprintName + ".json");
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(this.blueprint, writer);
            }
            if (this.minecraft != null && this.minecraft.player != null) {
                this.minecraft.player.displayClientMessage(Component.literal("§a[設計図エディタ] 変更を保存しました: " + file.getFileName()), false);
            }
        } catch (Exception e) {
            if (this.minecraft != null && this.minecraft.player != null) {
                this.minecraft.player.displayClientMessage(Component.literal("§c[エラー] 保存に失敗しました: " + e.getMessage()), false);
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // 背景ブラー無効化（クリアビュー）
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        int panelW = 330;
        int panelH = 248;
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;

        // サイバーダーク背景
        guiGraphics.fill(left, top, left + panelW, top + panelH, 0xEE101622);
        // ゴールドアクセント外枠
        guiGraphics.renderOutline(left, top, panelW, panelH, 0xFFFFB300);

        // ヘッダータイトル
        guiGraphics.drawString(this.font, "§6§lCOURSE SEGMENTS // 区間設定＆マーカーエディタ", left + 16, top + 10, 0xFFFFFFFF, false);

        if (!startSegments.isEmpty()) {
            var seg = getCurrentSegment();
            String segInfo = "区間 #" + (currentSegmentIndex + 1) + " / " + startSegments.size()
                    + " (始点 ID:" + (seg != null ? seg.id : "?") + " ➜ 終点 ID:" + (seg != null && seg.linkedEndId != null ? seg.linkedEndId : "-") + ")";
            guiGraphics.drawCenteredString(this.font, "§e§l" + segInfo, this.width / 2, top + 42, 0xFFFFFF);
            guiGraphics.drawString(this.font, "§7※ 選択中のマーカーに壁透過の目印枠＆光柱ビームが点灯中", left + 18, top + 22, 0xFFAAAAAA, false);
        } else {
            guiGraphics.drawCenteredString(this.font, "§c設計図にセグメントが存在しません", this.width / 2, top + 60, 0xFFFFFF);
        }

        super.render(guiGraphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        updateSelectedMarkerHighlight();
        if (this.recorderBe != null) {
            this.recorderBe.setPreviewBlueprintData(this.blueprint, this.recorderBe.getPreviewRotationSteps(), true);
        }
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parentScreen);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
