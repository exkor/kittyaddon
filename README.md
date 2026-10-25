# KittyAddon

Client-side Fabric mod for Hypixel SkyBlock (Minecraft 26.1.2). Purely visual: no automation.

- Tiered rare drop animations (rare → RNGesus) with real odds, item popup and live price
- Pet drops tiered per rarity, Rare Crops (Harvest Feast, Cropie, ...) on a per-crop scale
- CS:GO style case opening that hides dungeon reward chests until the reel lands
- Kuudra paid chests and chests claimed at Croesus get the case opening too
- Chest profit panel next to dungeon and Kuudra reward chests (live prices minus coins / Dungeon Chest Key /
  Kuudra key cost), and in the Croesus menu for every chest with the most profitable one outlined
- Fishing: drop animation with the creature's head for rare sea creatures (Lord Jawbus, Thunder, ...), double
  hooks, catches since your last one, and their rare drops in the overdue tracker (`/kittyaddon fishing`)
- Trophy fish: animation for Gold and Diamond catches, and a collection screen with every tier and Hypixel's
  Gold (100) / Diamond (600) pity per fish (`/kittyaddon trophy`)
- Slayer boss helper: Voidgloom hits, beacon warning + landed countdown and Nukekubi heads; Inferno Demonlord
  attunement with which dagger to use (boss outlined in the attunement color); Riftstalker twinclaws, steak and ichor
- Drop inventory screen (`/kittyaddon drops`) and an overdue tracker for slayer, dungeon, Kuudra and crop drops
- Slayer: boss spawn/kill alerts with kill timer, kill time stats (`/kittyaddon kills`), RNG meter progress HUD
  with a case opening when it pays out, boss and miniboss highlight plus miniboss alerts, and a per-slayer drop
  collection (`/kittyaddon slayers`)
- Kitty: a pixel-art cat on the HUD that blinks, swishes its tail, sleeps when you're AFK, hops with hearts on rare
  drops and goes wild on crazy rare / RNGesus drops. Click it with chat open to pet it. Coat, corner and size in the
  click GUI
- Click GUI (Right Shift) with draggable category panels, accent colors / rainbow, watermark and ArrayList HUD

## Building

```
./gradlew build        # jar in build/libs/
./gradlew runClient    # dev client
```

## Drop data

`scripts/gen_drop_chances.py` regenerates `drop_chances.json`, `dungeon_loot.json`, `kuudra_loot.json`,
`item_ids.json`, `sea_creatures.json` and `trophy_fish.json` from the NotEnoughUpdates repo, the Hypixel SkyBlock wiki and SkyHanni's
repo (sea creature catch messages). Rerun after big SkyBlock updates.

## Commands

- `/kittyaddon` or `/kittyaddon config` - click GUI, same as Right Shift (saved to `config/kittyaddon.json`)
- `/kittyaddon drops` - drop inventory screen (`drops chat` / `drops all` print it in chat; log in `config/kittyaddon/drops.jsonl`)
- `/kittyaddon slayers` - slayer drop collection
- `/kittyaddon kills` - slayer kill time stats
- `/kittyaddon overdue` - attempts since each rare drop vs. its odds (`config/kittyaddon/tracker.json`)
- `/kittyaddon fishing` - sea creatures caught, and catches since each rare one
- `/kittyaddon trophy` - trophy fish collection and pity (`config/kittyaddon/trophy.json`)
- `/kittyaddon kitty <happy|wild|pet|sleep>` - preview the cat's moods
- `/kittyaddon testdrop [tier] [item]` - preview a drop animation
- `/kittyaddon testcatch [double] [sea creature]` - preview a rare sea creature alert
- `/kittyaddon testcase [floor item]` - preview a case opening (F1-F7, M1-M7, or K1-K5 for Kuudra)
- `/kittyaddon simulate <chat line>` - run a fake chat message through drop detection (`&` for colors)
