# 3.0.0 — new EMC engine (all versions: 1.16.5 Forge, 1.20.1 Forge, 1.21.1 NeoForge)

The whole value calculation was rewritten. Every version now uses the same engine
(`com.dklyntly.autoemc.core`), so all three behave the same way.

## ProjectE Integration values
- **Crops and seeds no longer all priced at 16.** The bundled defaults carried Pam's HarvestCraft's
  `#forge:crops=16` and `#forge:seeds=16`. ProjectE Integration removed those in 8.1.2 because they leaked onto
  other mods' crops and seeds; AutoEMC now applies those two broad tags only when Pam's crops is installed.
- **Narrower baseline tags win.** When an item matches several baseline tags, the most specific one is used
  (`#forge:crops/rice=1` over `#forge:crops=16`); equally specific tags still take the higher value.
- **Cobalt ingots** in the bundled defaults file now use ProjectE Integration's current 412 instead of 4096,
  matching the config default.

## Fixed
- **EMC far too high / runaway values (#1, #6).** The old pipeline raised values over many passes and gave
  every item whose id contained words like `chaos`, `infin` or `creative` a random value between 1 trillion
  and 9 quintillion, which then spread to everything crafted from it. Values now come from a cheapest-path
  solver: each item gets the cheapest recipe chain that exists, values never change once settled, and
  compress/decompress loops can neither inflate nor deflate them. A hard cap (`maxGeneratedEmc`, default
  1 trillion) leaves anything above it unpriced and logged instead of writing an absurd number.
- **Tools and catalysts counted as ingredients (#2, #5).** Items left in the crafting grid (hammers, knives,
  saws, ProjectE amulets, anything the recipe reports as a remainder) are no longer charged. Unstackable
  damageable ingredients are treated as tools unless the output is itself a tool
  (`treatDamageableIngredientsAsTools`). Containers left behind (buckets, bottles) are refunded.
- **Cobblestone = 16385, diamond / emerald / red matter = 8.** AutoEMC no longer prices anything from
  `minecraft` or `projecte` (`filters.protectedNamespaces`); ProjectE already values those. Old AutoEMC
  entries for those items are removed automatically on the first scan.
- **Too-low values (e.g. Sophisticated Storage netherite chest = 8).** Recipe chains through smithing,
  upgrades and machine recipes are followed exactly, and exact chains always beat estimates.
- **`/autoemc rescan` overwrote manual values.** Ownership is exact on every version now: an entry belongs to
  AutoEMC only while it still holds the exact value AutoEMC wrote. Change it by hand or with
  `/projecte setemc` and AutoEMC never touches it again. On 1.16.5/1.20.1 an unreadable `custom_emc.json`
  now stops the write instead of replacing the file.
- **1.21.1: config used `#forge:` tags.** Tag entries accept both spellings everywhere; on 1.21.1 old
  `#forge:` entries in your config are rewritten to their `#c:` names once (`#forge:stone` -> `#c:stones`, ...).
- **1.21.1: all EMC wiped with Ice and Fire CE beta.17+ (ATM10).** AutoEMC's hook inside ProjectE's mapping
  can no longer abort ProjectE's mapping, skips unreadable entries one by one, and refuses to touch
  ProjectE's value table when ProjectE reports (almost) nothing mapped.
- **Machine recipes not read (e.g. Scorched Guns).** Recipes AutoEMC has no special support for are read
  from their recipe JSON (`readGenericMachineRecipes`); molds, blueprints and dies are not charged.
- **1.16.5:** ProjectE Integration is now optional instead of required.

## Added
- Item / mod / tag whitelist and blacklist (#4): `filters.itemBlacklist`, `filters.itemWhitelist`,
  `filters.recipeBlacklist` (also `type:<recipe_type>`), with `modid:item`, `modid:*_glob`, `@modid` and `#tag`.
- `/autoemc explain <item>` shows how a value was calculated; `config/autoemc/last_scan_explained.json` has all of them.
- `/autoemc clear` removes every AutoEMC entry (manual values stay) and rescans on the next start.
- On 1.16.5/1.20.1, when old entries were removed, one follow-up scan runs after the next restart, because
  ProjectE's own values for those items only become visible then.

## Config upgrade
Your config is upgraded once (`general.configVersion = 3`). Settings you never changed move to the new
defaults; settings you edited are kept. The progression-tier keyword lists are now empty by default and only
give a starting estimate to items with no usable recipe. Removed settings (no longer used):
`maxRecipePasses`, `allowRecipeValueIncrease`, `consistencyWarn*`, `ownershipSmallDifferenceRatio`,
`largeDropProtectionThreshold`, `maxAllowedDropRatio`, `seedFallbackMaterialsForRecipes`,
`postFallbackRecipeUpgrade`, `*MaximumFallbackEmc`.

After updating, restart once: the first scan rewrites AutoEMC's entries, and the restart loads them.
