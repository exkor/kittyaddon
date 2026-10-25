#!/usr/bin/env python3
"""Builds src/main/resources/assets/kittyaddon/drop_chances.json (and dungeon_loot.json) from the
NotEnoughUpdates item repo and the Hypixel SkyBlock wiki.

Maps each droppable item's display name (as it appears in chat) to how rare it is, plus what the item
looks like (its vanilla item model and, for custom player heads, the skin texture):
  - "chance": best base drop chance in percent. Mob drops come from the NEU drop tables; dyes that
    don't drop from mobs (mining, fishing, dice, ...) come from their wiki pages.
  - "crop": true for Rare Crops (Cropie, Harvest Feast crops like Aggourdian, ...), whose "chance" is per
    crop broken rather than per kill, from the wiki.
  - "slayer": {"Revenant Horror V": 0.0136, ...} per-boss drop chance for slayer drops, for the overdue tracker.
  - "slayerMeter": {"Revenant Horror": 3674250} slayer RNG meter XP needed for the drop, per slayer.
  - "chest": best per-chest chance for Kuudra paid chest loot (from the wiki's Kuudra/Loot tables).
  - "meter": lowest RNG meter score across Catacombs floors, for dungeon chest loot. Chest odds depend
    on chest type and score so there's no single chance, but Hypixel scales the meter score by rarity.

Rerun after big SkyBlock updates:

    python3 scripts/gen_drop_chances.py [path/to/NotEnoughUpdates-REPO]
"""
import io
import json
import re
import sys
import tarfile
import urllib.parse
import urllib.request
from pathlib import Path

REPO_TARBALL = "https://codeload.github.com/NotEnoughUpdates/NotEnoughUpdates-REPO/tar.gz/refs/heads/master"
WIKI_API = "https://hypixelskyblock.minecraft.wiki/api.php"
USER_AGENT = "kittyaddon-datagen/1.0"
ASSETS = Path(__file__).resolve().parent.parent / "src/main/resources/assets/kittyaddon"
OUTPUT = ASSETS / "drop_chances.json"
# Per-floor dungeon chest loot pools ({"M7": {"Necron's Handle": 231566, ...}}) for the case opening reel
LOOT_OUTPUT = ASSETS / "dungeon_loot.json"
# Kuudra paid chest loot per tier ({"K5": {"Hellstorm Wand": 0.1, ...}}, chance per chest in percent)
KUUDRA_OUTPUT = ASSETS / "kuudra_loot.json"
KUUDRA_TIERS = ["Basic", "Hot", "Burning", "Fiery", "Infernal"]
# Item display name to SkyBlock id, for pricing chest contents listed by name (Croesus chest lore)
IDS_OUTPUT = ASSETS / "item_ids.json"
# Sea creatures: catch message, rarity, icon and drops, for fishing alerts and the overdue tracker
SEA_OUTPUT = ASSETS / "sea_creatures.json"
# Trophy fish: name to id and per-tier icons, for the trophy fish tracker
TROPHY_OUTPUT = ASSETS / "trophy_fish.json"
TROPHY_TIERS = ["BRONZE", "SILVER", "GOLD", "DIAMOND"]
SEA_CREATURES_URL = "https://raw.githubusercontent.com/hannibal002/SkyHanni-REPO/main/constants/SeaCreatures.json"
SLAYER_BOSS = re.compile(r"^(Revenant Horror|Tarantula Broodfather|Sven Packmaster|Voidgloom Seraph|Inferno Demonlord|"
                         r"Riftstalker Bloodfiend) [IVX]+$")

