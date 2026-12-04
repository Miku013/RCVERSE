# RCVERSE v1.2.0 — 大型アップデート リリースノート＆公式Wiki掲載用原稿

> CurseForge のリリースファイル「Changelog」欄、SNS・YouTube概要欄、および公式Wikiへそのままコピー＆ペーストして使える `v1.2.0` 大型アップデートのまとめ原稿です。

---

## 1. CurseForge Changelog 貼り付け用（English / Markdown）

```markdown
# 🚀 RCVERSE v1.2.0 — Hexapod Walker & In-World 3D Pit Maintenance Update!

Welcome to **RCVERSE v1.2.0**, our biggest mechanical and visual overhaul yet!
This update introduces a brand-new 6-legged **RC Hexapod Walker**, a **100% In-World 3D Disassembly Pit Station** (no menu screens needed!), **real 3D 4-wheel tire swapping with stationary brake calipers**, **per-tier 3D batteries & motors**, and **28 newly added RC Workbench recipes**.

---

### 🕷️ New Vehicle Class: RC Hexapod Walker
- **Stroke-Driven 6-Leg IK Locomotion**: Legs walk smoothly in sync with actual hip yaw stroke kinematics.
- **Spider Differential Turning**: Realistic pivot and curved turning physics tailored for multi-legged walkers.
- **Terrain-Adaptive Body & Auto Colliders**: Automatically detects body and weapon collider bounds from `.geo.json` (including custom Resource Pack models).
- **Crouch-Charged Forward Leap Jump**: Press Space on flat ground to crouch, charge, leap forward, and absorb landing impact!

---

### 🔧 Complete In-World 3D Pit Maintenance (RC Car & RC Hexapod)
No more flat menu screens—maintain your machines directly on the **RC Pit Station** tabletop!
- **Automatic Exterior Lift & Fade-Out**: Place an RC Car or RC Hexapod onto the Pit Station and its exterior body shell smoothly lifts and fades away in-world, revealing internal battery/motor bays and wheel hubs.
- **Crosshair Aiming & Direct Part Swapping**:
  - Aim at a highlighted 3D slot (Front/Rear Wheels, Battery, Motor) to see a clean crosshair HUD.
  - **Right-click with a part in hand** to install/swap it in real time.
  - **Right-click with an empty hand** on a battery/motor slot to remove it.
  - **Sneak + Right-click** (or right-click outside a slot) to **confirm maintenance**, close the shell, and receive all removed original parts back.
- **Safe Escrow Rollback (Zero Loss / Zero Duplication)**:
  - Walk more than **7 blocks away** mid-maintenance (or break the station) and the bench automatically cancels your session, restores the machine to its pre-maintenance snapshot, returns every part you inserted, and closes the shell.
- **Full NBT Persistence**: Installed batteries and motors stay saved inside your RC Car / Hexapod item when picked up and automatically restore when spawned.

---

### 🛞 4-Wheel 3D Tire Swapping & Stationary Brake Calipers
- **Real 3D Tire Models**: **Drift**, **Grip**, **Offroad**, and **Spike** tires now physically replace all 4 wheels on your RC Car with high-detail 3D models.
- **Auto-Fit for Every Car Model**: Automatically scales to each car's axle height (`wheel_*` pivot) and config scale, aligns flush with the fenders, mirrors left/right faces outward, and spins in a true circle with steering sync.
- **Stationary Red Brake Calipers**: While the tires and spokes spin at high speed, the `brake_pad` calipers remain realistically stationary behind the rims while still following front-wheel steering and suspension travel!

---

### 🔋 Per-Tier 3D Batteries & Motors
- Added dedicated high-detail GeckoLib 3D models for **Battery Tier 1–4** and **Motor Tier 1–4**.
- Displayed in-world inside the open Pit Station chassis, on the Rapid Charger, and in-hand, while keeping crisp 2D pixel icons in inventories and GUIs.

---

### 🛠️ Complete RC Workbench Recipes (+28 Items)
- Added **21 brand-new survival crafting recipes** and registered all **28 missing items** into the RC Workbench catalog:
  - **Vehicles**: RC Plane, RC Boat, RC Submarine, RC Hexapod
  - **Stations & Tracks**: RC Pit Station, Decal Table, RC Workbench, Display Rack, Showcase, Course Recorder, Road Start/End Markers, Start Block, Modular Slope, Vertical Loop, Jump Pad
  - **Circuit Props**: Traffic Cone, Racing Curb, Curb Stone, Guardrail, Tire Barrier, Goal Gate, Checkpoint Plate
  - **Tires**: Normal, Drift, Grip, Offroad, and Spike Tires

---

### 📦 Requirements
- **Minecraft 1.21.1** / **NeoForge**
- **GeckoLib 4** (Required)
```

---

## 2. 日本語アップデート紹介文（告知・YouTube概要欄・コミュニティ向け）

