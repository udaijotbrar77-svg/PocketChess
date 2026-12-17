# OP Loot (Fabric, Minecraft 1.21.11)

`/oploot` gives you 23 full shulker boxes (27 slots each):
- Yellow: enchanted golden apples (27 stacks of 64)
- Orange: golden apples (27 stacks of 64)
- Red: 27 Strength II potions
- Light blue: 27 Speed II potions
- Pink: 27 Fire Resistance potions
- Black (x4): 27 netherite helmets / 27 chestplates / 27 leggings / 27 boots, all maxed
- Gray (x3): 27 netherite swords / 27 pickaxes / 27 axes, maxed
- Blue: 27 maxed shields
- White: cobwebs (27 stacks of 64)
- Purple: 27 Density V maces
- Magenta: 27 Breach IV maces (vanilla won't allow both enchants on one mace)
- Cyan: 27 Riptide III tridents (Impaling V, Unbreaking III, Mending)
- Light gray: 27 elytras (Unbreaking III, Mending)
- Green: 27 stacks of 64 firework rockets (flight duration 1)
- Lime: 27 stacks of 64 breeze rods
- Brown: 27 totems of undying
- Green (second): 27 stacks of 16 ender pearls
- Gray (second set): 27 netherite spears (Lunge III, Sharpness V, Fire Aspect II, Looting III, Unbreaking III, Mending)

Needs op / permission level 2 (singleplayer: cheats on).

## Build
1. Confirm versions in gradle.properties at https://fabricmc.net/develop (pick 1.21.11).
2. Add the Gradle wrapper (copy gradlew, gradlew.bat and the gradle/ folder from the Fabric template, or run `gradle wrapper`).
3. `./gradlew build` -> jar in build/libs/ (use the one without -sources). Drop in mods/ with Fabric API.

## If it doesn't compile
- `.requires(...)` line: permission checks changed in 1.21.9+. If it errors, check the Yarn name for the "gamemasters" permission check, or temporarily remove the `.requires(...)` line (then anyone can run it).
- Enchantment/potion constant names follow Yarn; if one is missing, autocomplete in `Enchantments.` / `Potions.`.
