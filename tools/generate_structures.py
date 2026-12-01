#!/usr/bin/env python3
"""Генератор .nbt-структур для MirageEndEvent (формат structure template Minecraft 1.21.4).
Запуск:  python3 tools/generate_structures.py  -> src/main/resources/structures/*.nbt
"""
import gzip, math, os, random, struct

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "structures")

# ───────── минимальный NBT-писатель ─────────
def s_(v): b = v.encode(); return struct.pack(">H", len(b)) + b
def named(t, name, payload): return bytes([t]) + s_(name) + payload
def p_int(v): return struct.pack(">i", v)
def p_list(t, items): return bytes([t]) + p_int(len(items)) + b"".join(items)
def p_comp(entries): return b"".join(named(t, n, p) for t, n, p in entries) + b"\x00"

class S:
    def __init__(self, sx, sy, sz):
        self.sx, self.sy, self.sz, self.b = sx, sy, sz, {}
    def set(self, x, y, z, name, **props):
        if 0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz:
            pr = tuple(sorted((k, str(v).lower() if isinstance(v, bool) else str(v)) for k, v in props.items()))
            self.b[(x, y, z)] = ("minecraft:" + name, pr)
    def rm(self, x, y, z): self.b.pop((x, y, z), None)
    def fill(self, x1, y1, z1, x2, y2, z2, name, **props):
        for x in range(min(x1, x2), max(x1, x2) + 1):
            for y in range(min(y1, y2), max(y1, y2) + 1):
                for z in range(min(z1, z2), max(z1, z2) + 1):
                    self.set(x, y, z, name, **props)
    def save(self, fname):
        palette, idx = [], {}
        for v in self.b.values():
            if v not in idx:
                idx[v] = len(palette); palette.append(v)
        pal = []
        for name, pr in palette:
            e = [(8, "Name", s_(name))]
            if pr: e.append((10, "Properties", p_comp([(8, k, s_(v)) for k, v in pr])))
            pal.append(p_comp(e))
        blocks = [p_comp([(9, "pos", p_list(3, [p_int(x), p_int(y), p_int(z)])), (3, "state", p_int(idx[v]))])
                  for (x, y, z), v in sorted(self.b.items(), key=lambda kv: (kv[0][1], kv[0][0], kv[0][2]))]
        root = p_comp([(3, "DataVersion", p_int(4189)),
                       (9, "size", p_list(3, [p_int(self.sx), p_int(self.sy), p_int(self.sz)])),
                       (9, "palette", p_list(10, pal)),
                       (9, "blocks", p_list(10, blocks)),
                       (9, "entities", p_list(10, []))])
        os.makedirs(OUT, exist_ok=True)
        with gzip.open(os.path.join(OUT, fname), "wb") as f:
            f.write(bytes([10]) + s_("") + root)
        chests = sum(1 for v in self.b.values() if v[0] == "minecraft:chest")
        spawners = sum(1 for v in self.b.values() if v[0] == "minecraft:spawner")
        print(f"{fname}: {self.sx}x{self.sy}x{self.sz}, blocks={len(self.b)}, chests={chests}, spawners={spawners}")

