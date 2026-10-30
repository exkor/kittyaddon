# KittyAddon

Client-side Fabric mod for Hypixel SkyBlock (Minecraft 26.3 and 26.2). Purely visual: no automation.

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
- Kitty: a pixel-art cat on the HUD. It blinks, wanders around, chases butterflies, sleeps when you're AFK, hops
  with hearts on rare drops and goes wild on crazy rare / RNGesus drops (batting the item around, then sitting on it),
  cheers when your slayer boss dies, stares at it during the fight, hides when you're low and sulks when a drop is
  very overdue. Drops, kills and catches feed it and give XP: levels (up to 20) unlock coats (tabby, calico,
  tuxedo, Siamese, rainbow) and hats (bow, wizard, witch); a RNGesus drop unlocks a crown and a Necron drop a
  Necron helmet. Click it with chat open to pet it, drag it to move it. It also rides the case in case openings.
  `/kittyaddon kitty` opens its stats and wardrobe
- Kitty theme for the click GUI (pastel panels with cat ears, paw print toggles) and a paw print cursor
- Kitty styles (Kitty module settings): a cat-shaped case (face, whiskers, collar bell lock, fish key, cat-eared
  reel cards), paw print trails with a yarn-spelled title for drop animations, and a sound pack of meows, purrs
  and yowls for drops and case openings
- China hat (Render tab): a cone over your head in third person, solid or wireframe, any color (color picker) or
  rainbow, with opacity, size, height, smoothness and spin settings; optionally on other players (only you see it)
- Garden: farming HUD (crops/h from your tool's counter, blocks/s, coins/h, Farming XP/h, a session that pauses
  when you stop), pest alerts with the plot, pests alive and where, pest outlines and an arrow to the nearest one,
  a visitor offer panel (bazaar cost, rewards, coins per copper, accept/skip), and Jacob's contests (next contest
  and crops, live medal progress, a heads-up a minute before a contest for your crop) using EliteBot's data
- Character cosmetics (Render tab, only you see them): halo, cat ears, wings (feather / fairy), a particle trail,
  an aura ring at your feet and a custom cape (solid, gradient, rainbow, kitty paws), each with its own color or
  rainbow; the halo and aura flare on rare drops
- World tab (client-side): sky and fog tint, fullbright, weather override (clear / rain / thunder) and a time changer
- Settings menu (Right Shift): columns of feature cards with switches, dropdowns, sliders, color pickers and search,
  adapted from FishMod's /fm menu. The old draggable panels are still there (Client > ClickGUI > Style, or the Panels button)
- Mining, Rift, Kuudra, Diana and Garden columns adapted from FishMod (Crystal Nucleus boxes, mineshaft pity, fossil
  solver, commissions, Rift helpers, Kuudra splits/supplies/build, Diana burrow guessing and rare mobs, visitor
  shopping list, crop milestones and more). Move their HUDs with Edit HUD in the menu
- Slayer profit tracker: bosses, quest costs, drop value and profit per hour (`/kittyaddon slayer reset`)
- Accent colors / rainbow, watermark and ArrayList HUD

## Requirements

Fabric API and Fabric Language Kotlin for your Minecraft version.

## Building

```
./gradlew build                 # 26.3 jar in build/libs/
./gradlew build -Pmc=26.2       # 26.2 jar
./gradlew runClient [-Pmc=26.2] # dev client (26.2 runs in run-26.2/)
```

Each Minecraft version's dependencies are in `versions/<mc>.properties`. The few classes that differ between
versions (`compat/Mc` and the sky and clock mixins) live in `src/mc/<mc>/`; everything else is shared.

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
- `/kittyaddon farming reset` - start a new farming session
- `/kittyaddon kitty` - your cat's stats and wardrobe (`config/kittyaddon/kitty.json`)
- `/kittyaddon kitty name <name>` - name your cat
- `/kittyaddon kitty <mood>` - preview a mood: happy, wild, pet, sleep, scared, sad, walk, butterfly, hungry, levelup
- `/kittyaddon testdrop [tier] [item]` - preview a drop animation
- `/kittyaddon testcatch [double] [sea creature]` - preview a rare sea creature alert
- `/kittyaddon testcase [floor item]` - preview a case opening (F1-F7, M1-M7, or K1-K5 for Kuudra)
- `/kittyaddon simulate <chat line>` - run a fake chat message through drop detection (`&` for colors)

## Credits

The settings menu, its renderer and the Mining, Rift, Kuudra, Diana and Garden features are adapted from [FishMod](https://github.com/Redfish247/FishModDungeons) (CC0 1.0).
The Inter font is under the SIL Open Font License (`assets/kittyaddon/fonts/Inter-OFL.txt`).
