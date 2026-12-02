-- NPC 2080000：新增恶龙的短刀（4001078），保留现有武器分类与配方。
-- 来源：scripts-zh-CN/npc/2080000.js，cd_mats / cd_matQty / cd_cost。
-- 原脚本要求任务 7301 或 7303 进行中；当前制作表不支持任务条件，故作为普通选项开放。
-- V 版本由 Flyway 自动执行一次；本文件的 DML 也支持手动重复执行，不会累加分类/配方/材料。

INSERT INTO npc_craft_cat
    (npc_id, menu_index, category_name, template_id, craft_type, prompt_text, warning_text)
SELECT 2080000, COALESCE(MAX(menu_index), -1) + 1,
       '制作恶龙的短刀', 1, 'MATERIAL_BATCH', '请准备好材料，我可以帮你制作#t4001078#。#b', ''
FROM npc_craft_cat
WHERE npc_id = 2080000
HAVING NOT EXISTS (
    SELECT 1 FROM npc_craft_cat
    WHERE npc_id = 2080000 AND category_name = '制作恶龙的短刀'
);

SET @cornian_category_id = (
    SELECT MIN(id) FROM npc_craft_cat
    WHERE npc_id = 2080000 AND category_name = '制作恶龙的短刀'
);

INSERT INTO npc_craft_item
    (category_id, item_id, display_text, is_equip, yield_qty, req_level, job_name, cost, sort_order)
SELECT @cornian_category_id, 4001078, '恶龙的短刀', 0, 1, 0, '', 25000, 1
WHERE NOT EXISTS (
    SELECT 1 FROM npc_craft_item
    WHERE category_id = @cornian_category_id AND item_id = 4001078
);

UPDATE npc_craft_item
SET display_text = '恶龙的短刀', is_equip = 0, yield_qty = 1,
    req_level = 0, job_name = '', cost = 25000, sort_order = 1
WHERE category_id = @cornian_category_id AND item_id = 4001078;

-- 仅更新本配方指定材料；重复执行保留已有材料行主键。
UPDATE npc_craft_mat m
JOIN npc_craft_item i ON i.id = m.recipe_id
SET m.mat_qty = 1
WHERE i.category_id = @cornian_category_id AND i.item_id = 4001078
  AND m.mat_id IN (4011001, 4011002, 4001079);

INSERT INTO npc_craft_mat (recipe_id, mat_id, mat_qty)
SELECT i.id, materials.mat_id, 1
FROM npc_craft_item i
CROSS JOIN (
    SELECT 4011001 AS mat_id
    UNION ALL SELECT 4011002
    UNION ALL SELECT 4001079
) materials
WHERE i.category_id = @cornian_category_id AND i.item_id = 4001078
  AND NOT EXISTS (
      SELECT 1 FROM npc_craft_mat m
      WHERE m.recipe_id = i.id AND m.mat_id = materials.mat_id
  );
