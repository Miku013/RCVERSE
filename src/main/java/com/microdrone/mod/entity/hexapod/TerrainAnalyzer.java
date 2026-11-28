package com.microdrone.mod.entity.hexapod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 多脚戦車・適応型歩行システム 地形認識エンジン (TerrainAnalyzer)
 * 下方向・前方向・斜め方向のレイキャストおよびVoxelShape解析により、
 * 地面高さ、傾斜、段差、障害物を高精度に判定
 */
public class TerrainAnalyzer {

    // 探索パラメータ
    private static final double DEFAULT_DOWN_DIST = 2.5;   // 下方向探索距離
    private static final double DEFAULT_UP_OFFSET = 0.8;    // スキャン開始高さ (足先基準の上方オフセット)
    private static final double FORWARD_CHECK_DIST = 0.6;   // 前方向障害物探索距離
    private static final double SLOPE_SAMPLE_RADIUS = 0.20; // 傾斜計測用の周辺サンプリング半径

    /**
     * 指定されたワールド座標の下方向地面をスキャンし、傾斜・衝突形状を含む詳細な地形情報を取得
     *
     * @param level ワールド
     * @param entity 対象エンティティ (自身を除外)
     * @param targetPos 調査対象位置 (足先の現在位置または予定位置)
     * @param moveDir 車体の移動進行方向ベクトル (前方向障害物検知用, nullまたはゼロ可)
     * @return 地形解析結果
     */
    public static TerrainResult analyzeFootTerrain(Level level, Entity entity, Vec3 targetPos, Vec3 moveDir) {
        if (level == null || targetPos == null) {
            return TerrainResult.NONE;
        }

        double startX = targetPos.x;
        double startY = targetPos.y + DEFAULT_UP_OFFSET;
        double startZ = targetPos.z;

        // 1. 下方向メインレイキャスト (VoxelShapeを考慮した正確な衝突判定)
        Vec3 from = new Vec3(startX, startY, startZ);
        Vec3 to = new Vec3(startX, startY - DEFAULT_DOWN_DIST, startZ);

        ClipContext context = new ClipContext(
                from,
                to,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                entity
        );

        BlockHitResult hit = level.clip(context);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return TerrainResult.NONE; // 穴または虚空
        }

        Vec3 hitPos = hit.getLocation();
        BlockPos bPos = hit.getBlockPos();
        Direction hitFace = hit.getDirection();
        BlockState state = level.getBlockState(bPos);
        VoxelShape collisionShape = state.getCollisionShape(level, bPos);

        // 2. 傾斜・法線ベクトルの計測 (周囲4方向の高さをサンプリング)
        Vec3 normal = calculateSurfaceNormal(level, entity, hitPos);
        // 上向き(0, 1, 0)との内積から傾斜角(度)を算出
        double cosAngle = Math.min(1.0, Math.max(-1.0, normal.y));
        double slopeAngleDeg = Math.toDegrees(Math.acos(cosAngle));

        // 3. 前方向障害物・段差の検知
        boolean hasObstacle = false;
        double stepHeight = 0.0;
        Vec3 obstacleHitPos = null;

        if (moveDir != null && moveDir.lengthSqr() > 1e-4) {
            Vec3 dirNorm = moveDir.normalize();
            ObstacleScanResult obs = scanObstacleAhead(level, entity, hitPos, dirNorm);
            if (obs.hasObstacle()) {
                hasObstacle = true;
                stepHeight = obs.height();
                obstacleHitPos = obs.hitPos();
            }
        }

        // 4. 歩行可能性の判定 (急傾斜や気体・危険ブロックでないか)
        boolean isWalkable = hitFace == Direction.UP && slopeAngleDeg < 55.0 && !state.isAir();

        return new TerrainResult(
                isWalkable,
                hitPos,
                hitFace,
                normal,
                slopeAngleDeg,
                bPos,
                state,
                collisionShape,
                hasObstacle,
                stepHeight,
                obstacleHitPos
        );
    }

    /**
     * 周辺4点をサンプリングして接地面の法線ベクトル（傾斜）を算出
     */
    private static Vec3 calculateSurfaceNormal(Level level, Entity entity, Vec3 centerPos) {
        double r = SLOPE_SAMPLE_RADIUS;
        double yN = sampleHeight(level, entity, centerPos.x, centerPos.y + 0.5, centerPos.z - r);
        double yS = sampleHeight(level, entity, centerPos.x, centerPos.y + 0.5, centerPos.z + r);
        double yW = sampleHeight(level, entity, centerPos.x - r, centerPos.y + 0.5, centerPos.z);
        double yE = sampleHeight(level, entity, centerPos.x + r, centerPos.y + 0.5, centerPos.z);

        // 差分ベクトルから外積を求めて法線を生成
        double dz = (yS - yN) / (2.0 * r);
        double dx = (yE - yW) / (2.0 * r);

        Vec3 normal = new Vec3(-dx, 1.0, -dz).normalize();
        return normal;
    }

    /**
     * 単一点の地面高さをサンプリング
     */
    private static double sampleHeight(Level level, Entity entity, double x, double startY, double z) {
        ClipContext ctx = new ClipContext(
                new Vec3(x, startY, z),
                new Vec3(x, startY - 1.5, z),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                entity
        );
        BlockHitResult hit = level.clip(ctx);
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getLocation().y;
        }
        return startY - 1.5;
    }

    /**
     * 進行方向の障害物・段差スキャン
     */
    public static ObstacleScanResult scanObstacleAhead(Level level, Entity entity, Vec3 footHitPos, Vec3 moveDirNorm) {
        // 接地面から少し浮かせた位置から進行方向へ水平レイキャスト
        Vec3 fStart = footHitPos.add(0, 0.15, 0);
        Vec3 fEnd = fStart.add(moveDirNorm.scale(FORWARD_CHECK_DIST));

        ClipContext fCtx = new ClipContext(
                fStart,
                fEnd,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                entity
        );
        BlockHitResult fHit = level.clip(fCtx);

        if (fHit.getType() == HitResult.Type.BLOCK) {
            // 障害物/壁にヒット ➜ 上方向から上面の高さを探査して段差高さを特定
            Vec3 obsPos = fHit.getLocation();
            Vec3 scanTop = obsPos.add(0, 1.5, 0);
            Vec3 scanBottom = obsPos.add(0, 0.05, 0);

            ClipContext topCtx = new ClipContext(
                    scanTop,
                    scanBottom,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    entity
            );
            BlockHitResult topHit = level.clip(topCtx);
            if (topHit.getType() == HitResult.Type.BLOCK) {
                double topY = topHit.getLocation().y;
                double stepDiff = topY - footHitPos.y;
                return new ObstacleScanResult(true, stepDiff, topHit.getLocation());
            }
            return new ObstacleScanResult(true, 1.0, fHit.getLocation());
        }

        return new ObstacleScanResult(false, 0.0, null);
    }

    /**
     * 障害物検知結果レコード
     */
    public record ObstacleScanResult(boolean hasObstacle, double height, Vec3 hitPos) {}
}
