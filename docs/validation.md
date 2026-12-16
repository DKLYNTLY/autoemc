# Validation record — NeoForge 1.21.1

Environment: Windows 11, Java 21.0.5, Gradle 8.8, NeoForge 21.1.238, ProjectE 1.1.0. Reference: supplied original ProjectE Integration 8.3.1 JAR, SHA-256 verified, and matching upstream v8.3.1 source. The incomplete decompilation is not executed or used to reconstruct behavior.

## Regression suite and package

`gradlew test build` passed. All 35 tests passed: 14 custom-file/ownership/recovery tests, eight weighted arithmetic tests, six exact rational conversion tests, five existing net-cost tests and two archive/default-inventory tests. Fixtures cover overflow, subunit fluid arithmetic, returned-container credits, catalyst cancellation, output quantities, codec-correct component identities, metadata/empty-component handling, manual/zero assignments, ownership release, malformed files, staging failures, interrupted commits and edits made after interruption.

The archive test asserts exactly 130 dedicated mapper annotations (128 recipe-type mappers and 2 custom Industrial Upgrade enumerators in the official 8.4.0 jar) and generates `build/reports/autoemc/inventory.json`. `tools/update-coverage.ps1` produces the complete checklist. `tools/verify-release.ps1` checks optional companion metadata, reference checksum, the included license, absence of smoke helpers, and absence of separately discovered nested-mod metadata. The current release hash is recorded in [release-package.json](validation-results/release-package.json).

Packaged release JARs were loaded directly with and without the companion, without main source output on the development run classpath. Dedicated-server startup, ProjectE reload, mapper registration and automatic persistence passed: 171 newly generated entries were written in each fresh profile. This uses NeoForge's development dedicated-server launcher; an independently installed production server distribution and multiplayer client login are still untested.

## Server scenarios

Each automated scenario starts/restarts a dedicated world, forces a rescan, snapshots native positive EMC, reloads, verifies every snapshot value, changes an owned value through ProjectE's command, reloads again and checks that the edit remains and AutoEMC releases ownership. Test settings deliberately request 8 EMC for diamond/red matter and exclude them; native values remain immutable. Diamond is asserted at 8,192 EMC. Results are counted from each run's actual native table, so repeated runs can legitimately have different counts as prior manual entries change.

| Scenario | Outcome | Native entries checked | Evidence |
| --- | --- | --- | --- |
| ProjectE alone, including failure guards | Passed | 1,467 | [result](validation-results/standalone.json), `.cache/server-final-standalone-safety.log` |
| ProjectE + companion 8.3.1, including failure guards | Passed | 1,467 | [result](validation-results/companion.json), `.cache/server-final-identity-companion.log` |
| Farmer's Delight + Corail Woodcutter, no companion, including failure guards | Passed | 1,530 | [result](validation-results/machines-standalone.json), `.cache/server-final-identity-standalone.log` |
| Same two machine mods + companion | Passed | 1,630 | [result](validation-results/machines-companion.json), `.cache/server-final-machines-companion.log` |
| AutoEMC 3.0.0: same two machine mods + companion 8.4.0 (official jar, SHA-256 d8cac7f5…bac217), including failure guards | Passed | 1,630 | [result](validation-results/machines-companion-8.4.0.json); 8 AutoEMC entries written |
| AutoEMC 3.0.0: ProjectE alone, vanilla items only, including failure guards | Passed | 1,466 | [result](validation-results/vanilla-standalone-3.0.json); 0 AutoEMC values, as expected: vanilla and ProjectE are in `protectedNamespaces` |
| AutoEMC 3.0.0: ProjectE + companion 8.4.0, vanilla items only, including failure guards | Passed | 1,466 | [result](validation-results/vanilla-companion-8.4.0.json); 0 AutoEMC values, as expected |
| Industrial Upgrade custom item/fluid recipes, no companion | Passed | 1,540 | [result](validation-results/industrial-upgrade.json), `.cache/server-custom-smoke-v2.log` |

