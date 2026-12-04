package com.microdrone.mod.network;

import com.microdrone.mod.entity.DroneEntity;
import com.microdrone.mod.entity.RcCarEntity;
import com.microdrone.mod.entity.RcBoatEntity;
import com.microdrone.mod.entity.RcPlaneEntity;
import com.microdrone.mod.entity.RcSubmarineEntity;
import com.microdrone.mod.entity.RcTankEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public class ServerPayloadHandler {

    /**
     * サーバー側ブロック操作パケットの共通検証（チャンクロード確認＋プレイヤー距離制限）
     */
    private static boolean isBlockInteractable(ServerPlayer player, BlockPos pos, double maxDistSqr) {
        if (pos == null || !player.level().isLoaded(pos)) {
            return false;
        }
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= maxDistSqr;
    }

    public static void handleDroneControl(DroneControlPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (payload.stop()) {
                    // フェイルセーフ: 機体が破壊・消失等で既に存在しない場合でも、マネージャー上の操縦状態を確実に解除
                    com.microdrone.mod.entity.RcControllable active = com.microdrone.mod.entity.RcVehicleManager.getByPilot(player.getUUID());
                    if (active != null) {
                        active.stopPiloting(player);
                        return;
                    }
                }

                Entity entity = player.level().getEntity(payload.droneId());
                if (entity instanceof DroneEntity drone) {
                    if (drone.isPilotedBy(player)) {
                        if (payload.stop()) {
                            drone.stopPiloting(player);
                        } else {
                            drone.applyControlInput(
                                    payload.forward(),
                                    payload.strafe(),
                                    payload.vertical(),
                                    payload.yaw(),
                                    payload.pitch()
                            );
                        }
                    }
                } else if (entity instanceof RcCarEntity car) {
                    if (car.isPilotedBy(player)) {
                        if (payload.stop()) {
                            car.stopPiloting(player);
                        } else {
                            car.inputForward = payload.forward();
                            car.inputSteer = payload.strafe();
                            car.inputHandbrake = (payload.vertical() > 0.5f); // スペースキーでハンドブレーキ
                            // クライアントの正確な機首向き (Yaw) を完全同期！(進行方向のズレを根絶)
                            car.setYRot(payload.yaw());
                            car.yRotO = payload.yaw();

                            // クライアント主導の位置・速度同期 (ステップ2: サーバー追従)
                            if (payload.hasClientPos()) {
                                car.applyClientPositionSync(
                                        payload.clientX(),
                                        payload.clientY(),
                                        payload.clientZ(),
                                        payload.clientSpeed(),
                                        payload.yaw()
                                );
                            }
                        }
                    }
                } else if (entity instanceof RcTankEntity tank) {
                    if (tank.isPilotedBy(player)) {
                        if (payload.stop()) {
                            tank.stopPiloting(player);
                        } else {
                            tank.inputForward = payload.forward();
                            tank.inputSteer = payload.strafe();
                            tank.inputFire = (payload.vertical() > 0.5f); // スペースキーで主砲発射！

                            // プレイヤーの視線から砲塔の相対旋回角・砲身仰俯角を算出
                            float relativeYaw = Mth.wrapDegrees(payload.yaw() - tank.getYRot());
                            tank.targetTurretYaw = relativeYaw;
                            tank.targetCannonPitch = payload.pitch();
                        }
                    }
                } else if (entity instanceof RcPlaneEntity plane) {
                    if (plane.isPilotedBy(player)) {
                        if (payload.stop()) {
                            plane.stopPiloting(player);
                        } else {
                            // 航空機操縦入力:
                            // W: ピッチダウン(正), S: ピッチアップ/上昇(負)
                            plane.inputElevator = -payload.forward();
                            // A: 左ロール(負), D: 右ロール(正) (クライアントと符号整合)
                            plane.inputAileron = -payload.strafe();
                            // Space: スロットル増(+1.0), Shift: スロットル減(-1.0)
                            plane.inputThrottleDelta = payload.vertical();
                            // ラダー / ヨー旋回
                            plane.inputRudder = payload.yaw();
                        }
                    }
                } else if (entity instanceof RcBoatEntity boat) {
                    if (boat.isPilotedBy(player)) {
                        if (payload.stop()) {
                            boat.stopPiloting(player);
                        } else {
                            boat.inputForward = payload.forward();
                            boat.inputSteer = payload.strafe();
                        }
                    }
                } else if (entity instanceof RcSubmarineEntity submarine) {
                    if (submarine.isPilotedBy(player)) {
                        if (payload.stop()) {
                            submarine.stopPiloting(player);
                        } else {
                            submarine.inputForward = payload.forward();
                            submarine.inputSteer = payload.strafe();
                            submarine.inputVertical = payload.vertical();
                        }
                    }
                } else if (entity instanceof com.microdrone.mod.entity.hexapod.RcHexapodEntity hexapod) {
                    if (hexapod.isPilotedBy(player)) {
                        if (payload.stop()) {
                            hexapod.stopPiloting(player);
                        } else {
                            hexapod.inputForward = payload.forward();
                            hexapod.inputSteer = payload.strafe();
                            hexapod.inputJump = payload.vertical() > 0.5f;
                        }
                    }
                }

                // 撮影用ブロードキャスト同時操作（Cinematic Multi-Vehicle Control）
                if (com.microdrone.mod.cinematic.CinematicRecordingManager.isEnabled()) {
                    com.microdrone.mod.cinematic.CinematicRecordingManager.broadcastControlInput(player, entity, payload);
                }
            }
        });
    }

    public static void handlePlaneModeToggle(PlaneModeTogglePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                Entity entity = player.level().getEntity(payload.planeId());
                if (entity instanceof RcPlaneEntity plane && plane.isPilotedBy(player)) {
                    plane.setFlightMode(payload.mode());
                }
            }
        });
    }

    public static void handleRcCarTuning(RcCarTuningPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                Entity entity = player.level().getEntity(payload.carEntityId());
                if (entity instanceof RcCarEntity car) {
                    // マルチプレイ保護: 操縦者本人、または非操縦時の近距離（16ブロック以内）のみチューニング許可
                    boolean canTune = car.isPilotedBy(player) || (!car.isPiloted() && player.distanceToSqr(car) <= 256.0);
                    if (!canTune) return;

                    car.setCustomWeight(payload.weightKg());
                    car.setDrivingMode(payload.realMode());
                    car.setCounterMaxAngle(payload.counterMaxAngleDeg());
                    car.setDriftStartAngle(payload.driftStartAngleDeg());
                }
            }
        });
    }

    public static void handleRoadConfig(RoadConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (!isBlockInteractable(player, payload.startPos(), 256.0)) return;
                if (player.level().getBlockEntity(payload.startPos()) instanceof com.microdrone.mod.block.road.RoadStartBlockEntity startBe) {
                    var data = startBe.getSplineData();
                    data.setRoadMode(com.microdrone.mod.block.road.RoadSplineData.RoadMode.fromId(payload.roadMode()));
                    data.setSurfaceType(com.microdrone.mod.block.road.RoadSplineData.RoadSurfaceType.fromId(payload.surfaceType()));
                    data.setRoadWidth(payload.roadWidth());
                    data.setMaxBankAngle(payload.maxBankAngle());
                    data.setTurnDirection(payload.turnDirection());
                    data.setControlPointDistance(payload.controlPointDistance());
                    data.setSegments(payload.segments());
                    data.setArcFitMode(payload.arcFitMode());
                    data.setLoopHeight(payload.loopHeight());
                    data.setLoopBoostMultiplier(payload.loopBoostMultiplier());
                    data.setPreview(payload.isPreview());
                    data.setGenerated(payload.isGenerated());

                    if (payload.action() == 1) { // 終点再探索
                        startBe.autoFindNearestEndBlock(32);
                    } else if (payload.action() == 2) { // 確定生成
                        data.setGenerated(true);
                        data.setPreview(false);
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.microdrone.road_generated"), true);
                    } else if (payload.action() == 3) { // 道路削除
                        data.setGenerated(false);
                        data.setPreview(true);
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.microdrone.road_deleted"), true);
                    }

                    startBe.setChanged();
                    com.microdrone.mod.block.road.RoadSplineManager.registerRoad(player.level(), startBe);
                    player.level().sendBlockUpdated(payload.startPos(), startBe.getBlockState(), startBe.getBlockState(), 3);
                }
            }
        });
    }

    public static void handleCarHeadlightToggle(CarHeadlightTogglePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                Entity entity = player.level().getEntity(payload.carId());
                if (entity instanceof RcCarEntity car && car.isPilotedBy(player)) {
                    car.toggleHeadlight();
                }
            }
        });
    }

    public static void handleUpdateDecals(UpdateDecalsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (!isBlockInteractable(player, payload.tablePos(), 100.0)) return;
                var be = player.level().getBlockEntity(payload.tablePos());
                if (be instanceof com.microdrone.mod.block.entity.DecalTableBlockEntity table) {
                    if (!table.getStoredCar().isEmpty()) {
                        ItemStack carStack = table.getStoredCar();

                        String variantToPreserve = null;
                        if (carStack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)) {
                            String customName = carStack.getHoverName().getString().trim();
                            net.minecraft.world.item.Item item = carStack.getItem();
                            if (item instanceof com.microdrone.mod.item.RcCarItem) {
                                var cfg = com.microdrone.mod.config.car.CarConfigManager.getConfig(customName);
                                if (cfg != null && !"default".equalsIgnoreCase(cfg.id)) variantToPreserve = cfg.id;
                            } else if (item instanceof com.microdrone.mod.item.RcPlaneItem) {
                                var cfg = com.microdrone.mod.config.plane.PlaneConfigManager.getConfig(customName);
                                if (cfg != null && !"default".equalsIgnoreCase(cfg.id)) variantToPreserve = cfg.id;
                            } else if (item instanceof com.microdrone.mod.item.RcBoatItem) {
                                var cfg = com.microdrone.mod.config.boat.BoatConfigManager.getConfig(customName);
                                if (cfg != null && !"default".equalsIgnoreCase(cfg.id)) variantToPreserve = cfg.id;
                            } else if (item instanceof com.microdrone.mod.item.RcSubmarineItem) {
                                var cfg = com.microdrone.mod.config.submarine.SubmarineConfigManager.getConfig(customName);
                                if (cfg != null && !"default".equalsIgnoreCase(cfg.id)) variantToPreserve = cfg.id;
                            } else if (item instanceof com.microdrone.mod.item.RcTankItem) {
                                var cfg = com.microdrone.mod.config.tank.TankConfigManager.getConfig(customName);
                                if (cfg != null && !"default".equalsIgnoreCase(cfg.id)) variantToPreserve = cfg.id;
                            } else if (item instanceof com.microdrone.mod.item.DroneSpawnItem) {
                                var cfg = com.microdrone.mod.config.drone.DroneConfigManager.getConfig(customName);
                                if (cfg != null && !"default".equalsIgnoreCase(cfg.id)) variantToPreserve = cfg.id;
                            }
                        }
                        final String finalVariant = variantToPreserve;

                        net.minecraft.world.item.component.CustomData.update(
                                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                                carStack,
                                tag -> {
                                    tag.put("Decals", payload.decalsTag());
                                    if (finalVariant != null && !tag.contains("Variant")) {
                                        tag.putString("Variant", finalVariant);
                                    }
                                });
                        table.setStoredCar(carStack);
                        table.setChanged();
                        player.level().sendBlockUpdated(payload.tablePos(), table.getBlockState(), table.getBlockState(), 3);

                        if (payload.takeOut()) {
                            // 適用して手元に回収
                            table.setStoredCar(ItemStack.EMPTY);
                            table.setChanged();
                            player.level().sendBlockUpdated(payload.tablePos(), table.getBlockState(), table.getBlockState(), 3);
                            player.level().playSound(null, payload.tablePos(), net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.BLOCKS, 0.8F, 1.0F);
                            if (!player.getInventory().add(carStack)) {
                                player.drop(carStack, false);
                            }
                            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.microdrone.decals_saved_and_taken"), true);
                        } else {
                            // 適用して作業台に残す
                            player.level().playSound(null, payload.tablePos(), net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN, net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 1.2F);
                            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.microdrone.decals_saved"), true);
                        }
                    }
                }
            }
        });
    }

    public static void handleCancelDecal(CancelDecalPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (!isBlockInteractable(player, payload.tablePos(), 100.0)) return;
                var be = player.level().getBlockEntity(payload.tablePos());
                if (be instanceof com.microdrone.mod.block.entity.DecalTableBlockEntity table) {
                    if (payload.returnToPlayer() && !table.getStoredCar().isEmpty()) {
                        ItemStack car = table.getStoredCar();
                        table.setStoredCar(ItemStack.EMPTY);
                        table.setChanged();
                        player.level().sendBlockUpdated(payload.tablePos(), table.getBlockState(), table.getBlockState(), 3);
                        player.level().playSound(null, payload.tablePos(), net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.BLOCKS, 0.8F, 1.0F);
                        if (!player.getInventory().add(car)) {
                            player.drop(car, false);
                        }
                    }
                }
            }
        });
    }

    public static void handleUpdatePitTires(UpdatePitTiresPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (!isBlockInteractable(player, payload.stationPos(), 100.0)) return;
                var be = player.level().getBlockEntity(payload.stationPos());
                if (be instanceof com.microdrone.mod.block.entity.RcPitStationBlockEntity station) {
                    ItemStack vehicleStack = station.getStoredVehicle();
                    if (!vehicleStack.isEmpty()) {
                        net.minecraft.world.item.component.CustomData.update(
                                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                                vehicleStack,
                                tag -> {
                                    tag.putString("FrontTire", payload.frontTireId());
                                    tag.putString("RearTire", payload.rearTireId());
                                }
                        );
                        station.setStoredVehicle(vehicleStack);
                        station.setChanged();
                        player.level().sendBlockUpdated(payload.stationPos(), station.getBlockState(), station.getBlockState(), 3);

                        if (payload.takeOut()) {
                            // セッティングを適用して手元に回収
                            station.setStoredVehicle(ItemStack.EMPTY);
                            station.setChanged();
                            player.level().sendBlockUpdated(payload.stationPos(), station.getBlockState(), station.getBlockState(), 3);
                            player.level().playSound(null, payload.stationPos(), net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.BLOCKS, 0.8F, 1.0F);
                            if (!player.getInventory().add(vehicleStack)) {
                                player.drop(vehicleStack, false);
                            }
                            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.microdrone.pit_station.saved_and_taken"), true);
                        } else {
                            // セッティングを作業台上の車両に保存
                            player.level().playSound(null, payload.stationPos(), net.minecraft.sounds.SoundEvents.ANVIL_USE, net.minecraft.sounds.SoundSource.BLOCKS, 0.6F, 1.3F);
                            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.microdrone.pit_station.saved"), true);
                        }
                    }
                }
            }
        });
    }

    public static void handleCourseRecorder(CourseRecorderPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (!isBlockInteractable(player, payload.pos(), 100.0)) return;
                var be = player.level().getBlockEntity(payload.pos());
                if (be instanceof com.microdrone.mod.block.road.CourseRecorderBlockEntity recorder) {
                    recorder.setCourseName(payload.courseName());
                    recorder.setScanRadius(payload.scanRadius());
                    recorder.setChanged();

                    if (payload.action() == 1) {
                        // スキャン＆設計図保存
                        recorder.scanAndRecordCourse(player);
                    } else if (payload.action() == 2) {
                        // コース召喚（GUIで設定されたトンネル自動採掘＆防壁フラグ、および回転ステップを渡す）
                        recorder.spawnCourse(player, payload.autoExcavate(), payload.rotationSteps());
                    }
                }
            }
        });
    }

    /**
     * 多脚ロボット3D分解整備ピット作業台のパーツ換装・取り外し・機体取り出し処理 (サーバー権威)
     */
    public static void handleUpdateHexapodPitParts(UpdateHexapodPitPartsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!isBlockInteractable(player, payload.blockPos(), 64.0)) return;
            var level = player.level();
            var be = level.getBlockEntity(payload.blockPos());
            if (!(be instanceof com.microdrone.mod.block.entity.RcPitStationBlockEntity station)) return;

            net.minecraft.world.item.ItemStack vehicle = station.getStoredVehicle();
            if (vehicle.isEmpty() || !(vehicle.getItem() instanceof com.microdrone.mod.item.RcHexapodItem)) return;

            String slot = payload.slotName();
            if ("take_out".equals(slot)) {
                station.setStoredVehicle(net.minecraft.world.item.ItemStack.EMPTY);
                if (!player.getInventory().add(vehicle)) {
                    player.drop(vehicle, false);
                }
                level.playSound(null, payload.blockPos(), net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.1f);
                return;
            }

            boolean isBattery = "slot_battery".equals(slot);
            boolean isMotor = "slot_motor".equals(slot);
            if (!isBattery && !isMotor) return;

            String nbtKey = isBattery ? "InstalledBattery" : "InstalledMotor";
            net.minecraft.core.HolderLookup.Provider registries = level.registryAccess();

            net.minecraft.world.item.component.CustomData customData = vehicle.getOrDefault(
                    net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                    net.minecraft.world.item.component.CustomData.EMPTY);
            net.minecraft.nbt.CompoundTag tag = customData.copyTag();

            net.minecraft.world.item.ItemStack oldPart = tag.contains(nbtKey)
                    ? net.minecraft.world.item.ItemStack.parseOptional(registries, tag.getCompound(nbtKey))
                    : net.minecraft.world.item.ItemStack.EMPTY;

            int invIdx = payload.playerInvSlot();
            if (invIdx >= 0 && invIdx < player.getInventory().getContainerSize()) {
                net.minecraft.world.item.ItemStack candidate = player.getInventory().getItem(invIdx);
                boolean valid = (isBattery && candidate.getItem() instanceof com.microdrone.mod.item.DroneBatteryItem)
                        || (isMotor && candidate.getItem() instanceof com.microdrone.mod.item.DroneMotorItem);
                if (!valid) return;

                net.minecraft.world.item.ItemStack toInstall = candidate.split(1);
                tag.put(nbtKey, toInstall.save(registries));
                if (!oldPart.isEmpty()) {
                    if (!player.getInventory().add(oldPart)) {
                        player.drop(oldPart, false);
                    }
                }
                level.playSound(null, payload.blockPos(), net.minecraft.sounds.SoundEvents.ANVIL_USE, net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, 1.6f);
            } else if (invIdx == -1) {
                if (oldPart.isEmpty()) return;
                tag.remove(nbtKey);
                if (!player.getInventory().add(oldPart)) {
                    player.drop(oldPart, false);
                }
                level.playSound(null, payload.blockPos(), net.minecraft.sounds.SoundEvents.ITEM_FRAME_REMOVE_ITEM, net.minecraft.sounds.SoundSource.BLOCKS, 0.7f, 1.2f);
            }

            vehicle.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
            station.setStoredVehicle(vehicle);
            station.setChanged();
        });
    }
}
