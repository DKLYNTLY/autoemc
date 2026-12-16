# AutoEMC for Minecraft 1.20.1 / Forge 47

AutoEMC fills EMC gaps after ProjectE calculates its own values. ProjectE is required; ProjectE Integration is optional.

## 3.0 engine

Since 3.0.0 values come from one cheapest-path solver shared by all AutoEMC versions: ProjectE and manual
values are fixed anchors, tools and catalysts are not charged, loops cannot inflate values, and
`minecraft`/`projecte` items are never priced. See [CHANGELOG.md](CHANGELOG.md) for details, the new
`filters` config section, `/autoemc explain <item>` and `/autoemc clear`.

## How it works

1. Every item ProjectE (or you, in `custom_emc.json`) already values is a fixed anchor and is never changed.
   Items in `filters.protectedNamespaces` (`minecraft`, `projecte`) and blacklisted items are skipped.
2. All loaded recipes are read: crafting, smelting, smithing, stonecutting, machine recipes and bundled
   ProjectE-style conversions. Tools and catalysts that stay in the grid are not charged.
3. Raw materials without any recipe get an estimate (baseline values, tag materials, rarity).
4. The solver gives each item the cheapest recipe chain. Exact chains always beat estimates.
5. Only AutoEMC's own entries are written to `config/ProjectE/custom_emc.json`. Restart to load them.

Commands (op level 2): `/autoemc rescan`, `/autoemc explain <item>`, `/autoemc clear`.

Build with Java 17: `./gradlew build`.