```markdown
## 🚀 RCVERSE v1.2.0 大型アップデート内容

### 1. 新ジャンルビークル「多脚ロボット（RC Hexapod）」登場！
- 6本の脚が実ストローク連動のIK制御でリアルに歩行＆左右差動旋回。
- 地形に合わせた車体水平制御・段差対応・`.geo.json` からの部位別自動コライダー抽出に対応。
- 平地ではスペースキーで「しゃがみ溜め → 前方跳躍 → 着地吸収」のスパイダージャンプが可能！

### 2. GUI不要！「完全インワールド3D分解整備ピット」実装（RCカー＆多脚ロボ対応）
- RCカーや多脚ロボットを作業台の天板に載せると、**ワールド上でそのまま外装ボディが上へリフト＆フェードアウト**！
- 露出したシャーシ内部のスロット枠（タイヤ／バッテリー／モーター）にクロスヘアを合わせ、**手持ちパーツを右クリックするだけでその場で交換**できます。
- 整備中に **7ブロック以上離れると自動キャンセル＆変更ロールバック** され、差し込んだパーツが手元へ戻る安全設計（アイテム消失・増殖ゼロ）。
- 装着したバッテリー・モーターはアイテムNBTへ完全保存され、回収・再召喚してもそのまま引き継がれます。

### 3. RCカー「4輪3Dタイヤ自動差し替え」＆「静止ブレーキキャリパー」演出
- ドリフト／グリップ／オフロード／スパイクの4種タイヤに専用3Dモデルを実装！
- 車種ごと（カスタム車種含む）の車軸高さ・スケールに合わせて自動フィット＆フェンダーツライチ配置され、真円で回転＆ステアリング連動します。
- 走行中、タイヤとスポークが高速回転する奥で **赤いブレーキキャリパー（`brake_pad`）だけがピタッと静止**（前輪操舵＆サスペンションには追従）するリアル演出を搭載！

### 4. Tier別 3Dバッテリー＆3Dモーター実装
- バッテリー Tier 1〜4・モーター Tier 1〜4 それぞれに専用の高精細3Dモデルを追加。
- インベントリでは見やすい2Dドット絵アイコンを保ちつつ、作業台のシャーシ内部・充電器・手持ちでは立体3Dモデルが表示されます。

### 5. RC作業台に全28種のクラフトレシピを一括追加！
- タイヤ5種・ピット作業台・デカール台・道路始点/終点マーカー・サーキット装飾7種・ビークル4種（飛行機/ボート/潜水艦/多脚ロボ）など、未登録だった全28種をサバイバルクラフト＆RC作業台カタログへ完全対応しました。
```

---

## 3. 公式Wiki掲載用：機能更新＆操作ガイド詳細

### 🔧 インワールド3D分解整備ピット 操作早見表

| 状態 | 操作 | 動作 |
| :--- | :--- | :--- |
| 作業台が空 | RCカー／多脚ロボを持って **右クリック** | 天板に機体をセットし、自動で外装リフト＆フェードアウト（整備モード開始） |
| 整備中（外装オープン） | 枠に照準＋対応パーツを持って **右クリック** | タイヤ・バッテリー・モーターをその場で仮装着／交換（3Dモデル即時反映） |
| 整備中（外装オープン） | バッテリー／モーター枠に照準＋**素手で右クリック** | 装着中パーツを仮取り外し |
| 整備中（外装オープン） | **スニーク＋右クリック**（または枠外を素手クリック） | **整備確定** → 外装がフェードイン閉鎖し、外した元パーツを手元へ返却 |
| 整備中（外装オープン） | 作業台から **7ブロック以上離れる** | **自動キャンセル＆ロールバック** → 差し込んだパーツを返却し、整備前の状態に戻して外装閉鎖 |
| 非整備中（外装閉鎖） | 素手で **通常右クリック** | 外装をもう一度開いて整備再開 |
| 非整備中（外装閉鎖） | **スニーク＋素手右クリック** | 整備済みマシンを手元へ回収（パーツはNBTに保持） |

---

### 🌳 カスタムリソースパック制作者向け：v1.2.0 新規パーツ3Dモデル仕様

| パーツ種別 | モデル配置先 (`assets/microdrone/geo/`) | テクスチャ (`assets/microdrone/textures/entity/`) | 推奨ボーン名 |
| :--- | :--- | :--- | :--- |
| **バッテリー (T1〜T4)** | `battery_tier_1..4.geo.json` | `battery_tier_1..4.png` | `root` → `battery_case`, `connector`, `indicator` |
| **モーター (T1〜T4)** | `motor_tier_1..4.geo.json` | `motor_tier_1..4.png` | `root` → `motor_can`, `shaft`, `terminal` |
| **換装タイヤ (4種+任意Normal)** | `rc_tire_{drift,grip,offroad,spike}.geo.json` | `rc_tire_{...}.png` | `root` → `tire`, `rim`, `brake_pad` *(走行中非回転)* |
| **多脚ロボット** | `rc_hexapod.geo.json` | `rc_hexapod.png` | `body` 配下に `exterior`, `slot_battery`, `slot_motor`, `weapon_top`, 6脚 `leg_*_{hip,upper,lower,tip}` |
