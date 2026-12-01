#!/usr/bin/env python3
"""Генерирует src/main/resources/loot.yml (пулы лута). Запуск: python3 tools/generate_loot.py"""
import os, yaml

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "loot.yml")
ACC = "&#00ACFF"

def it(mat, amount, chance, limit=0, name=None, lore=None, ench=None, voucher=0):
    d = {"material": mat, "amount": amount, "chance": chance}
    if limit: d["limit"] = limit
    if name: d["name"] = name
    if lore: d["lore"] = lore
    if ench: d["enchantments"] = ench
    if voucher: d["voucher-points"] = voucher
    return d

def book(ench, chance, limit=1):
    return it("ENCHANTED_BOOK", "1", chance, limit, ench=[ench])

def trophy(mat, name, amount, chance, line):
    return it(mat, amount, chance, name=f"{ACC}⌈ {name} ⌋", lore=[f"&f{line}"])

pools = {}

pools["common_dungeon"] = (3, 7, {
    "end_stone": it("END_STONE", "8-24", 60), "purpur": it("PURPUR_BLOCK", "8-20", 45),
    "arrow": it("ARROW", "8-24", 40), "bread": it("BREAD", "3-8", 40), "cooked_beef": it("COOKED_BEEF", "3-6", 35),
    "iron_ingot": it("IRON_INGOT", "2-6", 35), "gold_ingot": it("GOLD_INGOT", "2-5", 25),
    "redstone": it("REDSTONE", "4-12", 25), "glowstone_dust": it("GLOWSTONE_DUST", "3-8", 20),
    "ender_pearl": it("ENDER_PEARL", "1-3", 30), "xp_bottle": it("EXPERIENCE_BOTTLE", "2-6", 25),
    "golden_carrot": it("GOLDEN_CARROT", "2-5", 20), "golden_apple": it("GOLDEN_APPLE", "1-2", 12),
    "obsidian": it("OBSIDIAN", "2-6", 18), "chorus_fruit": it("CHORUS_FRUIT", "2-6", 30),
    "end_rod": it("END_ROD", "2-8", 25), "firework": it("FIREWORK_ROCKET", "3-10", 20),
    "book": it("BOOK", "1-3", 12), "name_tag": it("NAME_TAG", "1", 6, 1), "shulker_shell": it("SHULKER_SHELL", "1-2", 6),
    "diamond": it("DIAMOND", "1-2", 8), "book_unbreaking": book("unbreaking:3", 6),
    "end_shard": trophy("AMETHYST_SHARD", "Осколок Энда", "1-3", 25, "Мелкая реликвия Края"),
    "voucher_small": it("PAPER", "1", 3, 1, voucher=25),
})

pools["end_ship"] = (4, 9, {
    "purpur": it("PURPUR_BLOCK", "16-48", 60), "ender_eye": it("ENDER_EYE", "2-6", 30), "ender_pearl": it("ENDER_PEARL", "2-5", 35),
    "diamond": it("DIAMOND", "1-4", 25), "emerald": it("EMERALD", "2-6", 22), "gold_block": it("GOLD_BLOCK", "1-2", 8),
    "iron_block": it("IRON_BLOCK", "1-2", 10), "firework": it("FIREWORK_ROCKET", "6-16", 35), "end_crystal": it("END_CRYSTAL", "1-2", 6),
    "xp_bottle": it("EXPERIENCE_BOTTLE", "4-10", 30), "golden_apple": it("GOLDEN_APPLE", "1-3", 18),
    "saddle": it("SADDLE", "1", 6, 1), "name_tag": it("NAME_TAG", "1-2", 8), "arrow": it("ARROW", "16-32", 30),
    "bow_power": it("BOW", "1", 4, 1, ench=["power:3", "unbreaking:2"]),
    "dragon_breath": it("DRAGON_BREATH", "1-2", 5), "netherite_scrap": it("NETHERITE_SCRAP", "1-2", 5),
    "elytra": it("ELYTRA", "1", 1.5, 1, name=f"{ACC}⌈ Крылья Энда ⌋", lore=["&fРедкий артефакт эндер-корабля"]),
    "totem": it("TOTEM_OF_UNDYING", "1", 1.5, 1), "ench_apple": it("ENCHANTED_GOLDEN_APPLE", "1", 1, 1),
    "book_feather": book("feather_falling:4", 6), "book_looting": book("looting:3", 5),
    "ship_flag": trophy("PURPLE_BANNER", "Знамя корабля", "1", 8, "Трофей эндер-пиратов"),
    "voucher_medium": it("PAPER", "1", 4, 1, voucher=100),
})