FORMAT_CODE = re.compile("§.")
PERCENT = re.compile(r"([0-9]*\.?[0-9]+)\s*%")
ITEM_MODEL = re.compile(r'ItemModel:"([^"]+)"')
TEXTURE = re.compile(r'textures:\[0:\{[^}]*Value:"([^"]+)"')
ENCHANTMENTS = re.compile(r"enchantments:\{(\w+):(\d+)")
WIKI_CHANCE = re.compile(r"\{\{Chance\|\s*([0-9]*\.?[0-9]+)\s*%")
WIKI_CHANCE_FULL = re.compile(r"\{\{Chance\|\s*([0-9]*\.?[0-9]+)\s*%([^}]*)\}\}")
WIKI_SLOT = re.compile(r"\{\{Slot\|([^}|]+)")
# Listed as Rare Crops but only found in the Greenhouse, not from breaking crops
NOT_CROP_DROPS = {"Ethereal Vine"}
ROMAN = ["", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"]
LOWERCASE_WORDS = {"of", "the"}
# NEU attribute shard ids to their bazaar ids, filled in by main()
SHARD_IDS = {}
PET_RARITIES = ["COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC"]


def shard_ids(attribute_shards):
    """NEU id ("ATTRIBUTE_SHARD_MENDING;1") to bazaar id ("SHARD_KRAKEN") for attribute shards."""
    return {a["internalName"]: a["bazaarName"] for a in attribute_shards.get("attributes", [])
            if "internalName" in a and "bazaarName" in a}


def load_repo(repo):
    """Returns (items by id, rngscore constants, attribute shard bazaar ids, trophy fish ids)."""
    items = {}
    if repo:
        for path in Path(repo, "items").glob("*.json"):
            items[path.stem] = json.loads(path.read_text(encoding="utf-8"))
        rngscore = json.loads(Path(repo, "constants/rngscore.json").read_text(encoding="utf-8"))
        shards = json.loads(Path(repo, "constants/attribute_shards.json").read_text(encoding="utf-8"))
        trophy = json.loads(Path(repo, "constants/trophyfish.json").read_text(encoding="utf-8"))
        return items, rngscore, shard_ids(shards), list(trophy)

    print("Downloading NEU repo...", file=sys.stderr)
    with urllib.request.urlopen(REPO_TARBALL) as response:
        data = response.read()
    rngscore = {}
    shards = {}
    trophy = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as tar:
        for member in tar:
            parts = member.name.split("/")
            if not member.isfile() or len(parts) != 3:
                continue
            if parts[1] == "items" and parts[2].endswith(".json"):
                items[parts[2][:-5]] = json.load(tar.extractfile(member))
            elif parts[1] == "constants" and parts[2] == "rngscore.json":
                rngscore = json.load(tar.extractfile(member))
            elif parts[1] == "constants" and parts[2] == "attribute_shards.json":
                shards = json.load(tar.extractfile(member))
            elif parts[1] == "constants" and parts[2] == "trophyfish.json":
                trophy = json.load(tar.extractfile(member))
    return items, rngscore, shard_ids(shards), list(trophy)


def fetch_wiki_pages(titles):
    """Returns {requested title: wikitext} for the pages that exist, following redirects."""
    pages = {}
    titles = list(titles)
    for start in range(0, len(titles), 50):
        batch = titles[start:start + 50]
        query = urllib.parse.urlencode({
            "action": "query", "prop": "revisions", "rvprop": "content", "rvslots": "main",
            "redirects": 1, "format": "json", "formatversion": 2, "titles": "|".join(batch),
        })
        request = urllib.request.Request(f"{WIKI_API}?{query}", headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request) as response:
            result = json.load(response)["query"]

        # Map each requested title through normalization and redirects to the final page title
        aliases = {t: t for t in batch}
        for step in ("normalized", "redirects"):
            for entry in result.get(step, []):
                for original, current in aliases.items():
                    if current == entry["from"]:
                        aliases[original] = entry["to"]
        content = {
            page["title"]: page["revisions"][0]["slots"]["main"]["content"]
            for page in result.get("pages", []) if "revisions" in page
        }
        for original, final in aliases.items():
            if final in content:
                pages[original] = content[final]
    return pages


def parse_chance(raw):
    text = FORMAT_CODE.sub("", str(raw))
    # "5% per Hit" is a per-hit roll, not an odds-per-kill figure
    if "per hit" in text.lower():
        return None
    match = PERCENT.search(text)
    return float(match.group(1)) if match else None


def display_names(item):
    """Names the item can show up as in chat. Every enchanted book is just "Enchanted Book" in the
    repo, so books are keyed by their enchantment instead, e.g. "Smite VI" and "Enchanted Book (Smite VI)".
    Pets get a rarity-specific key too ("LEGENDARY Ender Dragon"), matching "PET DROP! LEGENDARY Ender Dragon",
    since each rarity has its own odds."""
    raw = FORMAT_CODE.sub("", item.get("displayname", "")).strip()
    name = re.sub(r"^\[Lvl \{LVL\}\]\s*", "", raw)
    if name != raw:
        rarity = item.get("internalname", "").rpartition(";")[2]
        if rarity.isdigit() and int(rarity) < len(PET_RARITIES):
            return [name, f"{PET_RARITIES[int(rarity)]} {name}"]
        return [name]
    if name != "Enchanted Book":
        return [name] if name else []

    enchant = ENCHANTMENTS.search(item.get("nbttag", ""))
    if not enchant:
        return []
    words = enchant.group(1).removeprefix("ultimate_").split("_")
    title = " ".join(w if i and w in LOWERCASE_WORDS else w.capitalize() for i, w in enumerate(words))
    level = int(enchant.group(2))
    book = f"{title} {ROMAN[level] if level < len(ROMAN) else level}"
    return [book, f"Enchanted Book ({book})"]


# 1.8 item ids with damage values that were split into separate items ("the flattening")
LEGACY_ITEMS = {
    "skull": ["skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head", "dragon_head"],
    "dye": ["ink_sac", "red_dye", "green_dye", "cocoa_beans", "lapis_lazuli", "purple_dye", "cyan_dye",
            "light_gray_dye", "gray_dye", "pink_dye", "lime_dye", "yellow_dye", "light_blue_dye", "magenta_dye",
            "orange_dye", "bone_meal"],
    "red_flower": ["poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip", "orange_tulip", "white_tulip",
                   "pink_tulip", "oxeye_daisy"],
    "double_plant": ["sunflower", "lilac", "tall_grass", "large_fern", "rose_bush", "peony"],
}
LEATHER_COLOR = re.compile(r"\bcolor:(\d+)")
LEGACY_RENAMES = {"yellow_flower": "dandelion", "deadbush": "dead_bush", "fireworks": "firework_rocket",
                  "speckled_melon": "glistering_melon_slice", "reeds": "sugar_cane", "melon": "melon_slice",
                  "web": "cobweb", "golden_rail": "powered_rail", "boat": "oak_boat", "snow_ball": "snowball"}


def legacy_item(item):
    """The item's own base item (e.g. Dark Claymore is a stone sword), translated from 1.8 ids to modern ones."""
    name = item.get("itemid", "minecraft:paper").removeprefix("minecraft:")
    damage = item.get("damage") or 0
    if name in LEGACY_ITEMS:
        variants = LEGACY_ITEMS[name]
        name = variants[damage] if 0 <= damage < len(variants) else variants[0]
    return "minecraft:" + LEGACY_RENAMES.get(name, name)


def visuals(item):
    """How to draw the item: "item" is a vanilla item to show, "model" is Hypixel's own item model (from their
    server resource pack) when the item has one, used in game when that pack is loaded."""
    nbt = item.get("nbttag", "")
    model = ITEM_MODEL.search(nbt)
    texture = TEXTURE.search(nbt)
    # "id" is the SkyBlock item id, used to look up live prices in game
    item_id = item.get("internalname", "")
    result = {"id": SHARD_IDS.get(item_id, item_id)}
    if model and not model.group(1).startswith("minecraft:"):
        result["item"] = legacy_item(item)
        result["model"] = model.group(1)
    else:
        result["item"] = model.group(1) if model else legacy_item(item)
    if texture and result["item"] == "minecraft:player_head":
        result["texture"] = texture.group(1)
    color = LEATHER_COLOR.search(nbt)
    if color and result["item"].startswith("minecraft:leather_"):
        result["color"] = int(color.group(1))
    return result


def add_wiki_dyes(items, chances):
    """Most dyes don't come from mobs, so their odds aren't in the NEU drop tables. Use their wiki pages.
    Dyes without a chance on the wiki (shop or event rewards) aren't drops and are left out."""
    missing = {}
    for item_id, item in items.items():
        if item_id.startswith("DYE_"):
            for name in display_names(item):
                if name not in chances:
                    missing[name] = item
    if not missing:
        return

    print(f"Fetching {len(missing)} dye pages from the wiki...", file=sys.stderr)
    try:
        pages = fetch_wiki_pages(missing)
    except Exception as e:
        print(f"Wiki unavailable, skipping dyes: {e}", file=sys.stderr)
        return
    for name, item in missing.items():
        found = [float(c) for c in WIKI_CHANCE.findall(pages.get(name, ""))]
        if found:
            chances[name] = {"chance": max(found), **visuals(item)}


def crop_chance(wikitext):
    """Per-crop chance from a rare crop's wiki page. Only the farming part counts (not Greenhouse bounties or
    mob drops). Chances tagged "crops" are per crop broken; with armor piece tiers we take the best (4/4)."""
    start = wikitext.find("== Obtaining")
    if start < 0:
        return None
    section = wikitext[start:]
    end = section.find("\n== ", 4)
    section = section[:end] if end > 0 else section
    farming = section.find("=== Farming")
    if farming >= 0:
        section = section[farming:]
        next_sub = section.find("\n===", 4)
        section = section[:next_sub] if next_sub > 0 else section

    found = [(float(c), params) for c, params in WIKI_CHANCE_FULL.findall(section)]
    per_crop = [c for c, params in found if "crop" in params and c > 0]
    if per_crop:
        return max(per_crop)
    positive = [c for c, _ in found if c > 0]
    return positive[0] if positive else None


def add_rare_crops(items, chances):
    """Rare Crops (farming drops) aren't in the NEU drop tables; their per-crop odds come from the wiki."""
    by_name = {}
    for item in items.values():
        for name in display_names(item):
            by_name.setdefault(name, item)

    try:
        listing = fetch_wiki_pages(["Rare Crops"]).get("Rare Crops", "")
        names = sorted(set(WIKI_SLOT.findall(listing)) - NOT_CROP_DROPS)
        print(f"Fetching {len(names)} rare crop pages from the wiki...", file=sys.stderr)
        pages = fetch_wiki_pages(names)
    except Exception as e:
        print(f"Wiki unavailable, skipping rare crops: {e}", file=sys.stderr)
        return

    for name in names:
        chance = crop_chance(pages.get(name, ""))
        item = by_name.get(name)
        if chance is None or item is None:
            print(f"  no crop data for {name}", file=sys.stderr)
            continue
        # Crop odds replace any mob drop odds: the chat message for these is a CROP! message
        entry = chances.setdefault(name, visuals(item))
        entry.update(chance=chance, crop=True)


def add_kuudra_loot(items, chances):
    """Kuudra paid chest loot per tier from the wiki's Kuudra/Loot tables. Returns {"K1".."K5": {name: chance}}
    and adds any items missing from the drop table so they have icons, ids and a per-chest chance."""
    try:
        wikitext = fetch_wiki_pages(["Kuudra/Loot"]).get("Kuudra/Loot", "")
    except Exception as e:
        print(f"Wiki unavailable, skipping Kuudra loot: {e}", file=sys.stderr)
        return {}
    by_name = {}
    for item in items.values():
        for name in display_names(item):
            by_name.setdefault(name, item)

    pools = {}
    tabs = re.split(r"\|-\|\s*(\w+)\s*=", wikitext)
    for k in range(1, len(tabs) - 1, 2):
        if tabs[k] not in KUUDRA_TIERS:
            continue
        pool = {}
        rows = re.findall(r"\{\{Slot\|([^}|]+)[^\n]*\n(?:[^\n]*\n){1,3}?\|\s*\{\{Chance\|([0-9.]+)%", tabs[k + 1])
        for raw, chance in rows:
            name = raw.split(",")[0].strip()
            if "Essence" in name:
                continue
            # The wiki lists books without a level; Kuudra's are level I
            book = re.fullmatch(r"Enchanted Book \((.+)\)", name)
            if book:
                name = f"Enchanted Book ({book.group(1)} I)"
            item = by_name.get(name)
            if item is None:
                continue
            pool[name] = max(float(chance), pool.get(name, 0.0))
            entry = chances.setdefault(name, visuals(item))
            entry["chest"] = max(float(chance), entry.get("chest", 0.0))
            if book:
                chances.setdefault(name.removeprefix("Enchanted Book (").removesuffix(")"), entry)
        pools[f"K{KUUDRA_TIERS.index(tabs[k]) + 1}"] = dict(sorted(pool.items(), key=lambda e: -e[1]))
    print(f"Kuudra loot: {', '.join(f'{t} {len(p)}' for t, p in pools.items())}", file=sys.stderr)
    return pools


def add_slayer_meter(items, rngscore, chances):
    for slayer, goals in rngscore.get("slayer", {}).items():
        for item_id, goal in goals.items():
            item = items.get(item_id)
            for name in display_names(item) if item else []:
                if name in chances:
                    chances[name].setdefault("slayerMeter", {})[slayer] = goal


def add_dungeon_loot(items, rngscore, chances):
    for floor in rngscore.get("catacombs", {}).values():
        for item_id, score in floor.items():
            item = items.get(item_id)
            if item is None:
                continue
            for name in display_names(item):
                entry = chances.setdefault(name, visuals(item))
                entry["meter"] = min(score, entry.get("meter", score))


def item_ids(items, shards):
    """Display name to id for every item. Ultimate books show as "Ultimate Wise I" in game but are keyed
    without the prefix, so both forms are added. Attribute shards use their bazaar id ("SHARD_KRAKEN")."""
    ids = {}
    for item_id, item in sorted(items.items()):
        for name in display_names(item):
            ids.setdefault(name, shards.get(item_id, item_id))
            if item_id.startswith("ULTIMATE_") and not name.startswith("Enchanted Book ("):
                ids.setdefault("Ultimate " + name, item_id)
    return ids


def sea_creatures(items, chances):
    """Sea creatures from SkyHanni's repo (catch messages, rarity) joined with NEU's *_SC items (head icon and
    drop table). Their rare drops (under 10%) are listed per creature for the overdue tracker."""
    print("Downloading SkyHanni sea creatures...", file=sys.stderr)
    request = urllib.request.Request(SEA_CREATURES_URL, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request) as response:
        groups = json.load(response)

    neu = {}
    for item_id, item in items.items():
        if item_id.endswith("_SC"):
            neu[FORMAT_CODE.sub("", item.get("displayname", "")).removesuffix(" (Sea Creature)").strip()] = item

    creatures = {}
    for category, group in groups.items():
        for name, creature in group.get("sea_creatures", {}).items():
            if "chat_message" not in creature:
                continue
            entry = {"message": creature["chat_message"], "rarity": creature.get("rarity", "COMMON"),
                     "rare": bool(creature.get("rare")), "category": category}
            item = neu.get(name)
            if item:
                look = visuals(item)
                entry.update({k: v for k, v in look.items() if k in ("item", "model", "texture")})
                drops = {}
                for recipe in item.get("recipes") or []:
                    for drop in recipe.get("drops", []) if recipe.get("type") == "drops" else []:
                        chance = parse_chance(drop.get("chance"))
                        dropped = items.get(drop["id"].split(":")[0])
                        names = display_names(dropped) if dropped else []
                        if chance is not None and chance < 10 and names and names[0] in chances:
                            drops[names[0]] = max(chance, drops.get(names[0], 0.0))
                if drops:
                    entry["drops"] = dict(sorted(drops.items(), key=lambda e: e[1]))
            else:
                print(f"  no NEU item for sea creature {name}", file=sys.stderr)
            creatures[name] = entry
    print(f"Sea creatures: {len(creatures)}", file=sys.stderr)
    return creatures


def trophy_fish(items, trophy_ids):
    """Each trophy fish ("Lavahorse") with its id and an icon per tier."""
    fish = {}
    for fish_id in trophy_ids:
        tiers = {}
        name = None
        for tier in TROPHY_TIERS:
            item = items.get(f"{fish_id}_{tier}")
            if item is None:
                continue
            name = FORMAT_CODE.sub("", item.get("displayname", "")).removesuffix(tier).strip()
            look = visuals(item)
            tiers[tier] = {k: v for k, v in look.items() if k in ("item", "model", "texture")}
            # Trophy fish are paper with Hypixel's model; without their resource pack, a fish looks better
            if tiers[tier]["item"] == "minecraft:paper":
                tiers[tier]["item"] = "minecraft:tropical_fish"
        if name and tiers:
            fish[name] = {"id": fish_id, "tiers": tiers}
    print(f"Trophy fish: {len(fish)}", file=sys.stderr)
    return fish


def main():
    items, rngscore, shards, trophy_ids = load_repo(sys.argv[1] if len(sys.argv) > 1 else None)
    SHARD_IDS.update(shards)
    chances = {}

    slayer_sources = {}
    for mob in items.values():
        for recipe in mob.get("recipes") or []:
            if recipe.get("type") != "drops":
                continue
            boss = FORMAT_CODE.sub("", recipe.get("name", "")).strip()
            for drop in recipe.get("drops", []):
                chance = parse_chance(drop.get("chance"))
                item = items.get(drop["id"].split(":")[0])
                if chance is None or item is None:
                    continue
                for name in display_names(item):
                    if chance > chances.get(name, {}).get("chance", 0.0):
                        chances[name] = {"chance": chance, **visuals(item)}
                    if SLAYER_BOSS.match(boss):
                        sources = slayer_sources.setdefault(name, {})
                        sources[boss] = max(chance, sources.get(boss, 0.0))
    for name, sources in slayer_sources.items():
        if name in chances:
            chances[name]["slayer"] = dict(sorted(sources.items()))

    add_wiki_dyes(items, chances)
    add_rare_crops(items, chances)
    add_dungeon_loot(items, rngscore, chances)
    add_slayer_meter(items, rngscore, chances)
    kuudra = add_kuudra_loot(items, chances)

    try:
        creatures = sea_creatures(items, chances)
    except Exception as e:
        print(f"SkyHanni repo unavailable, keeping old sea creatures: {e}", file=sys.stderr)
        creatures = None

    loot = {}
    for floor, pool in rngscore.get("catacombs", {}).items():
        names = {}
        for item_id, score in pool.items():
            item = items.get(item_id)
            found = display_names(item) if item else []
            if found:
                names[found[0]] = score
        loot[floor] = dict(sorted(names.items(), key=lambda entry: entry[1]))

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    LOOT_OUTPUT.write_text(json.dumps(loot, indent="\t", ensure_ascii=False) + "\n", encoding="utf-8")
    KUUDRA_OUTPUT.write_text(json.dumps(kuudra, indent="\t", ensure_ascii=False) + "\n", encoding="utf-8")
    OUTPUT.write_text(json.dumps(dict(sorted(chances.items())), indent="\t", ensure_ascii=False) + "\n", encoding="utf-8")
    # Compact: thousands of entries only looked up by name
    IDS_OUTPUT.write_text(json.dumps(item_ids(items, shards), ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    TROPHY_OUTPUT.write_text(json.dumps(trophy_fish(items, trophy_ids), indent="\t", ensure_ascii=False) + "\n", encoding="utf-8")
    if creatures is not None:
        SEA_OUTPUT.write_text(json.dumps(creatures, indent="\t", ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Wrote {len(chances)} items to {OUTPUT}", file=sys.stderr)


if __name__ == "__main__":
    main()
