package com.microdrone.mod.entity.hexapod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.microdrone.mod.MicroDroneMod;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 多脚ロボット：.geo.json モデルから胴体(body)および兵装(weapon_*)の
 * 部位別サイズ・中心オフセットを自動解析・キャッシュする共通ローダー
 *
 * 【専用サーバー安全設計】
 * クライアント専用クラス(Minecraft / ResourceManager)を一切参照せず、
 * 起動時はMOD内蔵の .geo.json をClassLoader経由で読み込み、
 * クライアント側でリソースパックが適用・リロードされた際のみ
 * reloadFromStream() 経由で安全にサイズを更新する。
 */
public class HexapodModelBoundsLoader {

    private static final String BUILTIN_MODEL_PATH = "/assets/microdrone/geo/rc_hexapod.geo.json";
    private static final double MIN_SIZE = 0.08;
    private static final double MAX_SIZE = 3.50;

    /**
     * 1部位分の仮想当たり判定寸法（ローカル座標系: メートル単位）
     */
    public record PartBounds(
            String partName,
            boolean isWeapon,
            double width,
            double height,
            double length,
            Vec3 localCenter
    ) {}

    /**
     * 作業台でのパーツ交換用スロット部位（slot_battery / slot_motor / weapon_*）の3D座標・サイズ
     */
    public record SlotBounds(
            String slotName,
            String displayName,
            double width,
            double height,
            double length,
            Vec3 localCenter
    ) {}

    // フォールバック用デフォルト実寸 (rc_hexapod.geo.json の body 実測値)
    private static final PartBounds FALLBACK_BODY = new PartBounds(
            "body",
            false,
            1.00,
            0.1375,
            1.125,
            new Vec3(0.0, 0.6875, -0.0625)
    );

    private static final List<SlotBounds> FALLBACK_SLOTS = List.of(
            new SlotBounds("slot_battery", "バッテリー (Battery)", 0.30, 0.16, 0.26, new Vec3(0.0, 0.75, -0.4375)),
            new SlotBounds("slot_motor", "モーター (Motor)", 0.26, 0.16, 0.26, new Vec3(0.0, 0.75, 0.0))
    );

    private static volatile List<PartBounds> cachedParts = null;
    private static volatile List<SlotBounds> cachedSlots = null;
    private static final AtomicLong VERSION = new AtomicLong(1L);

    /**
     * 現在のモデル境界バージョンを取得 (リソースパックリロード検知用)
     */
    public static long getVersion() {
        return VERSION.get();
    }

    /**
     * 現在の全有効部位の寸法リストを取得 (未初期化ならMOD内蔵モデルから自動ロード)
     */
    public static List<PartBounds> getParts() {
        if (cachedParts == null) {
            loadBuiltinDefault();
        }
        return cachedParts;
    }

    /**
     * 作業台での交換可能スロット一覧を取得 (slot_battery / slot_motor / weapon_*)
     */
    public static List<SlotBounds> getSlots() {
        if (cachedSlots == null) {
            loadBuiltinDefault();
        }
        return cachedSlots;
    }

    /**
     * MOD内蔵の rc_hexapod.geo.json を ClassLoader から読み込んでキャッシュを初期化
     */
    public static synchronized void loadBuiltinDefault() {
        try (InputStream is = HexapodModelBoundsLoader.class.getResourceAsStream(BUILTIN_MODEL_PATH)) {
            if (is != null) {
                ParsedModel parsed = parseGeoJson(is);
                if (!parsed.parts().isEmpty()) {
                    cachedParts = Collections.unmodifiableList(parsed.parts());
                    cachedSlots = parsed.slots().isEmpty() ? FALLBACK_SLOTS : Collections.unmodifiableList(parsed.slots());
                    VERSION.incrementAndGet();
                    MicroDroneMod.LOGGER.info("[HexapodModelBoundsLoader] Loaded builtin model bounds: {} part(s), {} slot(s)",
                            parsed.parts().size(), cachedSlots.size());
                    return;
                }
            }
        } catch (Exception e) {
            MicroDroneMod.LOGGER.warn("[HexapodModelBoundsLoader] Failed to load builtin geo.json, using fallback: {}", e.getMessage());
        }
        cachedParts = List.of(FALLBACK_BODY);
        cachedSlots = FALLBACK_SLOTS;
        VERSION.incrementAndGet();
    }