pools["treasure_altar"] = (5, 10, {
    "netherite_scrap": it("NETHERITE_SCRAP", "1-3", 20), "ench_apple": it("ENCHANTED_GOLDEN_APPLE", "1", 8, 1),
    "diamond_block": it("DIAMOND_BLOCK", "1-3", 25), "diamond": it("DIAMOND", "3-8", 35), "emerald": it("EMERALD", "4-10", 30),
    "xp_bottle": it("EXPERIENCE_BOTTLE", "8-16", 35), "ender_pearl": it("ENDER_PEARL", "3-8", 35),
    "shulker_shell": it("SHULKER_SHELL", "2-5", 20), "obsidian": it("OBSIDIAN", "8-24", 30), "gold_block": it("GOLD_BLOCK", "1-3", 15),
    "totem": it("TOTEM_OF_UNDYING", "1", 3, 1), "elytra": it("ELYTRA", "1", 1, 1), "netherite_ingot": it("NETHERITE_INGOT", "1", 1.5, 1),
    "shulker_box": it("SHULKER_BOX", "1", 5, 1), "beacon": it("BEACON", "1", 0.8, 1), "nether_star": it("NETHER_STAR", "1", 1, 1),
    "book_mending": book("mending:1", 4), "book_unbreaking": book("unbreaking:3", 8), "book_protection": book("protection:4", 5),
    "book_sharpness": book("sharpness:5", 4), "book_efficiency": book("efficiency:5", 4),
    "end_relic": trophy("ECHO_SHARD", "Реликвия Энда", "1", 12, "Следы древней цивилизации Края"),
    "voucher_large": it("PAPER", "1", 5, 1, voucher=250),
})

pools["buried_dungeon"] = (4, 8, {
    "bone": it("BONE", "4-12", 40), "gunpowder": it("GUNPOWDER", "3-10", 35), "tnt": it("TNT", "2-6", 10), "blaze_rod": it("BLAZE_ROD", "1-3", 15),
    "iron_ingot": it("IRON_INGOT", "3-8", 40), "gold_ingot": it("GOLD_INGOT", "2-6", 30), "diamond": it("DIAMOND", "1-3", 15),
    "ender_pearl": it("ENDER_PEARL", "2-5", 30), "ender_eye": it("ENDER_EYE", "1-3", 15), "xp_bottle": it("EXPERIENCE_BOTTLE", "4-12", 30),
    "golden_apple": it("GOLDEN_APPLE", "1-2", 15), "cobweb": it("COBWEB", "2-8", 25), "obsidian": it("OBSIDIAN", "4-12", 25),
    "chorus_flower": it("CHORUS_FLOWER", "1-3", 12), "end_rod": it("END_ROD", "4-12", 25), "spectral_arrow": it("SPECTRAL_ARROW", "6-16", 20),
    "book_fortune": book("fortune:3", 5), "book_mending": book("mending:1", 2), "shulker_shell": it("SHULKER_SHELL", "1-3", 10),
    "skull": it("WITHER_SKELETON_SKULL", "1", 2, 1), "totem": it("TOTEM_OF_UNDYING", "1", 1.5, 1),
    "vault_key": trophy("TRIAL_KEY", "Ключ склепа", "1", 8, "Открывает… что-то давно забытое"),
    "voucher_medium": it("PAPER", "1", 4, 1, voucher=100),
})

pools["dragon_shrine"] = (6, 11, {
    "netherite_ingot": it("NETHERITE_INGOT", "1", 4, 1), "netherite_scrap": it("NETHERITE_SCRAP", "2-4", 22), "nether_star": it("NETHER_STAR", "1", 3, 1),
    "totem": it("TOTEM_OF_UNDYING", "1", 5, 1), "elytra": it("ELYTRA", "1", 2, 1), "beacon": it("BEACON", "1", 2, 1),
    "ench_apple": it("ENCHANTED_GOLDEN_APPLE", "1-2", 12), "diamond_block": it("DIAMOND_BLOCK", "1-4", 30), "shulker_box": it("SHULKER_BOX", "1", 10, 1),
    "xp_bottle": it("EXPERIENCE_BOTTLE", "12-32", 40), "end_crystal": it("END_CRYSTAL", "2-4", 20), "dragon_head": it("DRAGON_HEAD", "1", 2, 1),
    "ender_pearl": it("ENDER_PEARL", "4-12", 40), "book_mending": book("mending:1", 8), "book_sharpness": book("sharpness:5", 6),
    "book_protection": book("protection:4", 6), "book_looting": book("looting:3", 6),
    "dragon_scale": trophy("PRISMARINE_SHARD", "Чешуя дракона", "1-3", 30, "Трофей святилища"),
    "voucher_large": it("PAPER", "1", 8, 1, voucher=250), "voucher_huge": it("PAPER", "1", 2, 1, voucher=500),
})

pools["end_ruins"] = (2, 5, {
    "purpur": it("PURPUR_BLOCK", "4-16", 50), "end_stone_bricks": it("END_STONE_BRICKS", "8-24", 45), "end_rod": it("END_ROD", "2-6", 30),
    "ender_pearl": it("ENDER_PEARL", "1-2", 25), "arrow": it("ARROW", "6-16", 35), "bread": it("BREAD", "2-6", 35),
    "iron_nugget": it("IRON_NUGGET", "4-16", 40), "gold_nugget": it("GOLD_NUGGET", "4-12", 35), "book": it("BOOK", "1-2", 15),
    "chorus_fruit": it("CHORUS_FRUIT", "2-5", 30), "string": it("STRING", "3-8", 25), "torch": it("TORCH", "4-12", 30),
    "xp_bottle": it("EXPERIENCE_BOTTLE", "1-4", 20), "emerald": it("EMERALD", "1-2", 10), "diamond": it("DIAMOND", "1", 3, 1),
    "end_shard": trophy("AMETHYST_SHARD", "Осколок Энда", "1-2", 20, "Мелкая реликвия Края"),
    "voucher_small": it("PAPER", "1", 2, 1, voucher=25),
})

