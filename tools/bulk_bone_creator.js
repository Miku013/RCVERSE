(function() {
    let actions = [];

    Plugin.register('bulk_bone_creator', {
        title: '多脚リギングアシスタント (一括ボーン作成＆ピボット連結回転)',
        author: 'Antigravity',
        description: 'ボーンツリーの一括生成、ピボット自動吸着、そして関節ピボットを基準にしたブロック＋ボーン連結一体回転ツール。',
        icon: 'accessibility_new',
        version: '1.3.2',
        variant: 'both',
        onload() {
            // 1. 一括ボーン作成アクション (Ctrl + Alt + B)
            let createBonesAction = new Action('bulk_create_bones', {
                name: '一括ボーン作成 (Bulk Create Bones)...',
                description: 'テキストから階層ボーン（グループ）を一括自動生成します',
                icon: 'account_tree',
                category: 'edit',
                keybind: new Keybind({ key: 'b', ctrl: true, alt: true }),
                click: function() {
                    openBulkDialog();
                }
            });
            MenuBar.addAction(createBonesAction, 'edit');
            actions.push(createBonesAction);

            // 2. ★【最重要】関節ピボット連結・脚全体一体回転ダイアログ (Ctrl + Shift + R)
            let rigidRotateAction = new Action('rigid_rotate_hierarchy', {
                name: '🔗 関節ピボット連結・脚全体一体回転 (Rigid Rotate)...',
                description: '関節ピボットを中心に、ブロックと配下ボーンのピボットをバラバラにせず一体化して回転させます',
                icon: 'rotate_right',
                category: 'edit',
                keybind: new Keybind({ key: 'r', ctrl: true, shift: true }),
                click: function() {
                    openRigidRotateDialog();
                }
            });
            MenuBar.addAction(rigidRotateAction, 'edit');
            MenuBar.addAction(rigidRotateAction, 'transform');
            actions.push(rigidRotateAction);

            // 3. 選択ボーンのピボットを中のブロック中心にスナップ (Ctrl + Shift + P)
            let snapPivotCenterAction = new Action('snap_pivot_to_block_center', {
                name: 'ピボットを中身のブロック中心にスナップ',
                description: '選択したボーンのピボットを、中に入っているブロック（キューブ）の中心に吸着させます',
                icon: 'filter_center_focus',
                category: 'edit',
                keybind: new Keybind({ key: 'p', ctrl: true, shift: true }),
                click: function() {
                    snapSelectedBonesPivot('center');
                }
            });
            MenuBar.addAction(snapPivotCenterAction, 'edit');
            actions.push(snapPivotCenterAction);

            // 4. ピボット位置詳細スナップダイアログ
            let snapPivotDialogAction = new Action('open_snap_pivot_dialog', {
                name: 'ピボット自動吸着ダイアログ (端点/中心/関節部)...',
                description: 'ブロックの中心、付け根端、先端、底面へボーンピボットをワンクリック吸着',
                icon: 'gps_fixed',
                category: 'edit',
                click: function() {
                    openSnapPivotDialog();
                }
            });
            MenuBar.addAction(snapPivotDialogAction, 'edit');
            actions.push(snapPivotDialogAction);

            // 5. 多脚戦車の全脚ピボット一括全自動セット (Auto-Rig Hexapod Legs)
            let autoRigLegsAction = new Action('auto_rig_hexapod_legs', {
                name: '⚡ 多脚戦車: 全脚ピボット一括全自動セット',
                description: '6本の脚ボーン（hip/upper/lower/tip）のピボットを、各ブロックの位置から自動計算して一瞬でセットします',
                icon: 'auto_fix_high',
                category: 'edit',
                click: function() {
                    autoRigAllHexapodLegs();
                }
            });
            MenuBar.addAction(autoRigLegsAction, 'edit');
            actions.push(autoRigLegsAction);
        },
        onunload() {
            actions.forEach(a => a.delete());
        }
    });

    const DEFAULT_PRESET = `root
  body
    leg_lf_hip
      leg_lf_upper
        leg_lf_lower
          leg_lf_tip
    leg_lm_hip
      leg_lm_upper
        leg_lm_lower
          leg_lm_tip
    leg_lr_hip
      leg_lr_upper
        leg_lr_lower
          leg_lr_tip
    leg_rf_hip
      leg_rf_upper
        leg_rf_lower
          leg_rf_tip
    leg_rm_hip
      leg_rm_upper
        leg_rm_lower
          leg_rm_tip
    leg_rr_hip
      leg_rr_upper
        leg_rr_lower
          leg_rr_tip`;

    // -------------------------------------------------------------
    // 一括ボーン作成機能
    // -------------------------------------------------------------
    function openBulkDialog() {
        new Dialog({
            id: 'bulk_bone_creator_dialog',
            title: '一括ボーン作成 (Bulk Bone Creator)',
            width: 520,
            form: {
                instructions: {
                    type: 'info',
                    text: 'インデント付きテキストを貼り付けて「確認」を押すと、階層構造のボーンフォルダが一括生成されます。\n※初期値として多脚戦車（Hexapod）の6脚ボーンツリーがセットされています。'
                },
                bone_tree: {
                    label: 'ボーン階層テキスト',
                    type: 'textarea',
                    value: DEFAULT_PRESET,
                    height: 240
                }
            },
            onConfirm: function(formData) {
                createBonesFromText(formData.bone_tree);
            }
        }).show();
    }

    function createBonesFromText(text) {
        if (!text || !text.trim()) return;

        Undo.initEdit({ outliner: true });

        const lines = text.split(/\r?\n/);
        const isPathFormat = lines.some(l => l.includes('/') && !l.trim().startsWith('//'));

        if (isPathFormat) {
            createFromPaths(lines);
        } else {
            createFromIndent(lines);
        }

        Undo.finishEdit('一括ボーン作成');
        Blockbench.showQuickMessage('ボーンを一括生成しました！', 2500);
    }

    function cleanLine(line) {
        return line.replace(/[│├└─|]/g, ' ');
    }

    function createFromIndent(lines) {
        const stack = [];

        for (let rawLine of lines) {
            const trimmed = rawLine.trim();
            if (!trimmed || trimmed.startsWith('//') || trimmed.startsWith('#')) continue;

            const cleaned = cleanLine(rawLine);
            const match = cleaned.match(/^(\s*)/);
            const indentStr = match ? match[1] : '';
            const depth = indentStr.replace(/\t/g, '    ').length;
            const name = cleaned.trim();
            if (!name) continue;

            while (stack.length > 0 && stack[stack.length - 1].depth >= depth) {
                stack.pop();
            }

            const parentGroup = stack.length > 0 ? stack[stack.length - 1].group : null;
            const newGroup = new Group({
                name: name,
                origin: [0, 0, 0]
            }).init();

            if (parentGroup) {
                newGroup.addTo(parentGroup);
            }

            stack.push({ depth: depth, group: newGroup });
        }
    }

    function createFromPaths(lines) {
        const groupMap = new Map();

        for (let line of lines) {
            line = line.trim();
            if (!line || line.startsWith('//') || line.startsWith('#')) continue;

            const parts = line.split('/').map(p => p.trim()).filter(p => p.length > 0);
            let currentPath = '';
            let parentGroup = null;

            for (const part of parts) {
                currentPath = currentPath ? currentPath + '/' + part : part;

                if (groupMap.has(currentPath)) {
                    parentGroup = groupMap.get(currentPath);
                } else {
                    const newGroup = new Group({
                        name: part,
                        origin: [0, 0, 0]
                    }).init();

                    if (parentGroup) {
                        newGroup.addTo(parentGroup);
                    }
                    groupMap.set(currentPath, newGroup);
                    parentGroup = newGroup;
                }
            }
        }
    }

    // 全グループを安全に再帰探索して収集
    function getAllGroups() {
        let list = [];
        function scan(children) {
            if (!children) return;
            for (let item of children) {
                if (item instanceof Group) {
                    list.push(item);
                    scan(item.children);
                }
            }
        }
        scan(Outliner.root);
        return list;
    }

    // -------------------------------------------------------------
    // ★【新機能】関節ピボット連結・脚全体一体回転 (Rigid Hierarchy Rotator)
    // -------------------------------------------------------------
    function openRigidRotateDialog() {
        try {
            let allGroups = getAllGroups();
            let boneOptions = {};
            let defaultBoneKey = '';

            for (let g of allGroups) {
                if (g.name === 'root' || g.name === 'body') continue;
                boneOptions[g.name] = `${g.name} (Pivot: [${g.origin.map(v => Math.round(v)).join(',')}])`;
            }

            // 選択中の要素から判定
            if (Group.selected && boneOptions[Group.selected.name]) {
                defaultBoneKey = Group.selected.name;
            } else if (selected && selected.length > 0) {
                for (let item of selected) {
                    if (item instanceof Group && boneOptions[item.name]) {
                        defaultBoneKey = item.name;
                        break;
                    } else if (item instanceof Cube && item.parent instanceof Group) {
                        let p = item.parent;
                        while (p && p.parent instanceof Group && p.parent.name !== 'body' && p.parent.name !== 'root') {
                            p = p.parent;
                        }
                        if (p && boneOptions[p.name]) {
                            defaultBoneKey = p.name;
                            break;
                        }
                    }
                }
            }

            if (!defaultBoneKey) {
                let legDefaults = ['leg_lf_hip', 'leg_rf_hip', 'leg_lr_hip', 'leg_rr_hip', 'leg_lm_hip', 'leg_rm_hip'];
                for (let ld of legDefaults) {
                    if (boneOptions[ld]) {
                        defaultBoneKey = ld;
                        break;
                    }
                }
                if (!defaultBoneKey && Object.keys(boneOptions).length > 0) {
                    defaultBoneKey = Object.keys(boneOptions)[0];
                }
            }

            if (Object.keys(boneOptions).length === 0) {
                Blockbench.showQuickMessage('ボーンが見つかりません。先にボーンを作成してください。', 3000);
                return;
            }

            let dialog = new Dialog({
                id: 'rigid_rotate_dialog',
                title: '🔗 関節ピボット連結・脚全体一体回転',
                width: 460,
                form: {
                    target_bone: {
                        label: '回転の基準関節ボーン',
                        type: 'select',
                        options: boneOptions,
                        value: defaultBoneKey
                    },
                    axis: {
                        label: '回転軸',
                        type: 'select',
                        options: {
                            'y': 'Y軸 (水平スイング / ハの字の広がり)',
                            'x': 'X軸 (上下ピッチ / リフト昇降)',
                            'z': 'Z軸 (ロール / 傾き)'
                        },
                        value: 'y'
                    },
                    angle: {
                        label: '回転角度 (度: 例 30, -30, 45)',
                        type: 'number',
                        value: 30,
                        step: 5
                    }
                },
                onConfirm: function(formData) {
                    try {
                        let targetBoneName = formData.target_bone;
                        let targetGroup = getAllGroups().find(g => g.name === targetBoneName);
                        if (!targetGroup) {
                            Blockbench.showQuickMessage('指定されたボーンが見つかりませんでした。', 3000);
                            return;
                        }

                        let angle = parseFloat(formData.angle);
                        if (isNaN(angle) || angle === 0) {
                            Blockbench.showQuickMessage('有効な角度を入力してください。', 2000);
                            return;
                        }

                        applyRigidRotation(targetGroup, formData.axis, angle);
                    } catch (err) {
                        Blockbench.showMessageBox({
                            title: '回転エラー',
                            message: '回転処理中にエラーが発生しました:\n' + err.message
                        });
                    }
                }
            });

            dialog.show();
        } catch (e) {
            Blockbench.showMessageBox({
                title: 'ダイアログエラー',
                message: 'ダイアログの表示中にエラーが発生しました:\n' + e.message
            });
        }
    }

    // 基準ボーン配下の全Cube・全子ボーンピボットを一体化して剛体回転させる
    function applyRigidRotation(baseGroup, axis, angleDeg) {
        Undo.initEdit({ outliner: true, elements: true });

        const center = [baseGroup.origin[0], baseGroup.origin[1], baseGroup.origin[2]];
        const rad = angleDeg * Math.PI / 180.0;
        const cos = Math.cos(rad);
        const sin = Math.sin(rad);

        function rotatePoint(p) {
            let dx = p[0] - center[0];
            let dy = p[1] - center[1];
            let dz = p[2] - center[2];

            let nx = dx, ny = dy, nz = dz;

            if (axis === 'y') {
                nx = dx * cos - dz * sin;
                nz = dx * sin + dz * cos;
            } else if (axis === 'x') {
                ny = dy * cos - dz * sin;
                nz = dy * sin + dz * cos;
            } else if (axis === 'z') {
                nx = dx * cos - dy * sin;
                ny = dx * sin + dy * cos;
            }

            return [
                center[0] + nx,
                center[1] + ny,
                center[2] + nz
            ];
        }

        let allCubes = [];
        let childBones = [];

        function collectElements(group) {
            if (!group || !group.children) return;
            for (let child of group.children) {
                if (child instanceof Cube) {
                    allCubes.push(child);
                } else if (child instanceof Group) {
                    childBones.push(child);
                    collectElements(child);
                }
            }
        }
        collectElements(baseGroup);

        // 1. 配下の全Cubeを回転
        for (let cube of allCubes) {
            let cubeCenter = [
                (cube.from[0] + cube.to[0]) / 2,
                (cube.from[1] + cube.to[1]) / 2,
                (cube.from[2] + cube.to[2]) / 2
            ];
            let newCubeCenter = rotatePoint(cubeCenter);

            let size = [
                Math.abs(cube.to[0] - cube.from[0]),
                Math.abs(cube.to[1] - cube.from[1]),
                Math.abs(cube.to[2] - cube.from[2])
            ];

            cube.from[0] = Math.round((newCubeCenter[0] - size[0] / 2) * 100) / 100;
            cube.from[1] = Math.round((newCubeCenter[1] - size[1] / 2) * 100) / 100;
            cube.from[2] = Math.round((newCubeCenter[2] - size[2] / 2) * 100) / 100;

            cube.to[0] = Math.round((newCubeCenter[0] + size[0] / 2) * 100) / 100;
            cube.to[1] = Math.round((newCubeCenter[1] + size[1] / 2) * 100) / 100;
            cube.to[2] = Math.round((newCubeCenter[2] + size[2] / 2) * 100) / 100;

            let newCubeOrigin = rotatePoint(cube.origin);
            cube.origin[0] = Math.round(newCubeOrigin[0] * 100) / 100;
            cube.origin[1] = Math.round(newCubeOrigin[1] * 100) / 100;
            cube.origin[2] = Math.round(newCubeOrigin[2] * 100) / 100;

            if (axis === 'y') {
                cube.rotation[1] = Math.round(((cube.rotation[1] || 0) + angleDeg) * 10) / 10;
            } else if (axis === 'x') {
                cube.rotation[0] = Math.round(((cube.rotation[0] || 0) + angleDeg) * 10) / 10;
            } else if (axis === 'z') {
                cube.rotation[2] = Math.round(((cube.rotation[2] || 0) + angleDeg) * 10) / 10;
            }
        }

        // 2. 配下の全子ボーンピボットを回転
        for (let bone of childBones) {
            let newBoneOrigin = rotatePoint(bone.origin);
            bone.origin[0] = Math.round(newBoneOrigin[0] * 100) / 100;
            bone.origin[1] = Math.round(newBoneOrigin[1] * 100) / 100;
            bone.origin[2] = Math.round(newBoneOrigin[2] * 100) / 100;
        }

        if (Canvas.updatePositions) Canvas.updatePositions();
        if (Canvas.updateAllBones) Canvas.updateAllBones();

        Undo.finishEdit('関節ピボット連結・脚全体一体回転');
        Blockbench.showQuickMessage(`🔗 ${baseGroup.name} を中心に、ブロック${allCubes.length}個・ピボット${childBones.length}箇所を連結回転しました！`, 3000);
    }

    // -------------------------------------------------------------
    // ピボット自動吸着機能
    // -------------------------------------------------------------
    function getDirectCubesBounds(group) {
        let min = [Infinity, Infinity, Infinity];
        let max = [-Infinity, -Infinity, -Infinity];
        let count = 0;

        for (let child of group.children) {
            if (child instanceof Cube) {
                count++;
                for (let i = 0; i < 3; i++) {
                    min[i] = Math.min(min[i], Math.min(child.from[i], child.to[i]));
                    max[i] = Math.max(max[i], Math.max(child.from[i], child.to[i]));
                }
            }
        }

        if (count === 0) return null;
        return {
            min: min,
            max: max,
            center: [
                (min[0] + max[0]) / 2,
                (min[1] + max[1]) / 2,
                (min[2] + max[2]) / 2
            ]
        };
    }

    function snapSelectedBonesPivot(mode) {
        let targetGroups = [];

        if (Group.selected) {
            targetGroups.push(Group.selected);
        }
        if (selected && selected.length > 0) {
            for (let item of selected) {
                if (item instanceof Group && !targetGroups.includes(item)) {
                    targetGroups.push(item);
                } else if (item instanceof Cube && item.parent instanceof Group && !targetGroups.includes(item.parent)) {
                    targetGroups.push(item.parent);
                }
            }
        }

        if (targetGroups.length === 0) {
            Blockbench.showQuickMessage('ボーン（グループ）またはブロックを選択してください', 2000);
            return;
        }

        Undo.initEdit({ outliner: true });

        let modifiedCount = 0;
        for (let group of targetGroups) {
            let bounds = getDirectCubesBounds(group);
            if (!bounds) continue;

            let newPivot = [group.origin[0], group.origin[1], group.origin[2]];

            switch (mode) {
                case 'center':
                    newPivot = bounds.center;
                    break;
                case 'bottom':
                    newPivot = [bounds.center[0], bounds.min[1], bounds.center[2]];
                    break;
                case 'top':
                    newPivot = [bounds.center[0], bounds.max[1], bounds.center[2]];
                    break;
                case 'base_inward':
                    let innerX = Math.abs(bounds.min[0]) < Math.abs(bounds.max[0]) ? bounds.min[0] : bounds.max[0];
                    newPivot = [innerX, bounds.max[1], bounds.center[2]];
                    break;
                case 'cube_pivot':
                    for (let c of group.children) {
                        if (c instanceof Cube) {
                            newPivot = [c.origin[0], c.origin[1], c.origin[2]];
                            break;
                        }
                    }
                    break;
            }

            group.origin[0] = Math.round(newPivot[0] * 100) / 100;
            group.origin[1] = Math.round(newPivot[1] * 100) / 100;
            group.origin[2] = Math.round(newPivot[2] * 100) / 100;
            modifiedCount++;
        }

        if (Canvas.updatePositions) Canvas.updatePositions();
        if (Canvas.updateAllBones) Canvas.updateAllBones();

        Undo.finishEdit('ボーンピボットをブロックに吸着');
        Blockbench.showQuickMessage(modifiedCount + '個のボーンのピボットを吸着しました！', 2000);
    }

    function openSnapPivotDialog() {
        new Dialog({
            id: 'snap_pivot_dialog',
            title: 'ピボット自動吸着 (Snap Pivot to Blocks)',
            width: 440,
            form: {
                info: {
                    type: 'info',
                    text: '選択中のボーン（または選択したブロックの親ボーン）のピボットを、ブロックの位置へ吸着させます。'
                },
                mode: {
                    label: '吸着位置モード',
                    type: 'select',
                    options: {
                        'center': '🎯 ブロック全体の中心 (Center)',
                        'base_inward': '🔗 関節付け根・車体側 (Base / Inner End)',
                        'bottom': '🔻 ブロックの最底面・足先 (Bottom / Ground)',
                        'top': '🔺 ブロックの最上面 (Top)',
                        'cube_pivot': '📍 選択キューブのピボットに一致 (Match Cube Pivot)'
                    },
                    default: 'center'
                }
            },
            onConfirm: function(formData) {
                snapSelectedBonesPivot(formData.mode);
            }
        }).show();
    }

    // -------------------------------------------------------------
    // 多脚戦車: 全脚ピボット一括全自動セット
    // -------------------------------------------------------------
    function autoRigAllHexapodLegs() {
        Undo.initEdit({ outliner: true });

        const legPrefixes = ['leg_lf', 'leg_lm', 'leg_lr', 'leg_rf', 'leg_rm', 'leg_rr'];
        let updatedBones = 0;
        let allGroups = getAllGroups();

        for (let prefix of legPrefixes) {
            let hip = allGroups.find(g => g.name === prefix + '_hip');
            let upper = allGroups.find(g => g.name === prefix + '_upper');
            let lower = allGroups.find(g => g.name === prefix + '_lower');
            let tip = allGroups.find(g => g.name === prefix + '_tip');

            let hipBounds = hip ? getDirectCubesBounds(hip) : null;
            let upperBounds = upper ? getDirectCubesBounds(upper) : null;
            let lowerBounds = lower ? getDirectCubesBounds(lower) : null;

            if (hip && hipBounds) {
                let innerX = Math.abs(hipBounds.min[0]) < Math.abs(hipBounds.max[0]) ? hipBounds.min[0] : hipBounds.max[0];
                hip.origin[0] = innerX;
                hip.origin[1] = hipBounds.center[1];
                hip.origin[2] = hipBounds.center[2];
                updatedBones++;
            }

            if (upper && upperBounds) {
                let innerX = Math.abs(upperBounds.min[0]) < Math.abs(upperBounds.max[0]) ? upperBounds.min[0] : upperBounds.max[0];
                upper.origin[0] = innerX;
                upper.origin[1] = upperBounds.max[1];
                upper.origin[2] = upperBounds.center[2];
                updatedBones++;
            }

            if (lower && lowerBounds) {
                let outerX = Math.abs(lowerBounds.min[0]) > Math.abs(lowerBounds.max[0]) ? lowerBounds.min[0] : lowerBounds.max[0];
                lower.origin[0] = outerX;
                lower.origin[1] = lowerBounds.max[1];
                lower.origin[2] = lowerBounds.center[2];
                updatedBones++;
            }

            if (tip && lowerBounds) {
                let outerX = Math.abs(lowerBounds.min[0]) > Math.abs(lowerBounds.max[0]) ? lowerBounds.min[0] : lowerBounds.max[0];
                tip.origin[0] = outerX;
                tip.origin[1] = lowerBounds.min[1];
                tip.origin[2] = lowerBounds.center[2];
                updatedBones++;
            }
        }

        if (Canvas.updatePositions) Canvas.updatePositions();
        if (Canvas.updateAllBones) Canvas.updateAllBones();

        Undo.finishEdit('多脚全脚ピボット一括全自動セット');

        if (updatedBones > 0) {
            Blockbench.showQuickMessage(`⚡ 多脚戦車の${updatedBones}箇所のピボットを自動計算してセットしました！`, 3000);
        } else {
            Blockbench.showQuickMessage('多脚ボーン（leg_xx_...）内にブロックが見つかりませんでした。', 3000);
        }
    }
})();
