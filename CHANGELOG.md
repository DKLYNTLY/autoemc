# 3.0.0 — new EMC engine (all versions: 1.16.5 Forge, 1.20.1 Forge, 1.21.1 NeoForge)

The whole value calculation was rewritten. Every version now uses the same engine
(`com.dklyntly.autoemc.core`), so all three behave the same way.

## ProjectE Integration values
- **1.21.1: bundled ProjectE Integration updated from 8.3.1 to 8.4.0.** This adds its Astral Sorcery, Elemental
  Craft and Alchemistry mappers and their default values (rock crystal 256, celestial crystal 512, aquamarine
  128, marble 32, infused wood 32, lithium ingot 312, inert crystal 8). As before, each recipe is captured on its
  own, so a mapper that breaks against a newer mod version (the cause of ProjectE Integration's "all EMC wiped"
  reports with Create 6.0.8, Psi and Ice and Fire CE) only skips that recipe.
- **1.21.1: new machine mappers for ATM10 tech and magic mods.** AutoEMC now reads these recipe types itself,
  with fluids, multiple inputs and chance outputs: Oritech (11 machines), AdvancedAE reaction chamber,
  ExtendedAE circuit cutter and crystal assembler, Powah energizing orb, Just Dire Things goo and paxel,
  The Aether altar and freezer, Integrated Dynamics squeezer and drying basin, Mekanism: More Machine,
  Productive Bees centrifuge and bottler, Productive Trees sawmill, Create Crafts & Additions, Create: Dragons
  Plus, Create: Enchantment Industry, Extended Industrialization, Industrialization Overdrive, Forbidden and
  Arcanus clibano, Theurgy (8 types), Iron's Spells alchemist cauldron, Apothic Enchanting infusion, Neo Vitae,
  Roots Classic, Railcraft Reborn, Ad Astra, Extreme Reactors, Productive Metalworks, XyCraft Machines,
  FramedBlocks, Cataclysm, More Red and Silent Gear alloys. Create and Modern Industrialization recipe types
  that ProjectE Integration's mappers skip (or cannot load, as with Create 6.0.8+) are read the same way.
  Fluids with a bucket are worth their bucket minus an empty bucket. These mappers also run when the real
  ProjectE Integration mod is installed. Turn them off with `useAutoEmcMachineMappers`.
- **1.21.1: machines that make items from nothing are never used for prices.** Botany Pots, Hostile Neural
  Networks, laser drills, bee hives and breeding, ore taps, salvaging, uncrafting and alkahestry would
  otherwise make their outputs nearly free (`skipItemGeneratingRecipeTypes`).
- **1.21.1: Ice and Fire CE is mapped once.** Ice and Fire CE ships its own ProjectE mapper, so the bundled
  ProjectE Integration copy no longer runs next to it.
- **Narrower baseline tags win.** When an item matches several baseline tags, the most specific one is used
  (`#c:crops/rice=1` over `#c:crops=16`); equally specific tags still take the higher value.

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

# 2.1.3 — ATM10 recipe fingerprint compatibility

- Fix scans aborting on Bumblezone's PotionCandleRecipe, which deliberately has no JSON encoder. Fingerprint the full native network recipe encoding when JSON encoding is unavailable; still abort safely if neither works.
- Reproduce the fix using the exact Bumblezone 7.16.1 JAR from the reported ATM10 installation. Automatic persistence, reload, native value preservation and manual-edit protections pass.
- Bump the solver version to invalidate prior completed scan state. Existing custom EMC amounts and ownership rules are unchanged.

# 2.1.2 — Minecraft 1.21.1 / NeoForge

- Include the complete licensed ProjectE Integration 8.3.1 mapper and conversion-resource inventory behind optional target-mod checks. The companion is optional and owns overlapping defaults/mappings when installed.
- Preserve native and manual values, including zero tag assignments and component-sensitive custom entries. Isolate generated estimates from native mapping calculations to prevent indirect repricing.
- Preserve quantities, fluids, alternatives, returned containers, catalysts, output groups and conversion phases through exact intermediate arithmetic. Exclude rejected recipe outputs from generic fallback when no safe recipe supplies a price; discard unstable normalized results at the pass limit.
- Recheck ownership against current file contents. Use staged writes, backups and a recovery journal; abort malformed-file or mapping-access failures without completing the scan.
- Detect recipe, tag, resource, mod-version, native EMC, ProjectE settings, AutoEMC settings and external custom-value changes. Clear scans/caches on reload and stop.
- Preserve existing configuration keys and customized baseline amounts. Update fresh defaults to 8.3.1 and valid 1.21.1 tag names while retaining working legacy aliases.
- Add 35 regression tests, dedicated-server smoke profiles, a coverage checklist and a ranked follow-up audit. Full optional-mod parity validation remains open; see docs/validation.md.