# Лут самого дракона
pools["dragon_drop"] = (4, 8, {  # выпадает на острове при смерти дракона (dragon.loot.drop-rolls бросков)
    "xp_bottle": it("EXPERIENCE_BOTTLE", "16-32", 100), "obsidian": it("OBSIDIAN", "8-24", 70), "diamond": it("DIAMOND", "4-10", 80),
    "netherite_scrap": it("NETHERITE_SCRAP", "1-3", 40), "ender_pearl": it("ENDER_PEARL", "4-12", 60), "shulker_shell": it("SHULKER_SHELL", "2-6", 50),
    "end_crystal": it("END_CRYSTAL", "2-4", 30), "ench_apple": it("ENCHANTED_GOLDEN_APPLE", "1-2", 20), "dragon_breath": it("DRAGON_BREATH", "1-3", 25),
    "totem": it("TOTEM_OF_UNDYING", "1", 15, 1), "elytra": it("ELYTRA", "1", 5, 1), "dragon_head": it("DRAGON_HEAD", "1", 8, 1),
    "netherite_ingot": it("NETHERITE_INGOT", "1", 3, 1), "book_mending": book("mending:1", 12),
    "dragon_scale": trophy("PRISMARINE_SHARD", "Чешуя дракона", "2-6", 60, "Добыта с поверженного дракона"),
    "dragon_fang": trophy("NAUTILUS_SHELL", "Клык дракона", "1", 25, "Трофей победителей"),
    "voucher_medium": it("PAPER", "1", 30, 2, voucher=100),
})
pools["dragon_participant"] = (2, 5, {  # лично каждому, кто нанёс дракону достаточно урона (dragon.loot.participant-*)
    "xp_bottle": it("EXPERIENCE_BOTTLE", "4-12", 90), "ender_pearl": it("ENDER_PEARL", "2-6", 60), "golden_apple": it("GOLDEN_APPLE", "1-2", 40),
    "diamond": it("DIAMOND", "1-3", 40), "shulker_shell": it("SHULKER_SHELL", "1-2", 20), "end_rod": it("END_ROD", "2-8", 50),
    "obsidian": it("OBSIDIAN", "4-12", 50), "firework": it("FIREWORK_ROCKET", "4-12", 40), "arrow": it("ARROW", "8-24", 45),
    "chorus_fruit": it("CHORUS_FRUIT", "2-6", 40), "end_shard": trophy("AMETHYST_SHARD", "Осколок Энда", "1-3", 50, "Награда за участие в бою"),
    "voucher_small": it("PAPER", "1", 40, 1, voucher=25),
})

def ely(c):
    return it("ELYTRA", "1", c, 1, name=f"{ACC}⌈ Крылья Энда ⌋", lore=["&fЛёгкие крылья из Края"])
for pid, c in {"common_dungeon": 2, "end_ship": 8, "treasure_altar": 6, "buried_dungeon": 3, "dragon_shrine": 10,
               "end_ruins": 1.5, "dragon_drop": 15, "dragon_participant": 3}.items():
    pools[pid][2]["elytra"] = ely(c)
for pid in ("treasure_altar", "dragon_shrine", "dragon_drop"):
    pools[pid][2]["firework"] = it("FIREWORK_ROCKET", "8-24", 30)

root = {"loot-version": 2, "pools": {}}
for pid, (mn, mx, items) in pools.items():
    root["pools"][pid] = {"min-slots": mn, "max-slots": mx, "items": items}
header = """# Пулы лута. Каждый пул привязан к структуре в config.yml (structures.list.<имя>.loot-pool)
# или к награде дракона (dragon.loot.drop-pool / participant-pool).
# Правка: вручную здесь (material/name/lore/enchantments) или в игре через GUI:  /end loot <пул>
#   chance — в процентах (0.01–100) на КАЖДЫЙ слот; amount — "мин-макс"; limit — макс. штук одного предмета в сундуке (0 = без лимита)
#   voucher-points > 0 — предмет становится чеком на Мифики (ПКМ — зачисление PlayerPoints)
#   enchantments — ["unbreaking:3"]; для ENCHANTED_BOOK это хранимые чары
# Новый пул: /end loot <новое_имя> — создаст и сохранит. В GUI помещается до 45 предметов на пул.
"""
with open(OUT, "w", encoding="utf-8") as f:
    f.write(header)
    yaml.safe_dump(root, f, allow_unicode=True, sort_keys=False, width=200)
for k, v in pools.items(): print(k, len(v[2]))