# ───────── 1. Эндер-корабль ─────────
def ship():
    s = S(11, 17, 31); cx = 5; rnd = random.Random(5)
    def hw(z):
        if z < 4: return 3 + z // 2
        if z <= 22: return 5
        return max(0, 5 - (z - 22) * 5 // 8)
    def half(z, y):
        return hw(z) - (2 if y < 2 else 1 if y < 4 else 0)
    def inside(x, y, z):
        return 0 <= z <= 30 and half(z, y) >= 0 and abs(x - cx) <= half(z, y)
    for y in range(5):
        for x in range(11):
            for z in range(31):
                if not inside(x, y, z): continue
                if y == 0:
                    s.set(x, y, z, "purpur_block")
                elif y == 4:
                    if 4 <= x <= 6 and 13 <= z <= 15: continue  # люк в трюм
                    s.set(x, y, z, "end_stone_bricks")
                else:
                    edge = not (inside(x - 1, y, z) and inside(x + 1, y, z) and inside(x, y, z - 1) and inside(x, y, z + 1))
                    if edge:
                        if z % 4 == 0: s.set(x, y, z, "purpur_pillar", axis="y")
                        else: s.set(x, y, z, "purpur_block")
    # фальшборт и фонари
    for x in range(11):
        for z in range(31):
            if inside(x, 4, z) and not (inside(x - 1, 4, z) and inside(x + 1, 4, z) and inside(x, 4, z - 1) and inside(x, 4, z + 1)):
                if z % 6 == 0: s.set(x, 5, z, "end_rod", facing="up")
                else: s.set(x, 5, z, "purpur_slab", type="bottom")
    # кормовая каюта
    for x in range(2, 9):
        for z in range(0, 8):
            for y in range(5, 9):
                if x in (2, 8) or z in (0, 7):
                    win = y == 6 and x in (2, 8) and z in (2, 4, 6)
                    s.set(x, y, z, "purple_stained_glass" if win else "end_stone_bricks")
    s.fill(2, 9, 0, 8, 9, 7, "purpur_block")
    s.rm(5, 5, 7); s.rm(5, 6, 7)
    s.set(7, 5, 1, "chest", facing="south", type="single", waterlogged=False)
    s.set(3, 5, 1, "brewing_stand")
    s.set(5, 8, 3, "end_rod", facing="down")
    # трюм: два сундука и спавнер
    s.set(3, 1, 9, "chest", facing="east", type="single", waterlogged=False)
    s.set(7, 1, 9, "chest", facing="west", type="single", waterlogged=False)
    s.set(5, 1, 18, "spawner")
    s.set(5, 3, 18, "end_rod", facing="down")
    # мачты и паруса (рваные)
    for (mz, top, yard, y0, y1) in ((19, 14, 12, 7, 11), (11, 12, 10, 6, 9)):
        s.fill(5, 5, mz, 5, top, mz, "purpur_pillar", axis="y")
        s.set(5, top + 1, mz, "end_rod", facing="up")
        s.fill(1 if mz == 19 else 2, yard, mz, 9 if mz == 19 else 8, yard, mz, "purpur_pillar", axis="x")
        for x in range(2, 9):
            for y in range(y0, y1 + 1):
                if rnd.random() > 0.15: s.set(x, y, mz + 1, "magenta_wool")
    # нос
    s.fill(5, 5, 29, 5, 7, 29, "purpur_pillar", axis="y")
    s.set(5, 8, 29, "end_rod", facing="up")
    s.save("end_ship.nbt")

# ───────── 2. Руины башни ─────────
def tower():
    s = S(13, 24, 13); c = 6; rnd = random.Random(7)
    heights = [rnd.randint(12, 22) for _ in range(12)]
    def bucket(x, z): return int((math.atan2(z - c, x - c) + math.pi) / (2 * math.pi) * 12) % 12
    for x in range(13):
        for z in range(13):
            d = math.hypot(x - c, z - c)
            if d <= 5.5: s.set(x, 0, z, "end_stone_bricks")
            if 4.4 <= d <= 5.5:
                b = bucket(x, z)
                for y in range(1, heights[b] + 1):
                    if y in (3, 9, 15) and b % 3 == 1: continue  # бойницы
                    r = rnd.random()
                    if b % 3 == 0: s.set(x, y, z, "purpur_pillar", axis="y")
                    elif r < 0.15: s.set(x, y, z, "purpur_block")
                    else: s.set(x, y, z, "end_stone_bricks")
    for y in (1, 2):
        for x in (5, 6, 7): s.rm(x, y, 11)  # вход
    for fy in (6, 12, 18):
        for x in range(13):
            for z in range(13):
                if math.hypot(x - c, z - c) <= 4.4 and rnd.random() > 0.12 and not (2 <= x <= 3 and 5 <= z <= 7):
                    s.set(x, fy, z, "end_stone_bricks")
    for y in range(1, 19): s.set(2, y, 6, "ladder", facing="east")
    for (x, fy, z, face) in ((9, 0, 6, "west"), (6, 6, 9, "north"), (3, 12, 4, "south")):
        s.set(x, fy, z, "end_stone_bricks")
        s.set(x, fy + 1, z, "chest", facing=face, type="single", waterlogged=False)
    s.set(6, 18, 6, "end_stone_bricks")
    s.set(6, 19, 6, "spawner")
    s.save("ruined_tower.nbt")

# ───────── 3. Погребённый данж (carve: воздух вырезает породу) ─────────
def dungeon():
    s = S(19, 8, 19); rnd = random.Random(11)
    for x in range(19):
        for y in range(8):
            for z in range(19):
                r = rnd.random()
                s.set(x, y, z, "end_stone_bricks" if r < 0.7 else "purpur_block" if r < 0.85 else "end_stone")
    air = lambda *a: s.fill(*a, "air")
    air(5, 1, 5, 13, 5, 13)
    air(1, 1, 8, 3, 3, 10); air(15, 1, 8, 17, 3, 10); air(8, 1, 1, 10, 3, 3); air(8, 1, 15, 10, 3, 17)
    air(4, 1, 9, 4, 2, 9); air(14, 1, 9, 14, 2, 9); air(9, 1, 4, 9, 2, 4); air(9, 1, 14, 9, 2, 14)
    air(9, 6, 9, 9, 7, 9)  # шахта-вход
    for (x, z) in ((5, 5), (13, 5), (5, 13), (13, 13)):
        s.fill(x, 1, z, x, 5, z, "purpur_pillar", axis="y")
    for (x, z) in ((7, 7), (11, 7), (7, 11), (11, 11)):
        s.set(x, 5, z, "end_rod", facing="down")
    s.set(9, 1, 9, "spawner")
    s.set(1, 1, 9, "chest", facing="east", type="single", waterlogged=False)
    s.set(17, 1, 9, "chest", facing="west", type="single", waterlogged=False)
    s.set(9, 1, 1, "chest", facing="south", type="single", waterlogged=False)
    s.set(9, 1, 17, "chest", facing="north", type="single", waterlogged=False)
    s.save("buried_dungeon.nbt")

# ───────── 4. Святилище дракона ─────────
def shrine():
    s = S(15, 10, 15)
    s.fill(0, 0, 0, 14, 0, 14, "purpur_block")
    for i in range(15):
        for j in (0, 14):
            s.set(i, 0, j, "end_stone_bricks"); s.set(j, 0, i, "end_stone_bricks")
    s.fill(2, 1, 2, 12, 1, 12, "end_stone_bricks")
    s.fill(4, 2, 4, 10, 2, 10, "purpur_block")
    s.fill(5, 3, 5, 9, 3, 9, "obsidian")
    for (x, z) in ((2, 2), (12, 2), (2, 12), (12, 12)):
        s.fill(x, 2, z, x, 7, z, "obsidian")
        s.set(x, 8, z, "crying_obsidian"); s.set(x, 9, z, "end_rod", facing="up")
    s.set(7, 3, 7, "spawner")
    s.set(7, 4, 7, "chest", facing="south", type="single", waterlogged=False)
    for (x, z) in ((5, 5), (9, 5), (5, 9), (9, 9)): s.set(x, 4, z, "end_rod", facing="up")
    for (x, z, f) in ((7, 3, "south"), (7, 11, "north"), (3, 7, "east"), (11, 7, "west")):
        s.set(x, 2, z, "chest", facing=f, type="single", waterlogged=False)
    s.save("dragon_shrine.nbt")

# ───────── 5. Врата спавна (арка вдоль оси Z) ─────────
def spawn_gate():
    s = S(15, 11, 3)
    for x0 in (0, 12):
        s.fill(x0, 0, 0, x0 + 2, 0, 2, "obsidian")
        s.fill(x0, 1, 0, x0 + 2, 8, 2, "purpur_pillar", axis="y")
        s.set(x0 + 1, 10, 1, "crying_obsidian")
        s.set(x0 + 1, 11 - 1, 1, "crying_obsidian")
    s.fill(0, 9, 0, 14, 9, 2, "obsidian")
    s.fill(3, 8, 1, 11, 8, 1, "end_stone_bricks")
    for x in (4, 7, 10): s.set(x, 7, 1, "end_rod", facing="down")
    s.set(7, 10, 1, "end_rod", facing="up")
    for x in (3, 11): s.set(x, 7, 1, "purpur_slab", type="top")
    s.save("spawn_gate.nbt")

# ───────── 6. Пилон спавна ─────────
def spawn_pylon():
    s = S(3, 9, 3)
    s.fill(0, 0, 0, 2, 0, 2, "obsidian")
    for x in range(3):
        for z in range(3):
            if (x, z) != (1, 1): s.set(x, 1, z, "purpur_slab", type="bottom")
    s.fill(1, 1, 1, 1, 6, 1, "purpur_pillar", axis="y")
    s.set(1, 7, 1, "crying_obsidian"); s.set(1, 8, 1, "end_rod", facing="up")
    s.save("spawn_pylon.nbt")

# ───────── 7. Сторожка у спавна (кузница чар) ─────────
def spawn_hut():
    s = S(9, 6, 7)
    s.fill(0, 0, 0, 8, 0, 6, "end_stone_bricks")
    for x in range(9):
        for z in range(7):
            if x in (0, 8) or z in (0, 6):
                for y in range(1, 4):
                    corner = x in (0, 8) and z in (0, 6)
                    win = y == 2 and ((z == 0 and x in (2, 6)) or (x in (0, 8) and z == 3))
                    s.set(x, y, z, "purple_stained_glass" if win else ("purpur_pillar" if corner else "purpur_block"),
                          **({"axis": "y"} if corner and not win else {}))
    s.fill(0, 4, 0, 8, 4, 6, "end_stone_bricks")
    s.fill(1, 5, 1, 7, 5, 5, "purpur_slab", type="bottom")
    s.rm(4, 1, 6); s.rm(4, 2, 6)
    s.fill(3, 1, 2, 5, 1, 4, "purple_carpet")
    s.set(1, 1, 1, "enchanting_table"); s.set(7, 1, 1, "anvil", facing="east"); s.set(4, 1, 1, "brewing_stand")
    s.set(1, 1, 5, "barrel", facing="up"); s.set(7, 1, 5, "barrel", facing="up")
    s.set(4, 3, 3, "end_rod", facing="down")
    s.save("spawn_hut.nbt")

# ───────── 8. Колонна с клеткой для кристалла ─────────
def end_pillar():
    s = S(5, 28, 5)
    s.fill(0, 0, 0, 4, 2, 4, "obsidian")
    s.fill(1, 3, 1, 3, 24, 3, "obsidian")
    s.fill(1, 25, 1, 3, 25, 3, "obsidian")
    s.set(2, 25, 2, "bedrock")
    for y in (26, 27):
        for x in range(1, 4):
            for z in range(1, 4):
                if (x, z) != (2, 2): s.set(x, y, z, "iron_bars")
    s.save("end_pillar.nbt")

# ───────── 9. Дозорная башня ─────────
def watchtower():
    s = S(9, 16, 9)
    s.fill(0, 0, 0, 8, 0, 8, "end_stone_bricks")
    for x in range(1, 8):
        for z in range(1, 8):
            if x in (1, 7) or z in (1, 7):
                corner = x in (1, 7) and z in (1, 7)
                for y in range(1, 11):
                    win = y in (3, 8) and not corner and (x == 4 or z == 4)
                    if win: continue
                    if corner: s.set(x, y, z, "purpur_pillar", axis="y")
                    else: s.set(x, y, z, "end_stone_bricks")
    s.fill(2, 5, 2, 6, 5, 6, "end_stone_bricks"); s.fill(2, 10, 2, 6, 10, 6, "end_stone_bricks")
    for y in range(1, 11): s.set(2, y, 3, "ladder", facing="east")
    s.rm(2, 5, 3); s.rm(2, 10, 3)
    s.rm(4, 1, 7); s.rm(4, 2, 7)
    s.fill(0, 11, 0, 8, 11, 8, "end_stone_bricks")
    for i in range(9):
        for (x, z) in ((i, 0), (i, 8), (0, i), (8, i)):
            s.set(x, 12, z, "purpur_slab", type="bottom")
    for (x, z) in ((0, 0), (8, 0), (0, 8), (8, 8)):
        s.fill(x, 12, z, x, 14, z, "purpur_pillar", axis="y"); s.set(x, 15, z, "end_rod", facing="up")
    s.set(4, 12, 4, "chest", facing="south", type="single", waterlogged=False)
    s.set(4, 6, 6, "chest", facing="north", type="single", waterlogged=False)
    s.save("watchtower.nbt")

# ───────── 10. Обелиск (декор) ─────────
def obelisk():
    s = S(5, 14, 5)
    s.fill(0, 0, 0, 4, 0, 4, "end_stone_bricks")
    s.fill(1, 1, 1, 3, 1, 3, "obsidian")
    for (x, z) in ((0, 0), (4, 0), (0, 4), (4, 4)): s.set(x, 1, z, "end_rod", facing="up")
    s.fill(2, 2, 2, 2, 10, 2, "obsidian")
    for y in (4, 7): s.set(2, y, 2, "crying_obsidian")
    s.set(2, 11, 2, "purpur_block"); s.set(2, 12, 2, "end_rod", facing="up")
    s.save("obelisk.nbt")

# ───────── 11. Разрушенная арка с сундуком ─────────
def ruined_arch():
    s = S(13, 9, 5); rnd = random.Random(23)
    for (x0, h) in ((0, 8), (11, 5)):
        s.fill(x0, 0, 1, x0 + 1, h, 3, "purpur_pillar", axis="y")
    for x in range(0, 8):
        if rnd.random() > 0.25: s.fill(x, 7, 1, x, 8, 3, "end_stone_bricks")
    for _ in range(18):
        s.set(rnd.randint(2, 10), 0, rnd.randint(0, 4), "end_stone_bricks")
    s.set(6, 0, 2, "chest", facing="south", type="single", waterlogged=False)
    s.set(6, 1, 2, "end_rod", facing="up")
    s.save("ruined_arch.nbt")

# ───────── 12. Храм на главном острове (в центре мира, вокруг будущего портала) ─────────
def main_temple():
    n = 29; c = 14; s = S(n, 12, n); rnd = random.Random(31)
    for x in range(n):
        for z in range(n):
            d = math.hypot(x - c, z - c)
            if d > 13.5: continue
            s.set(x, 0, z, "end_stone_bricks"); s.set(x, 1, z, "end_stone_bricks")
            if d <= 3: m = "purpur_block"
            elif d <= 4.5: m = "obsidian"
            elif 8.5 <= d <= 9.5: m = "purpur_block"
            elif d >= 12: m = "obsidian"
            else: m = "end_stone_bricks"
            s.set(x, 2, z, m)
    for i in range(12):  # кольцо полуразрушенных колонн
        a = i * math.pi / 6
        px, pz = int(round(c + 11 * math.cos(a))), int(round(c + 11 * math.sin(a)))
        h = rnd.randint(4, 8)
        s.fill(px, 3, pz, px, 2 + h, pz, "purpur_pillar", axis="y")
        if rnd.random() < 0.5: s.set(px, 3 + h, pz, "end_rod", facing="up")
        else: s.set(px, 3 + h, pz, "crying_obsidian")
    for (dx, dz) in ((7, 0), (-7, 0), (0, 7), (0, -7)):  # жаровни
        s.set(c + dx, 3, c + dz, "obsidian"); s.set(c + dx, 4, c + dz, "end_rod", facing="up")
    s.save("main_temple.nbt")

# ───────── 13. Аванпост (форт с двором и донжоном) ─────────
def outpost():
    s = S(15, 10, 15)
    s.fill(0, 0, 0, 14, 0, 14, "end_stone_bricks")
    for i in range(15):
        for (x, z) in ((i, 0), (i, 14), (0, i), (14, i)):
            for y in (1, 2, 3): s.set(x, y, z, "end_stone_bricks")
            s.set(x, 4, z, "end_stone_brick_slab", type="bottom")
    for (x0, z0) in ((0, 0), (12, 0), (0, 12), (12, 12)):
        s.fill(x0, 1, z0, x0 + 2, 6, z0 + 2, "purpur_block")
        s.fill(x0, 7, z0, x0 + 2, 7, z0 + 2, "purpur_slab", type="bottom")
        s.set(x0 + 1, 8, z0 + 1, "end_rod", facing="up")
    for x in (6, 7, 8):
        for y in (1, 2, 3): s.rm(x, y, 14)
    for x in range(5, 10):
        for z in range(5, 10):
            if x in (5, 9) or z in (5, 9):
                for y in range(1, 5): s.set(x, y, z, "purpur_block")
    s.fill(5, 5, 5, 9, 5, 9, "end_stone_bricks")
    s.rm(7, 1, 9); s.rm(7, 2, 9)
    s.set(6, 1, 6, "chest", facing="south", type="single", waterlogged=False)
    s.set(8, 1, 6, "chest", facing="south", type="single", waterlogged=False)
    for (x, z) in ((3, 12), (11, 12)): s.set(x, 1, z, "barrel", facing="up")
    for x in (5, 9): s.set(x, 1, 13, "end_rod", facing="up")
    s.save("end_outpost.nbt")

# ───────── 14. Затонувший склеп (подземный, carve) ─────────
def crypt():
    s = S(13, 7, 13); rnd = random.Random(41)
    for x in range(13):
        for y in range(7):
            for z in range(13):
                r = rnd.random()
                s.set(x, y, z, "end_stone_bricks" if r < 0.7 else "purpur_block" if r < 0.85 else "end_stone")
    air = lambda *a: s.fill(*a, "air")
    air(2, 1, 2, 10, 4, 10); air(6, 5, 6, 6, 6, 6)
    for (x, z) in ((2, 2), (10, 2), (2, 10), (10, 10)): s.fill(x, 1, z, x, 4, z, "purpur_pillar", axis="y")
    s.set(6, 1, 6, "spawner")
    s.set(3, 1, 6, "chest", facing="east", type="single", waterlogged=False)
    s.set(9, 1, 6, "chest", facing="west", type="single", waterlogged=False)
    s.set(6, 1, 3, "chest", facing="south", type="single", waterlogged=False)
    for (x, z) in ((3, 3), (9, 3), (3, 9), (9, 9)): s.set(x, 4, z, "cobweb")
    for (x, z) in ((4, 4), (8, 4), (4, 8), (8, 8)): s.set(x, 4, z, "end_rod", facing="down")
    s.save("sunken_crypt.nbt")

# ───────── 15. Библиотека Края ─────────
def library():
    s = S(11, 8, 9)
    s.fill(0, 0, 0, 10, 0, 8, "end_stone_bricks")
    for x in range(11):
        for z in range(9):
            if x in (0, 10) or z in (0, 8):
                for y in range(1, 5):
                    win = y == 3 and z == 0 and x in (2, 4, 6, 8)
                    s.set(x, y, z, "purple_stained_glass" if win else "purpur_block")
    s.fill(0, 5, 0, 10, 5, 8, "end_stone_bricks"); s.fill(1, 6, 1, 9, 6, 7, "purpur_slab", type="bottom")
    s.rm(5, 1, 8); s.rm(5, 2, 8)
    for x in range(1, 10): s.fill(x, 1, 1, x, 2, 1, "bookshelf")
    for z in range(2, 6):
        s.fill(1, 1, z, 1, 2, z, "bookshelf"); s.fill(9, 1, z, 9, 2, z, "bookshelf")
    s.fill(4, 1, 3, 6, 1, 5, "purple_carpet")
    s.set(5, 1, 4, "enchanting_table"); s.set(3, 1, 6, "lectern", facing="south")
    s.set(9, 1, 7, "chest", facing="north", type="single", waterlogged=False)
    s.set(1, 1, 7, "chest", facing="north", type="single", waterlogged=False)
    s.set(5, 4, 4, "end_rod", facing="down")
    s.save("ender_library.nbt")

# ───────── 16. Маяк Края ─────────
def lighthouse():
    s = S(9, 26, 9); c = 4
    s.fill(0, 0, 0, 8, 0, 8, "end_stone_bricks")
    for x in range(9):
        for z in range(9):
            d = math.hypot(x - c, z - c)
            if 2.6 <= d <= 3.7:
                for y in range(1, 21):
                    if y % 6 == 0: s.set(x, y, z, "purpur_pillar", axis="y")
                    else: s.set(x, y, z, "end_stone_bricks")
            if d <= 4.4: s.set(x, 21, z, "purpur_block")
            if 3.7 < d <= 4.4: s.set(x, 22, z, "purpur_slab", type="bottom")
    for y in range(1, 21): s.set(2, y, 4, "ladder", facing="east")
    s.rm(2, 21, 4); s.rm(4, 1, 7); s.rm(4, 2, 7)
    s.set(4, 1, 3, "chest", facing="south", type="single", waterlogged=False)
    s.set(5, 22, 3, "chest", facing="south", type="single", waterlogged=False)
    s.fill(4, 22, 4, 4, 23, 4, "purpur_pillar", axis="y"); s.set(4, 24, 4, "end_rod", facing="up")
    for (x, z) in ((4, 0), (4, 8), (0, 4), (8, 4)): s.set(x, 23, z, "end_rod", facing="up")
    s.save("end_lighthouse.nbt")

# ───────── 17. Аметистовый шпиль (декор) ─────────
def spire():
    s = S(7, 14, 7)
    s.fill(0, 0, 0, 6, 0, 6, "end_stone")
    s.fill(1, 1, 1, 5, 3, 5, "amethyst_block"); s.fill(2, 4, 2, 4, 8, 4, "amethyst_block"); s.fill(3, 9, 3, 3, 12, 3, "amethyst_block")
    s.set(3, 13, 3, "amethyst_cluster", facing="up")
    for (x, z) in ((0, 0), (6, 0), (0, 6), (6, 6)): s.set(x, 1, z, "amethyst_cluster", facing="up")
    for (x, z) in ((1, 3), (5, 3), (3, 1), (3, 5)): s.set(x, 2, z, "purple_stained_glass")
    s.save("crystal_spire.nbt")

# ───────── 18. Тотем дракона (декор) ─────────
def totem():
    s = S(7, 21, 7)
    s.fill(0, 0, 0, 6, 0, 6, "end_stone_bricks"); s.fill(1, 1, 1, 5, 1, 5, "purpur_block"); s.fill(2, 2, 2, 4, 2, 4, "obsidian")
    s.fill(3, 3, 3, 3, 15, 3, "purpur_pillar", axis="y")
    for y in (5, 9, 13): s.set(3, y, 3, "obsidian")
    s.fill(0, 12, 3, 6, 12, 3, "obsidian"); s.set(0, 13, 3, "crying_obsidian"); s.set(6, 13, 3, "crying_obsidian")
    s.fill(2, 16, 2, 4, 18, 4, "obsidian")
    s.set(2, 17, 4, "crying_obsidian"); s.set(4, 17, 4, "crying_obsidian")
    s.set(3, 19, 3, "dragon_head", rotation=0)
    s.save("dragon_totem.nbt")

if __name__ == "__main__":
    ship(); tower(); dungeon(); shrine()
    spawn_gate(); spawn_pylon(); spawn_hut(); end_pillar(); watchtower(); obelisk(); ruined_arch()
    main_temple(); outpost(); crypt(); library(); lighthouse(); spire(); totem()