Pinned fixture artifacts match upstream's dependency selections: Farmer's Delight Curse file 6154807, Corail Woodcutter 5749639, Industrial Upgrade 7538250. They are development-only runtime dependencies enabled by explicit Gradle flags.

Live mapper capture: cooking pot 27 recipes, cutting board 125, woodcutting 217; none rejected. Industrial Upgrade custom enumeration captures 443 fluid recipes and 10,258 item recipes; seven item recipes are declined by the original mapper, logged and excluded transactionally. Its large normalized graph reaches the configured 25-pass limit; derived estimates are discarded rather than persisted as unstable prices. The first custom-mod smoke test timed out during the final manual-edit scan; extending the harness allowance from two to ten minutes yielded a complete passing run in approximately 4.6 minutes. This change affects tests only.

Shared runtime fixtures verify codec-sensitive item components, manual zero tags, preserved millibucket quantities, signed returned-item/catalyst credits, OR alternatives, summed groups and output counts. Final fixtures also verify that customized baseline amounts survive companion deferral, distinguish a throwing EMC lookup from valid zero, and verify malformed-file/unavailable-mapping aborts preserve custom files and the completed-state record. Change detection includes the exact native EMC table and ProjectE mapping/common/server settings as well as recipes, tags, conversion resources, mod versions, AutoEMC settings and foreign custom entries.

A server comparison exposed indirect native grindstone repricing from 24 to 25 after owned estimates entered ProjectE's mapping graph. GeneratedEmcIsolation now filters only exact ownership matches during native calculation, restores the full parser afterward, and adds estimates only to remaining missing values while copying the complete native table. Passing native-table comparisons above verify the correction; the issue was reproduced rather than assumed from the pasted conversation.

## Reproduce

Use Java 21 and run sequentially because the default server port is shared:

```text
gradlew test build
gradlew runServer -PsmokeTest --no-configuration-cache
gradlew runServer -PsmokeTest -PwithProjectEIntegration --no-configuration-cache
gradlew runServer -PsmokeTest -PfixtureMods --no-configuration-cache
gradlew runServer -PsmokeTest -PfixtureMods -PwithProjectEIntegration --no-configuration-cache
gradlew runServer -PsmokeTest -PcustomFixtureMods --no-configuration-cache
gradlew runServer -PreleaseJar --no-configuration-cache
```

Automated worlds self-stop and save `smoke-result.json`. Phase 1 never accepts a value or ownership record for an item in `protectedNamespaces` (vanilla and ProjectE by default). It requires at least one persisted AutoEMC value whenever a non-protected mod adds items. When no such mod is present, it requires zero generated values and zero ownership records. The release-JAR profile has no test helper: after startup, use `reload`, wait for AutoEMC completion, then `stop`. Add `-PwithProjectEIntegration` to check its packaged companion configuration. Test worlds live in separate `run-smoke-*`/`run-release-*` directories and do not touch the user's original `run` directory.

## Remaining validation

- 106 included dedicated mappers lack individual live fixture/parity tests. See the complete checklist; generic scanning is never counted as equivalent coverage.
- Ice and Fire CE dragonforge and the reported ATM10 diamond/red-matter scenario have not been reproduced in their actual packs. Native diamond/red-matter priority and loop/overflow safeguards are tested independently.
- Mod-specific probabilistic/multiple-output policies are executed from the exact upstream bytecode, but representative independent parity fixtures for every family remain outstanding. Shared graph fixtures prove the bridge's representations, not every mod's API compatibility.
- Industrial Upgrade was tested standalone; its companion combination remains untested. Its intentionally skipped recipes and graph pass-limit behavior are recorded above.
- Full production installation, client startup, actual player login, permission-denied filesystem faults on Windows and pregenerated-cache variants have not all been exercised. Staged write failure/recovery and ordinary dedicated reload/restart paths are covered.
- Mapping failures are tested with an unavailable-map guard and a throwing lookup fixture; a real optional mod that makes ProjectE's entire mapping operation fail remains untested.

The implementation and recorded subset pass; the complete all-mod validation matrix is not claimed complete. The improvement audit is a follow-up ranking, and backports remain deferred.