    /**
     * リソースパック等から取得した .geo.json ストリームを解析して部位サイズを最新化
     * (失敗時は既存または内蔵デフォルトを維持し、ゲーム・他車種へ一切影響を与えない)
     */
    public static synchronized void reloadFromStream(InputStream stream, String sourceDesc) {
        if (stream == null) {
            loadBuiltinDefault();
            return;
        }
        try {
            ParsedModel parsed = parseGeoJson(stream);
            if (!parsed.parts().isEmpty()) {
                cachedParts = Collections.unmodifiableList(parsed.parts());
                cachedSlots = parsed.slots().isEmpty() ? FALLBACK_SLOTS : Collections.unmodifiableList(parsed.slots());
                VERSION.incrementAndGet();
                for (PartBounds p : parsed.parts()) {
                    MicroDroneMod.LOGGER.info(
                            "[HexapodModelBoundsLoader] Updated '{}' (weapon={}) from {}: size=({}, {}, {}), center=({}, {}, {})",
                            p.partName(), p.isWeapon(), sourceDesc,
                            String.format("%.3f", p.width()), String.format("%.3f", p.height()), String.format("%.3f", p.length()),
                            String.format("%.3f", p.localCenter().x), String.format("%.3f", p.localCenter().y), String.format("%.3f", p.localCenter().z)
                    );
                }
                return;
            }
            MicroDroneMod.LOGGER.warn("[HexapodModelBoundsLoader] No valid body/weapon cubes found in {}, keeping fallback.", sourceDesc);
        } catch (Exception e) {
            MicroDroneMod.LOGGER.error("[HexapodModelBoundsLoader] Failed to parse geo.json from {}, falling back safely: {}", sourceDesc, e.getMessage());
        }
        if (cachedParts == null) {
            loadBuiltinDefault();
        }
    }

    private record ParsedModel(List<PartBounds> parts, List<SlotBounds> slots) {}

