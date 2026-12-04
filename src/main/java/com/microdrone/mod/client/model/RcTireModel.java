package com.microdrone.mod.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.microdrone.mod.MicroDroneMod;
import com.microdrone.mod.item.RcTireItem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import software.bernie.geckolib.model.GeoModel;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * RCカー用タイヤアイテムの GeckoLib 3Dモデル解決・サイズ解析クラス。
 * assets/microdrone/geo/rc_tire_<type>.geo.json および
 * assets/microdrone/textures/entity/rc_tire_<type>.png を自動検出し、
 * 車種ごとのホイール外径・幅へ自動フィットさせるためのモデル寸法もキャッシュする。
 */
public class RcTireModel extends GeoModel<RcTireItem> {

    /**
     * タイヤモデルの寸法と中心オフセット (ブロック単位)
     * 作成モデル仕様: 幅(車軸方向)=Z軸, 円の直径=X×Y平面, 表側(スポーク)=+Z, 内側(ブレーキパッド)=-Z
     */
    public record TireModelBounds(float widthZ, float diameterXY, float centerX, float centerY, float centerZ) {}

    private static final ResourceLocation FALLBACK_MODEL =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/drone_battery.geo.json");
    private static final ResourceLocation FALLBACK_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/drone_battery.png");
    private static final ResourceLocation ANIMATION_RESOURCE =
            ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "animations/empty.animation.json");

    private static final Map<String, Boolean> HAS_CUSTOM_GEO = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> HAS_CUSTOM_TEX = new ConcurrentHashMap<>();
    private static final Map<String, TireModelBounds> BOUNDS_CACHE = new ConcurrentHashMap<>();

    public static void clearCache() {
        HAS_CUSTOM_GEO.clear();
        HAS_CUSTOM_TEX.clear();
        BOUNDS_CACHE.clear();
    }

    public static boolean hasTireGeoModel(RcTireItem.TireType type) {
        return hasTireGeoModelByPath("rc_tire_" + type.getId());
    }

    public static boolean hasTireGeoModel(RcTireItem item) {
        return hasTireGeoModelByPath(BuiltInRegistries.ITEM.getKey(item).getPath());
    }

    private static boolean hasTireGeoModelByPath(String path) {
        return HAS_CUSTOM_GEO.computeIfAbsent(path, p -> {
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/" + p + ".geo.json");
            return Minecraft.getInstance().getResourceManager().getResource(loc).isPresent();
        });
    }

    private static boolean hasTireTexture(String path) {
        return HAS_CUSTOM_TEX.computeIfAbsent(path, p -> {
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/" + p + ".png");
            return Minecraft.getInstance().getResourceManager().getResource(loc).isPresent();
        });
    }

    /**
     * タイヤ .geo.json の実寸（ブロック単位: widthZ=幅, diameterXY=外径, center=中心オフセット）を解析・キャッシュ
     */
    public static TireModelBounds getTireBounds(RcTireItem.TireType type) {
        String path = "rc_tire_" + type.getId();
        return BOUNDS_CACHE.computeIfAbsent(path, p -> {
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/" + p + ".geo.json");
            Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(loc);
            if (res.isEmpty()) {
                return new TireModelBounds(1.0F, 2.0F, 0.0F, 0.0F, 0.0F);
            }
            try (var is = res.get().open();
                 var reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                JsonArray geomArr = root.getAsJsonArray("minecraft:geometry");
                if (geomArr == null || geomArr.isEmpty()) return new TireModelBounds(1.0F, 2.0F, 0.0F, 0.0F, 0.0F);
                JsonArray bones = geomArr.get(0).getAsJsonObject().getAsJsonArray("bones");
                if (bones == null) return new TireModelBounds(1.0F, 2.0F, 0.0F, 0.0F, 0.0F);

                double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
                double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
                double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
                boolean found = false;

                for (JsonElement be : bones) {
                    JsonObject bObj = be.getAsJsonObject();
                    if (!bObj.has("cubes")) continue;
                    for (JsonElement ce : bObj.getAsJsonArray("cubes")) {
                        JsonObject c = ce.getAsJsonObject();
                        if (!c.has("origin") || !c.has("size")) continue;
                        JsonArray o = c.getAsJsonArray("origin");
                        JsonArray s = c.getAsJsonArray("size");
                        double ox = o.get(0).getAsDouble(), oy = o.get(1).getAsDouble(), oz = o.get(2).getAsDouble();
                        double sx = s.get(0).getAsDouble(), sy = s.get(1).getAsDouble(), sz = s.get(2).getAsDouble();
                        minX = Math.min(minX, ox); maxX = Math.max(maxX, ox + sx);
                        minY = Math.min(minY, oy); maxY = Math.max(maxY, oy + sy);
                        minZ = Math.min(minZ, oz); maxZ = Math.max(maxZ, oz + sz);
                        found = true;
                    }
                }
                if (found) {
                    float dx = (float) Math.max(0.1, (maxX - minX) / 16.0);
                    float dy = (float) Math.max(0.1, (maxY - minY) / 16.0);
                    float dz = (float) Math.max(0.1, (maxZ - minZ) / 16.0);
                    // GeckoLib読み込み時はX軸反転されるため、中心Xは符号反転
                    float cx = (float) (-((minX + maxX) * 0.5) / 16.0);
                    float cy = (float) (((minY + maxY) * 0.5) / 16.0);
                    float cz = (float) (((minZ + maxZ) * 0.5) / 16.0);
                    return new TireModelBounds(dz, Math.max(dx, dy), cx, cy, cz);
                }
            } catch (Exception ignored) {
            }
            return new TireModelBounds(1.0F, 2.0F, 0.0F, 0.0F, 0.0F);
        });
    }

    @Override
    public ResourceLocation getModelResource(RcTireItem animatable) {
        String path = BuiltInRegistries.ITEM.getKey(animatable).getPath();
        if (hasTireGeoModelByPath(path)) {
            return ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "geo/" + path + ".geo.json");
        }
        return FALLBACK_MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(RcTireItem animatable) {
        String path = BuiltInRegistries.ITEM.getKey(animatable).getPath();
        if (hasTireTexture(path)) {
            return ResourceLocation.fromNamespaceAndPath(MicroDroneMod.MODID, "textures/entity/" + path + ".png");
        }
        return FALLBACK_TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(RcTireItem animatable) {
        return ANIMATION_RESOURCE;
    }
}
