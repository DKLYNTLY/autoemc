# AutoEMC for Minecraft 1.21.1 / NeoForge


## 3.0 engine

Since 3.0.0 values come from one cheapest-path solver shared by all AutoEMC versions: ProjectE and manual
values are fixed anchors, tools and catalysts are not charged, loops cannot inflate values, and
`minecraft`/`projecte` items are never priced. See [CHANGELOG.md](CHANGELOG.md) for details, the new
`filters` config section, `/autoemc explain <item>` and `/autoemc clear`.

AutoEMC fills EMC gaps after ProjectE calculates its native mappings. ProjectE 1.1.0 or newer is required. ProjectE Integration is optional; when installed, its integration mappings and defaults take priority and AutoEMC fills remaining gaps.

The standalone integration layer includes the exact licensed ProjectE Integration 8.4.0 implementation and mapping resources. It checks target mods before loading adapters, including dedicated machine recipes and Industrial Upgrade's custom recipe enumerators. The embedded archive is a private resource, not a separately discovered mod.

Positive native/external values and manual custom assignments are protected. AutoEMC's stored estimates are isolated during ProjectE mapping so they cannot indirectly reprice existing native values. A generated entry is updated or removed only while its current custom value still matches its ownership record. Editing an amount releases AutoEMC ownership. Existing configuration keys and customized baseline amounts are preserved.

Writes fail closed on unreadable or malformed custom/ownership files. Staged writes, backups and a recovery journal protect the custom file and ownership record. Do not delete ownership records to force a rescan: unproven entries are treated as manual values. Automatic application remains enabled; `/autoemc rescan` recalculates safely when ProjectE mappings are ready. After changes, the configured reload or a restart applies values.

Build with Java 21: `./gradlew test build`. The release is `build/libs/autoemc-3.0.0.jar`. Development smoke tests are enabled only by `-PsmokeTest`; test helpers are absent from the release. See [validation](docs/validation.md), [integration coverage](docs/integration-8.4.0-coverage.md) and the [ranked improvement audit](docs/1.21.1-improvement-audit.md).

ProjectE Integration attribution and license: [MIT notice](src/main/resources/assets/autoemc/integration/LICENSE-ProjectE-Integration.txt). Optional integrations retain the API compatibility of the official 8.4.0 artifact; untested combinations are explicitly identified in the coverage report.
