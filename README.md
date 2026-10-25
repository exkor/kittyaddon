# KittyAddon

Client-side Fabric mod for Hypixel SkyBlock (Minecraft 26.1.2). Purely visual: no automation.

- Tiered rare drop animations (rare → RNGesus) with real odds, item popup and live price
- Pet drops tiered per rarity, Rare Crops (Harvest Feast, Cropie, ...) on a per-crop scale
- CS:GO style case opening that hides dungeon reward chests until the reel lands
- Kuudra paid chests and chests claimed at Croesus get the case opening too
- Drop inventory screen (`/kittyaddon drops`) and an overdue tracker for slayer, dungeon, Kuudra and crop drops
- Slayer: boss spawn/kill alerts with kill timer, kill time stats (`/kittyaddon kills`), RNG meter progress HUD
  with a case opening when it pays out, boss and miniboss highlight plus miniboss alerts, and a per-slayer drop
  collection (`/kittyaddon slayers`)
- Click GUI (Right Shift) with draggable category panels, accent colors / rainbow, watermark and ArrayList HUD

## Building

```
./gradlew build        # jar in build/libs/
./gradlew runClient    # dev client
```

## Drop data

`scripts/gen_drop_chances.py` regenerates `drop_chances.json`, `dungeon_loot.json` and `kuudra_loot.json` from the
NotEnoughUpdates repo and the Hypixel SkyBlock wiki. Rerun after big SkyBlock updates.

## Commands

- `/kittyaddon` or `/kittyaddon config` - click GUI, same as Right Shift (saved to `config/kittyaddon.json`)
- `/kittyaddon drops` - drop inventory screen (`drops chat` / `drops all` print it in chat; log in `config/kittyaddon/drops.jsonl`)
- `/kittyaddon slayers` - slayer drop collection
- `/kittyaddon kills` - slayer kill time stats
- `/kittyaddon overdue` - attempts since each rare drop vs. its odds (`config/kittyaddon/tracker.json`)
- `/kittyaddon testdrop [tier] [item]` - preview a drop animation
- `/kittyaddon testcase [floor item]` - preview a case opening (F1-F7, M1-M7, or K1-K5 for Kuudra)
- `/kittyaddon simulate <chat line>` - run a fake chat message through drop detection (`&` for colors)
