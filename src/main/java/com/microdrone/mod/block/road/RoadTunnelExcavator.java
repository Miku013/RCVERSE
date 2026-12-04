package com.microdrone.mod.block.road;

import com.microdrone.mod.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 道路スプライン軌道に沿った「自動トンネル採掘」および「水流・砂利シーリング（防壁・蓋）」を行うユーティリティクラス
 */
public class RoadTunnelExcavator {

    public static class ExcavationResult {
        public int excavatedBlocks = 0;
        public int sealedBlocks = 0;

        public void add(ExcavationResult other) {
            this.excavatedBlocks += other.excavatedBlocks;
            this.sealedBlocks += other.sealedBlocks;
        }
    }

    /**
     * 道路区間（始点〜終点）のトンネル空間をくり抜き、周囲の水流・落下系ブロックをシーリング
     */
    public static ExcavationResult excavateAndSeal(
            Level level,
            BlockPos startPos,
            Direction startFacing,
            BlockPos endPos,
            Direction endFacing,
            RoadSplineData splineData) {
        return excavateAndSeal(level, startPos, startFacing, endPos, endFacing, splineData, Collections.emptySet());
    }

    /**
     * 道路区間（始点〜終点）のトンネル空間をくり抜き、周囲の水流・落下系ブロックをシーリング
     * 全マーカーおよび記録装置の土台（直下ブロック）を確実に保護
     */
    public static ExcavationResult excavateAndSeal(
            Level level,
            BlockPos startPos,
            Direction startFacing,
            BlockPos endPos,
            Direction endFacing,
            RoadSplineData splineData,
            Set<BlockPos> globalProtectedPositions) {

        ExcavationResult result = new ExcavationResult();
        if (level == null || level.isClientSide()) return result;

        // 1. スプライン曲線の各サンプル点を取得
        List<RoadSplineGenerator.SplineSample> samples = RoadSplineGenerator.generateSpline(
                startPos, startFacing,
                endPos, endFacing,
                splineData
        );

        if (samples == null || samples.isEmpty()) return result;

        float roadWidth = splineData.getRoadWidth();
        float halfWidth = (roadWidth / 2.0f) + 0.6f; // 左右マージン
        float tunnelHeight = 3.8f;                   // 走行トンネル高さ (路面から3.8ブロック)

        Set<BlockPos> tunnelAirPositions = new HashSet<>();

        // 2. スプライン軌道に沿ってトンネル空間のブロック座標を収集
        for (RoadSplineGenerator.SplineSample sample : samples) {
            for (double u = -halfWidth; u <= halfWidth; u += 0.5) {
                for (double v = 0.2; v <= tunnelHeight; v += 0.5) {
                    Vec3 pt = sample.center
                            .add(sample.rightBanked.scale(u))
                            .add(sample.upBanked.scale(v));
                    
                    // 安全ガード: 路面より下側のブロック座標（足場・土台）は決してトンネル空間（空気化）に含めない
                    if (pt.y < sample.center.y - 0.05) continue;

                    BlockPos bpos = BlockPos.containing(pt);
                    tunnelAirPositions.add(bpos);
                }
            }
        }

        // 3. 採掘フェーズ（トンネル空間内のブロックを空気化）
        for (BlockPos pos : tunnelAirPositions) {
            if (isProtectedBlock(level, pos, startPos, endPos, globalProtectedPositions)) continue;

            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;

            // 岩盤や破壊不能ブロックは除外
            if (state.getDestroySpeed(level, pos) < 0) continue;

            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            result.excavatedBlocks++;
        }

        // 4. シーリングフェーズ（外周の液体や落下ブロックを滑らかな石で蓋・防壁化）
        Set<BlockPos> sealedPositions = new HashSet<>();
        for (BlockPos airPos : tunnelAirPositions) {
            for (Direction dir : Direction.values()) {
                BlockPos neighborPos = airPos.relative(dir);

                // トンネル内部は対象外
                if (tunnelAirPositions.contains(neighborPos)) continue;
                if (sealedPositions.contains(neighborPos)) continue;
                if (isProtectedBlock(level, neighborPos, startPos, endPos, globalProtectedPositions)) continue;

                BlockState neighborState = level.getBlockState(neighborPos);

                boolean isFluid = !neighborState.getFluidState().isEmpty() || neighborState.getBlock() instanceof LiquidBlock;
                boolean isFalling = neighborState.getBlock() instanceof FallingBlock;

                if (isFluid || isFalling) {
                    // 水漏れ防止・土砂崩れ防止の頑丈なシーリング（滑らかな石で封鎖）
                    level.setBlock(neighborPos, Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                    sealedPositions.add(neighborPos);
                    result.sealedBlocks++;
                }
            }
        }

        // 5. 始点・終点マーカー直下の土台が万が一くり抜かれたり抜けている場合、確実に土台を自動再補強
        for (BlockPos markerPos : List.of(startPos, endPos)) {
            BlockPos below = markerPos.below();
            BlockState bstate = level.getBlockState(below);
            if (bstate.isAir() || !bstate.isSolid() || !bstate.getFluidState().isEmpty()) {
                level.setBlock(below, Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            }
        }

        return result;
    }

    /**
     * 道路マーカーや記録装置など、破壊してはならない保護ブロックかどうか判定
     */
    private static boolean isProtectedBlock(Level level, BlockPos pos, BlockPos startPos, BlockPos endPos, Set<BlockPos> globalProtectedPositions) {
        if (pos.equals(startPos) || pos.equals(endPos)) return true;
        if (pos.equals(startPos.below()) || pos.equals(endPos.below())) return true; // マーカー直下の土台を保護
        if (globalProtectedPositions != null && globalProtectedPositions.contains(pos)) return true; // 全体保護ブロック（他セグメントの土台など）

        BlockState state = level.getBlockState(pos);
        return state.is(ModBlocks.ROAD_START.get())
                || state.is(ModBlocks.ROAD_END.get())
                || state.is(ModBlocks.COURSE_RECORDER.get())
                || state.is(ModBlocks.START_BLOCK.get())
                || state.is(ModBlocks.RACE_DISPLAY.get());
    }
}
