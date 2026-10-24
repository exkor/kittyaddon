# KittyAddon

Client-side Fabric mod for Hypixel SkyBlock (Minecraft 26.1.2). Purely visual: no automation.

- Tiered rare drop animations (rare → RNGesus) with real odds, item popup and live price
- Pet drops tiered per rarity, Rare Crops (Harvest Feast, Cropie, ...) on a per-crop scale
- CS:GO style case opening that hides dungeon reward chests until the reel lands
- Click GUI (Right Shift) with draggable category panels, accent colors / rainbow, watermark and ArrayList HUD

## Building

```
./gradlew build        # jar in build/libs/
./gradlew runClient    # dev client
```

## Drop data

`scripts/gen_drop_chances.py` regenerates `drop_chances.json` and `dungeon_loot.json` from the
NotEnoughUpdates repo and the Hypixel SkyBlock wiki. Rerun after big SkyBlock updates.

## Commands

- `/kittyaddon` or `/kittyaddon config` - click GUI, same as Right Shift (saved to `config/kittyaddon.json`)
- `/kittyaddon drops [all]` - rare drop history (`config/kittyaddon/drops.jsonl`)
- `/kittyaddon testdrop [tier] [item]` - preview a drop animation
- `/kittyaddon testcase [floor item]` - preview a dungeon case opening
- `/kittyaddon simulate <chat line>` - run a fake chat message through drop detection (`&` for colors)
