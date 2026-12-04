package com.microdrone.mod.block.road;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.block.ModBlocks;
import com.microdrone.mod.block.entity.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.fml.loading.FMLPaths;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * コースレコードブロック用 BlockEntity
 * 周囲のマーカーを走査し、相対座標系としてコース設計図（Blueprint JSON）に記録・保存・展開を行います。
 */
public class CourseRecorderBlockEntity extends BlockEntity {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private int scanRadius = 256; // デフォルトで半径256m（直径512mの巨大サーキットもカバー）
    private int scanHeight = 128; // デフォルトで高低差±128m（山岳峠道も完全カバー）
    private String courseName = "default_course";

    // 確定前持続ゴーストプレビュー機能
    private boolean previewActive = false;
    private String previewBlueprintName = "default_course";
    private int previewRotationSteps = 0;
    private int selectedMarkerId = -1; // 選択中マーカー（壁貫通ハイライト用）
    private BlueprintData cachedPreviewBlueprint = null;

    public CourseRecorderBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModBlockEntities.COURSE_RECORDER_BE.get(), pos, blockState);
    }

    public int getSelectedMarkerId() {
        return selectedMarkerId;
    }

    public void setSelectedMarkerId(int id) {
        this.selectedMarkerId = id;
    }

    public boolean isPreviewActive() {
        return previewActive;
    }

    public void setPreviewActive(boolean active) {
        this.previewActive = active;
        notifyClientUpdate();
    }

    public String getPreviewBlueprintName() {
        return previewBlueprintName;
    }

    public int getPreviewRotationSteps() {
        return previewRotationSteps;
    }

    public void setPreviewState(String blueprintName, int rotationSteps, boolean active) {
        this.previewBlueprintName = blueprintName;
        this.previewRotationSteps = rotationSteps;
        this.previewActive = active;
        this.cachedPreviewBlueprint = null; // キャッシュ更新
        notifyClientUpdate();
    }

    public void setPreviewBlueprintData(BlueprintData bp, int rotationSteps, boolean active) {
        this.cachedPreviewBlueprint = bp;
        if (bp != null) {
            this.previewBlueprintName = bp.name;
        }
        this.previewRotationSteps = rotationSteps;
        this.previewActive = active;
        notifyClientUpdate();
    }

    public BlueprintData getCachedPreviewBlueprint() {
        if (cachedPreviewBlueprint == null && previewBlueprintName != null && !previewBlueprintName.isEmpty()) {
            try {
                Path file = FMLPaths.CONFIGDIR.get().resolve("microdrone/blueprints/" + previewBlueprintName + ".json");
                if (Files.exists(file)) {
                    try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                        this.cachedPreviewBlueprint = GSON.fromJson(reader, BlueprintData.class);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return cachedPreviewBlueprint;
    }

    private void notifyClientUpdate() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public int getScanRadius() {
        return scanRadius;
    }

    public void setScanRadius(int scanRadius) {
        this.scanRadius = scanRadius;
        setChanged();
    }

    public String getCourseName() {
        return courseName;
    }

    public void setCourseName(String courseName) {
        this.courseName = courseName;
        setChanged();
    }

    /**
     * 設計図データモデル
     */
    public static class BlueprintData {
        public String name = "recorded_course";
        public String recordedDate = "";
        public String recorderFacing = "north"; // 記録時のレコーダーブロックの向き (north, south, east, west)
        public List<MarkerEntry> markers = new ArrayList<>();
    }

    public static class MarkerEntry {
        public String type; // "start" or "end"
        public int id;
        public int relX;
        public int relY;
        public int relZ;
        public String facing;
        public Integer linkedEndId; // startマーカー用: 接続先endのID

        // 道路パラメータ (startマーカー用)
        public int roadMode;
        public int surfaceType;
        public float roadWidth;
        public float maxBankAngle;
        public float startBankAngle;
        public float endBankAngle;
        public int turnDirection;
        public float controlPointDistance;
        public int segments;
        public float loopHeight;
        public float loopBoostMultiplier;
        public boolean arcFitMode;
    }

    /**
     * 周囲のマーカーをスキャンしてJSONに保存
     */
    public boolean scanAndRecordCourse(Player player) {
        if (level == null || level.isClientSide()) return false;

        player.displayClientMessage(Component.literal("§e[コースレコーダー] 周囲 " + scanRadius + "m (高低差±" + scanHeight + "m) のマーカーを高速スキャン中..."), false);

        Map<BlockPos, RoadStartBlockEntity> starts = new HashMap<>();
        Map<BlockPos, RoadEndBlockEntity> ends = new HashMap<>();

        // 1. チャンクベースの超高速BlockEntity走査 (全ブロックループを排除しノーラグで広域探索)
        int chunkRadius = (this.scanRadius + 15) / 16;
        int centerChunkX = SectionPos.blockToSectionCoord(worldPosition.getX());
        int centerChunkZ = SectionPos.blockToSectionCoord(worldPosition.getZ());

        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int cx = centerChunkX + dx;
                int cz = centerChunkZ + dz;
                if (!level.hasChunk(cx, cz)) continue;

                ChunkAccess chunk = level.getChunk(cx, cz);
                for (BlockPos bePos : chunk.getBlockEntitiesPos()) {
                    // 水平距離および高低差チェック
                    if (Math.abs(bePos.getY() - worldPosition.getY()) > scanHeight) continue;
                    if (Math.abs(bePos.getX() - worldPosition.getX()) > scanRadius) continue;
                    if (Math.abs(bePos.getZ() - worldPosition.getZ()) > scanRadius) continue;

                    BlockEntity be = chunk.getBlockEntity(bePos);
                    if (be instanceof RoadStartBlockEntity s) {
                        starts.put(bePos.immutable(), s);
                    } else if (be instanceof RoadEndBlockEntity e) {
                        ends.put(bePos.immutable(), e);
                    }
                }
            }
        }

        // 2. 連鎖追跡（ペア先がスキャン範囲境界外にあっても確実にコース全体を包括）
        int chainedEnds = 0;
        for (RoadStartBlockEntity s : new ArrayList<>(starts.values())) {
            BlockPos endPos = s.getLinkedEndPos();
            if (endPos != null && !ends.containsKey(endPos)) {
                if (level.isLoaded(endPos) && level.getBlockEntity(endPos) instanceof RoadEndBlockEntity endBe) {
                    ends.put(endPos.immutable(), endBe);
                    chainedEnds++;
                }
            }
        }
        int chainedStarts = 0;
        for (RoadEndBlockEntity e : new ArrayList<>(ends.values())) {
            BlockPos startPos = e.getLinkedStartPos();
            if (startPos != null && !starts.containsKey(startPos)) {
                if (level.isLoaded(startPos) && level.getBlockEntity(startPos) instanceof RoadStartBlockEntity startBe) {
                    starts.put(startPos.immutable(), startBe);
                    chainedStarts++;
                }
            }
        }

        if (starts.isEmpty() && ends.isEmpty()) {
            player.displayClientMessage(Component.literal("§c[コースレコーダー] 範囲内に道路マーカーが見つかりませんでした。"), false);
            return false;
        }

        BlueprintData blueprint = new BlueprintData();
        blueprint.name = this.courseName;
        blueprint.recordedDate = java.time.LocalDateTime.now().toString();
        Direction curFacing = getBlockState().hasProperty(CourseRecorderBlock.FACING)
                ? getBlockState().getValue(CourseRecorderBlock.FACING)
                : Direction.NORTH;
        blueprint.recorderFacing = curFacing.getName();

        // 終点マーカーにIDを採番
        Map<BlockPos, Integer> endIdMap = new HashMap<>();
        int currentId = 1;
        for (Map.Entry<BlockPos, RoadEndBlockEntity> entry : ends.entrySet()) {
            BlockPos p = entry.getKey();
            RoadEndBlockEntity endBe = entry.getValue();
            int id = currentId++;
            endIdMap.put(p, id);

            MarkerEntry marker = new MarkerEntry();
            marker.type = "end";
            marker.id = id;
            marker.relX = p.getX() - worldPosition.getX();
            marker.relY = p.getY() - worldPosition.getY();
            marker.relZ = p.getZ() - worldPosition.getZ();
            marker.facing = endBe.getBlockState().getValue(RoadEndBlock.FACING).getName();
            blueprint.markers.add(marker);
        }

        // 始点マーカーを記録
        int validSegments = 0;
        for (Map.Entry<BlockPos, RoadStartBlockEntity> entry : starts.entrySet()) {
            BlockPos p = entry.getKey();
            RoadStartBlockEntity startBe = entry.getValue();
            int id = currentId++;

            MarkerEntry marker = new MarkerEntry();
            marker.type = "start";
            marker.id = id;
            marker.relX = p.getX() - worldPosition.getX();
            marker.relY = p.getY() - worldPosition.getY();
            marker.relZ = p.getZ() - worldPosition.getZ();
            marker.facing = startBe.getBlockState().getValue(RoadStartBlock.FACING).getName();

            BlockPos linkedEnd = startBe.getLinkedEndPos();
            if (linkedEnd != null && endIdMap.containsKey(linkedEnd)) {
                marker.linkedEndId = endIdMap.get(linkedEnd);
                validSegments++;
            }

            RoadSplineData data = startBe.getSplineData();
            marker.roadMode = data.getRoadMode().getId();
            marker.surfaceType = data.getSurfaceType().getId();
            marker.roadWidth = data.getRoadWidth();
            marker.maxBankAngle = data.getMaxBankAngle();
            marker.startBankAngle = data.getStartBankAngle();
            marker.endBankAngle = data.getEndBankAngle();
            marker.turnDirection = data.getTurnDirection();
            marker.controlPointDistance = data.getControlPointDistance();
            marker.segments = data.getSegments();
            marker.loopHeight = data.getLoopHeight();
            marker.loopBoostMultiplier = data.getLoopBoostMultiplier();
            marker.arcFitMode = data.isArcFitMode();

            blueprint.markers.add(marker);
        }

        // JSONファイルに書き出し
        try {
            Path blueprintDir = FMLPaths.CONFIGDIR.get().resolve("microdrone/blueprints");
            Files.createDirectories(blueprintDir);
            File file = blueprintDir.resolve(this.courseName + ".json").toFile();
            try (Writer writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
                GSON.toJson(blueprint, writer);
            }

            player.displayClientMessage(Component.literal("§a§l[コースレコーダー] 記録成功！"), false);
            player.displayClientMessage(Component.literal("§f- 始点マーカー: §e" + starts.size() + " 個"), false);
            player.displayClientMessage(Component.literal("§f- 終点マーカー: §b" + ends.size() + " 個"), false);
            player.displayClientMessage(Component.literal("§f- 接続セグメント: §a" + validSegments + " 本"), false);
            player.displayClientMessage(Component.literal("§7保存先: config/microdrone/blueprints/" + this.courseName + ".json"), false);
            player.displayClientMessage(Component.literal("§6※ Shift+右クリック でこの場所を基準にコースを再召喚できます"), false);
            return true;
        } catch (Exception e) {
            MicroDroneMod.LOGGER.error("Failed to save course blueprint", e);
            player.displayClientMessage(Component.literal("§c[エラー] 設計図ファイルの保存に失敗しました: " + e.getMessage()), false);
            return false;
        }
    }

    /**
     * 保存済み設計図からコースをワールドに召喚（自動配置＆ペアリング＆方角回転対応）
     */
    public boolean spawnCourse(Player player) {
        return spawnCourse(player, true, 0);
    }

    public boolean spawnCourse(Player player, boolean autoExcavate) {
        return spawnCourse(player, autoExcavate, 0);
    }

    public boolean spawnCourse(Player player, boolean autoExcavate, int manualRotationSteps) {
        if (level == null || level.isClientSide()) return false;

        Path blueprintDir = FMLPaths.CONFIGDIR.get().resolve("microdrone/blueprints");
        File file = blueprintDir.resolve(this.courseName + ".json").toFile();
        if (!file.exists()) {
            player.displayClientMessage(Component.literal("§c[コースレコーダー] 設計図ファイルが見つかりません: " + file.getName()), false);
            player.displayClientMessage(Component.literal("§7先に通常右クリックでスキャン・記録してください。"), false);
            return false;
        }

        BlueprintData blueprint;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            blueprint = GSON.fromJson(reader, BlueprintData.class);
        } catch (Exception e) {
            MicroDroneMod.LOGGER.error("Failed to load course blueprint", e);
            player.displayClientMessage(Component.literal("§c[エラー] 設計図ファイルの読み込みに失敗しました: " + e.getMessage()), false);
            return false;
        }

        if (blueprint == null || blueprint.markers.isEmpty()) {
            player.displayClientMessage(Component.literal("§c[コースレコーダー] 設計図データが空です。"), false);
            return false;
        }

        // 方角回転ステップ数の算出: 記録時のレコーダー方角から現在のレコーダー方角への回転差分を算出
        Direction recordedFacing = Direction.byName(blueprint.recorderFacing);
        if (recordedFacing == null) recordedFacing = Direction.NORTH;

        Direction currentFacing = getBlockState().hasProperty(CourseRecorderBlock.FACING)
                ? getBlockState().getValue(CourseRecorderBlock.FACING)
                : Direction.NORTH;

        int baseSteps = 0;
        Direction temp = recordedFacing;
        while (temp != currentFacing && baseSteps < 4) {
            temp = temp.getClockWise();
            baseSteps++;
        }
        int totalSteps = (baseSteps + manualRotationSteps) % 4;

        String rotDesc = switch (totalSteps) {
            case 1 -> " (+90° 時計回り)";
            case 2 -> " (+180° 反転)";
            case 3 -> " (+270° 反時計回り)";
            default -> " (0° 基準)";
        };
        player.displayClientMessage(Component.literal("§e[コースレコーダー] 設計図 '" + blueprint.name + "' を召喚中..." + rotDesc), false);

        Map<Integer, BlockPos> spawnedEnds = new HashMap<>();
        List<MarkerEntry> startEntries = new ArrayList<>();
        Set<BlockPos> globalProtectedPositions = new HashSet<>();

        // コースレコーダー自身とその直下の土台を完全保護
        globalProtectedPositions.add(worldPosition.immutable());
        globalProtectedPositions.add(worldPosition.below().immutable());
        ensureFoundation(level, worldPosition);

        // 1. まず終点マーカーを配置
        for (MarkerEntry marker : blueprint.markers) {
            int[] rot = rotateCoords(marker.relX, marker.relZ, totalSteps);
            BlockPos targetPos = worldPosition.offset(rot[0], marker.relY, rot[1]);
            Direction origFacing = Direction.byName(marker.facing);
            Direction facing = rotateFacing(origFacing, totalSteps);

            if ("end".equalsIgnoreCase(marker.type)) {
                ensureFoundation(level, targetPos);
                ensurePathBridge(level, worldPosition, targetPos, globalProtectedPositions);

                BlockState state = ModBlocks.ROAD_END.get().defaultBlockState().setValue(RoadEndBlock.FACING, facing);
                level.setBlock(targetPos, state, 3);
                spawnedEnds.put(marker.id, targetPos);

                globalProtectedPositions.add(targetPos.immutable());
                globalProtectedPositions.add(targetPos.below().immutable());
            } else if ("start".equalsIgnoreCase(marker.type)) {
                startEntries.add(marker);
            }
        }

        // 2. 次に始点マーカーを配置し、パラメータ復元とペアリングを実行
        int linkedCount = 0;
        for (MarkerEntry marker : startEntries) {
            int[] rot = rotateCoords(marker.relX, marker.relZ, totalSteps);
            BlockPos targetPos = worldPosition.offset(rot[0], marker.relY, rot[1]);
            Direction origFacing = Direction.byName(marker.facing);
            Direction facing = rotateFacing(origFacing, totalSteps);

            ensureFoundation(level, targetPos);
            ensurePathBridge(level, worldPosition, targetPos, globalProtectedPositions);

            BlockState state = ModBlocks.ROAD_START.get().defaultBlockState().setValue(RoadStartBlock.FACING, facing);
            level.setBlock(targetPos, state, 3);

            globalProtectedPositions.add(targetPos.immutable());
            globalProtectedPositions.add(targetPos.below().immutable());

            if (level.getBlockEntity(targetPos) instanceof RoadStartBlockEntity startBe) {
                // パラメータ復元
                RoadSplineData data = startBe.getSplineData();
                data.setRoadMode(RoadSplineData.RoadMode.fromId(marker.roadMode));
                data.setSurfaceType(RoadSplineData.RoadSurfaceType.fromId(marker.surfaceType));
                data.setRoadWidth(marker.roadWidth);
                data.setMaxBankAngle(marker.maxBankAngle);
                data.setStartBankAngle(marker.startBankAngle);
                data.setEndBankAngle(marker.endBankAngle);
                data.setTurnDirection(marker.turnDirection);
                data.setControlPointDistance(marker.controlPointDistance);
                data.setSegments(marker.segments);
                data.setLoopHeight(marker.loopHeight);
                data.setLoopBoostMultiplier(marker.loopBoostMultiplier);
                data.setArcFitMode(marker.arcFitMode);

                // 終点との再ペアリング
                if (marker.linkedEndId != null && spawnedEnds.containsKey(marker.linkedEndId)) {
                    BlockPos endPos = spawnedEnds.get(marker.linkedEndId);
                    startBe.setLinkedEndPos(endPos);

                    if (level.getBlockEntity(endPos) instanceof RoadEndBlockEntity endBe) {
                        endBe.setLinkedStartPos(targetPos);
                    }
                    linkedCount++;
                }

                startBe.setChanged();
            }
        }

        // 3. トンネル自動採掘＆水流・砂利シーリング（全マーカーの土台を包括保護して実行）
        RoadTunnelExcavator.ExcavationResult totalExcavation = new RoadTunnelExcavator.ExcavationResult();
        if (autoExcavate) {
            for (MarkerEntry marker : startEntries) {
                if (marker.linkedEndId != null && spawnedEnds.containsKey(marker.linkedEndId)) {
                    int[] rot = rotateCoords(marker.relX, marker.relZ, totalSteps);
                    BlockPos startPos = worldPosition.offset(rot[0], marker.relY, rot[1]);
                    BlockPos endPos = spawnedEnds.get(marker.linkedEndId);
                    Direction origFacing = Direction.byName(marker.facing);
                    Direction startFacing = rotateFacing(origFacing, totalSteps);

                    Direction endFacing = Direction.SOUTH;
                    if (level.getBlockState(endPos).getBlock() instanceof RoadEndBlock) {
                        endFacing = level.getBlockState(endPos).getValue(RoadEndBlock.FACING);
                    }

                    if (level.getBlockEntity(startPos) instanceof RoadStartBlockEntity startBe) {
                        RoadSplineData splineData = startBe.getSplineData();
                        RoadTunnelExcavator.ExcavationResult res = RoadTunnelExcavator.excavateAndSeal(
                                level, startPos, startFacing, endPos, endFacing, splineData, globalProtectedPositions
                        );
                        totalExcavation.add(res);
                    }
                }
            }
        }

        // 4. 掘削完了後の二重フェイルセーフ: すべてのマーカーおよびレコーダー直下の土台を確実に最終補強
        for (BlockPos markerPos : spawnedEnds.values()) {
            ensureFoundation(level, markerPos);
        }
        for (MarkerEntry marker : startEntries) {
            int[] rot = rotateCoords(marker.relX, marker.relZ, totalSteps);
            BlockPos targetPos = worldPosition.offset(rot[0], marker.relY, rot[1]);
            ensureFoundation(level, targetPos);
        }
        ensureFoundation(level, worldPosition);

        // 召喚完了によりプレビュー（ゴースト）を自動終了
        this.previewActive = false;
        notifyClientUpdate();

        player.displayClientMessage(Component.literal("§a§l[コースレコーダー] コースの召喚が完了しました！"), false);
        player.displayClientMessage(Component.literal("§f- 復元マーカー数: §e" + (spawnedEnds.size() + startEntries.size()) + " 個"), false);
        player.displayClientMessage(Component.literal("§f- 復元道路セグメント: §a" + linkedCount + " 本"), false);
        if (autoExcavate && (totalExcavation.excavatedBlocks > 0 || totalExcavation.sealedBlocks > 0)) {
            player.displayClientMessage(Component.literal("§b- トンネル自動採掘: §e" + totalExcavation.excavatedBlocks + " ブロックをくり抜き"), false);
            player.displayClientMessage(Component.literal("§b- 安全シーリング: §a" + totalExcavation.sealedBlocks + " 箇所（水流・砂利防護壁）"), false);
        }
        return true;
    }

    /**
     * 相対座標 (relX, relZ) を時計回りに指定ステップ数 (90°単位) 回転
     */
    public static int[] rotateCoords(int relX, int relZ, int steps) {
        steps = (steps % 4 + 4) % 4;
        return switch (steps) {
            case 1 -> new int[]{-relZ, relX};   // +90° 時計回り
            case 2 -> new int[]{-relX, -relZ};  // +180°
            case 3 -> new int[]{relZ, -relX};   // +270° 時計回り
            default -> new int[]{relX, relZ};   // 0° (そのまま)
        };
    }

    /**
     * 方角 (Direction) を時計回りに指定ステップ数 (90°単位) 回転
     */
    public static Direction rotateFacing(Direction facing, int steps) {
        if (facing == null) return Direction.NORTH;
        steps = (steps % 4 + 4) % 4;
        Direction res = facing;
        for (int i = 0; i < steps; i++) {
            res = res.getClockWise();
        }
        return res;
    }

    /**
     * コースレコーダーとマーカーが至近距離（間1〜2ブロック等）にある場合、
     * 間の空間の直下に足場用ブロックを自動生成し、掘削から保護
     */
    private void ensurePathBridge(Level level, BlockPos from, BlockPos to, Set<BlockPos> protectedPositions) {
        int dist = Math.abs(from.getX() - to.getX()) + Math.abs(from.getY() - to.getY()) + Math.abs(from.getZ() - to.getZ());
        if (dist <= 3) {
            // 直線補間で間のブロックを特定
            int dx = Integer.compare(to.getX(), from.getX());
            int dz = Integer.compare(to.getZ(), from.getZ());
            BlockPos mid = from.offset(dx, 0, dz);
            if (!mid.equals(from) && !mid.equals(to)) {
                ensureFoundation(level, mid.above()); // mid自体を足場として確保
                protectedPositions.add(mid.immutable());
                protectedPositions.add(mid.below().immutable());
            }
        }
    }

    /**
     * マーカーが空中に浮いて外れるのを防ぐため、直下に強固な土台ブロックを自動生成
     */
    private void ensureFoundation(Level level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState belowState = level.getBlockState(below);
        if (belowState.isAir() || !belowState.isSolid() || !belowState.getFluidState().isEmpty() || belowState.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) {
            level.setBlock(below, net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("ScanRadius", this.scanRadius);
        tag.putInt("ScanHeight", this.scanHeight);
        tag.putString("CourseName", this.courseName);
        tag.putBoolean("PreviewActive", this.previewActive);
        tag.putString("PreviewBlueprint", this.previewBlueprintName);
        tag.putInt("PreviewRotation", this.previewRotationSteps);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("ScanRadius")) this.scanRadius = tag.getInt("ScanRadius");
        if (tag.contains("ScanHeight")) this.scanHeight = tag.getInt("ScanHeight");
        if (tag.contains("CourseName")) this.courseName = tag.getString("CourseName");
        if (tag.contains("PreviewActive")) this.previewActive = tag.getBoolean("PreviewActive");
        if (tag.contains("PreviewBlueprint")) this.previewBlueprintName = tag.getString("PreviewBlueprint");
        if (tag.contains("PreviewRotation")) this.previewRotationSteps = tag.getInt("PreviewRotation");
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider lookupProvider) {
        super.onDataPacket(net, pkt, lookupProvider);
        if (pkt.getTag() != null) {
            loadAdditional(pkt.getTag(), lookupProvider);
            this.cachedPreviewBlueprint = null;
        }
    }
}