    /**
     * Bedrock 1.12.0 .geo.json を解析し、body/weapon_* の外接ボックスと slot_* 交換部位を算出
     */
    private static ParsedModel parseGeoJson(InputStream stream) {
        JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray bones = null;
        if (root.has("minecraft:geometry")) {
            JsonArray geom = root.getAsJsonArray("minecraft:geometry");
            if (!geom.isEmpty() && geom.get(0).getAsJsonObject().has("bones")) {
                bones = geom.get(0).getAsJsonObject().getAsJsonArray("bones");
            }
        } else if (root.has("bones")) {
            bones = root.getAsJsonArray("bones");
        }
        if (bones == null) {
            return new ParsedModel(Collections.emptyList(), Collections.emptyList());
        }

        // 1. ボーンマップ構築
        Map<String, JsonObject> boneMap = new LinkedHashMap<>();
        for (JsonElement elem : bones) {
            if (elem.isJsonObject()) {
                JsonObject b = elem.getAsJsonObject();
                if (b.has("name")) {
                    boneMap.put(b.get("name").getAsString(), b);
                }
            }
        }

        // 2. 各ボーンの累積変換行列を計算 (ボーン回転対応)
        Map<String, Matrix4f> boneMatrices = new HashMap<>();
        for (String name : boneMap.keySet()) {
            computeBoneMatrix(name, boneMap, boneMatrices);
        }

        // 3. 部位ごとに最小/最大座標を集計 (キー: "body" または "weapon_*")
        Map<String, BoundsAccumulator> accumulators = new LinkedHashMap<>();

        for (Map.Entry<String, JsonObject> entry : boneMap.entrySet()) {
            String boneName = entry.getKey();
            JsonObject boneObj = entry.getValue();
            if (!boneObj.has("cubes")) continue;

            // 所属部位を判定 (脚 leg_* は除外、weapon_* は独立部位、その他 body 系は "body" へ集約)
            String partGroup = resolvePartGroup(boneName, boneMap);
            if (partGroup == null) continue;

            boolean isWeapon = partGroup.startsWith("weapon_");
            BoundsAccumulator acc = accumulators.computeIfAbsent(partGroup, k -> new BoundsAccumulator(isWeapon));
            Matrix4f boneMat = boneMatrices.getOrDefault(boneName, new Matrix4f().identity());

            JsonArray cubes = boneObj.getAsJsonArray("cubes");
            for (JsonElement cElem : cubes) {
                if (!cElem.isJsonObject()) continue;
                JsonObject cube = cElem.getAsJsonObject();
                if (!cube.has("origin") || !cube.has("size")) continue;

                JsonArray orig = cube.getAsJsonArray("origin");
                JsonArray size = cube.getAsJsonArray("size");
                if (orig.size() < 3 || size.size() < 3) continue;

                float ox = orig.get(0).getAsFloat();
                float oy = orig.get(1).getAsFloat();
                float oz = orig.get(2).getAsFloat();
                float sx = size.get(0).getAsFloat();
                float sy = size.get(1).getAsFloat();
                float sz = size.get(2).getAsFloat();

                // 胴体(body)集計時は細いアンテナ状の装飾突起キューブを除外し、装甲本体にジャストフィットさせる
                if (!isWeapon && sx <= 2.5f && sz <= 2.5f && sy >= 4.0f) {
                    continue;
                }

                // キューブ個別の回転行列 (存在する場合)
                Matrix4f cubeMat = new Matrix4f(boneMat);
                if (cube.has("rotation")) {
                    JsonArray rot = cube.getAsJsonArray("rotation");
                    if (rot.size() >= 3) {
                        float rx = (float) Math.toRadians(-rot.get(0).getAsFloat());
                        float ry = (float) Math.toRadians(rot.get(1).getAsFloat());
                        float rz = (float) Math.toRadians(-rot.get(2).getAsFloat());
                        if (cube.has("pivot")) {
                            JsonArray piv = cube.getAsJsonArray("pivot");
                            if (piv.size() >= 3) {
                                float px = piv.get(0).getAsFloat();
                                float py = piv.get(1).getAsFloat();
                                float pz = piv.get(2).getAsFloat();
                                cubeMat.translate(px, py, pz).rotateZYX(rz, ry, rx).translate(-px, -py, -pz);
                            }
                        } else {
                            cubeMat.rotateZYX(rz, ry, rx);
                        }
                    }
                }

                // 8頂点を変換して外接ボックスを拡張 (GeckoLib座標系: X反転・Y/Zそのまま・1/16m換算)
                float[] xs = {ox, ox + sx};
                float[] ys = {oy, oy + sy};
                float[] zs = {oz, oz + sz};
                Vector3f v = new Vector3f();
                for (float vx : xs) {
                    for (float vy : ys) {
                        for (float vz : zs) {
                            v.set(vx, vy, vz);
                            cubeMat.transformPosition(v);
                            double lx = -v.x / 16.0;
                            double ly = v.y / 16.0;
                            double lz = v.z / 16.0;
                            acc.include(lx, ly, lz);
                        }
                    }
                }
            }
        }

        // 4. PartBounds リストを構築 (安全範囲クランプ付き)
        List<PartBounds> result = new ArrayList<>();
        for (Map.Entry<String, BoundsAccumulator> entry : accumulators.entrySet()) {
            BoundsAccumulator acc = entry.getValue();
            if (!acc.hasPoints) continue;

            double w = Mth.clamp(acc.maxX - acc.minX, MIN_SIZE, MAX_SIZE);
            double h = Mth.clamp(acc.maxY - acc.minY, MIN_SIZE, MAX_SIZE);
            double l = Mth.clamp(acc.maxZ - acc.minZ, MIN_SIZE, MAX_SIZE);
            double cx = (acc.minX + acc.maxX) * 0.5;
            double cy = (acc.minY + acc.maxY) * 0.5;
            double cz = (acc.minZ + acc.maxZ) * 0.5;

            result.add(new PartBounds(entry.getKey(), acc.isWeapon, w, h, l, new Vec3(cx, cy, cz)));
        }

        // 5. 作業台での交換スロット (slot_battery / slot_motor / weapon_*) を自動抽出
        // キューブがある場合はその外接サイズ、キューブが無い場合はピボット座標を中心にデフォルトサイズを生成
        List<SlotBounds> slots = new ArrayList<>();
        for (Map.Entry<String, JsonObject> entry : boneMap.entrySet()) {
            String bName = entry.getKey();
            String lower = bName.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("slot_") && !lower.startsWith("weapon_")) continue;

            JsonObject boneObj = entry.getValue();
            Matrix4f boneMat = boneMatrices.getOrDefault(bName, new Matrix4f().identity());
            BoundsAccumulator sAcc = new BoundsAccumulator(lower.startsWith("weapon_"));

            if (boneObj.has("cubes")) {
                JsonArray cubes = boneObj.getAsJsonArray("cubes");
                for (JsonElement cElem : cubes) {
                    if (!cElem.isJsonObject()) continue;
                    JsonObject cube = cElem.getAsJsonObject();
                    if (!cube.has("origin") || !cube.has("size")) continue;
                    JsonArray orig = cube.getAsJsonArray("origin");
                    JsonArray size = cube.getAsJsonArray("size");
                    if (orig.size() < 3 || size.size() < 3) continue;
                    float ox = orig.get(0).getAsFloat(), oy = orig.get(1).getAsFloat(), oz = orig.get(2).getAsFloat();
                    float sx = size.get(0).getAsFloat(), sy = size.get(1).getAsFloat(), sz = size.get(2).getAsFloat();
                    float[] xs = {ox, ox + sx};
                    float[] ys = {oy, oy + sy};
                    float[] zs = {oz, oz + sz};
                    Vector3f v = new Vector3f();
                    for (float vx : xs) {
                        for (float vy : ys) {
                            for (float vz : zs) {
                                v.set(vx, vy, vz);
                                boneMat.transformPosition(v);
                                sAcc.include(-v.x / 16.0, v.y / 16.0, v.z / 16.0);
                            }
                        }
                    }
                }
            }

            double sw, sh, sl, scx, scy, scz;
            if (sAcc.hasPoints) {
                sw = Math.max(0.18, sAcc.maxX - sAcc.minX);
                sh = Math.max(0.14, sAcc.maxY - sAcc.minY);
                sl = Math.max(0.18, sAcc.maxZ - sAcc.minZ);
                scx = (sAcc.minX + sAcc.maxX) * 0.5;
                scy = (sAcc.minY + sAcc.maxY) * 0.5;
                scz = (sAcc.minZ + sAcc.maxZ) * 0.5;
            } else if (boneObj.has("pivot")) {
                JsonArray piv = boneObj.getAsJsonArray("pivot");
                Vector3f pv = new Vector3f(
                        piv.size() > 0 ? piv.get(0).getAsFloat() : 0.0f,
                        piv.size() > 1 ? piv.get(1).getAsFloat() : 12.0f,
                        piv.size() > 2 ? piv.get(2).getAsFloat() : 0.0f
                );
                boneMat.transformPosition(pv);
                scx = -pv.x / 16.0;
                scy = pv.y / 16.0;
                scz = pv.z / 16.0;
                if ("slot_battery".equals(lower)) {
                    sw = 0.30; sh = 0.16; sl = 0.26;
                } else if ("slot_motor".equals(lower)) {
                    sw = 0.26; sh = 0.16; sl = 0.26;
                } else {
                    sw = 0.22; sh = 0.16; sl = 0.22;
                }
            } else {
                continue;
            }

            String label = switch (lower) {
                case "slot_battery" -> "バッテリー (Battery)";
                case "slot_motor" -> "モーター (Motor)";
                case "weapon_top" -> "上面武装マウント (Weapon Top)";
                default -> bName;
            };
            slots.add(new SlotBounds(lower, label, sw, sh, sl, new Vec3(scx, scy, scz)));
        }

        return new ParsedModel(result, slots);
    }

    /**
     * ボーンの所属部位を階層を遡って判定する
     * - 自身または親が leg_* ➜ 除外 (null)
     * - 自身または親が weapon_* ➜ 最も近い weapon_* ボーン名（独立兵装部位）
     * - 自身または親が body ➜ "body"（胴体メイン部位）
     */
    private static String resolvePartGroup(String boneName, Map<String, JsonObject> boneMap) {
        String current = boneName;
        int guard = 0;
        String weaponGroup = null;
        boolean underBody = false;

        while (current != null && guard++ < 16) {
            String lower = current.toLowerCase(Locale.ROOT);
            if (lower.startsWith("leg_")) {
                return null; // 脚ボーン配下は常に除外
            }
            if (weaponGroup == null && lower.startsWith("weapon_")) {
                weaponGroup = lower;
            }
            if ("body".equals(lower)) {
                underBody = true;
            }
            JsonObject obj = boneMap.get(current);
            if (obj == null || !obj.has("parent")) {
                break;
            }
            String parent = obj.get("parent").getAsString();
            if (parent.equals(current)) break;
            current = parent;
        }

        if (weaponGroup != null) {
            return weaponGroup;
        }
        return underBody ? "body" : null;
    }

    private static Matrix4f computeBoneMatrix(String name, Map<String, JsonObject> boneMap, Map<String, Matrix4f> cache) {
        if (cache.containsKey(name)) return cache.get(name);
        JsonObject bone = boneMap.get(name);
        if (bone == null) {
            Matrix4f id = new Matrix4f().identity();
            cache.put(name, id);
            return id;
        }

        Matrix4f parentMat = new Matrix4f().identity();
        if (bone.has("parent")) {
            String parentName = bone.get("parent").getAsString();
            if (!parentName.equals(name)) {
                parentMat = new Matrix4f(computeBoneMatrix(parentName, boneMap, cache));
            }
        }

        Matrix4f boneMat = new Matrix4f(parentMat);
        if (bone.has("rotation")) {
            JsonArray rot = bone.getAsJsonArray("rotation");
            if (rot.size() >= 3) {
                float rx = (float) Math.toRadians(-rot.get(0).getAsFloat());
                float ry = (float) Math.toRadians(rot.get(1).getAsFloat());
                float rz = (float) Math.toRadians(-rot.get(2).getAsFloat());
                if (bone.has("pivot")) {
                    JsonArray piv = bone.getAsJsonArray("pivot");
                    if (piv.size() >= 3) {
                        float px = piv.get(0).getAsFloat();
                        float py = piv.get(1).getAsFloat();
                        float pz = piv.get(2).getAsFloat();
                        boneMat.translate(px, py, pz).rotateZYX(rz, ry, rx).translate(-px, -py, -pz);
                    }
                } else {
                    boneMat.rotateZYX(rz, ry, rx);
                }
            }
        }

        cache.put(name, boneMat);
        return boneMat;
    }

    private static final class BoundsAccumulator {
        final boolean isWeapon;
        boolean hasPoints = false;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

        BoundsAccumulator(boolean isWeapon) {
            this.isWeapon = isWeapon;
        }

        void include(double x, double y, double z) {
            hasPoints = true;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
    }
}
