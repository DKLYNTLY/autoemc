# ATM10: no values written — fixed in 2.1.3

The reported installation's log at 2026-10-02 20:20:56 shows AutoEMC stopping in ScanFingerprint before persistence. The underlying cause is Bumblezone 7.16.1's PotionCandleRecipe serializer throwing `NotImplementedException: Serializing potionCandleRecipe is not implemented yet.` This is a JSON encoding limitation in an otherwise valid loaded recipe. ProjectE's custom EMC file was empty; no ownership record or completed AutoEMC scan existed.

RecipeFingerprint now tries the normal JSON codec and then the full registered network recipe codec. It hashes every encoded byte, including serializer identity and components, and releases the buffer even when encoding fails. When neither encoding is available, the scan still aborts safely with the affected recipe ID. No safety check is disabled and no serialization failure is treated as an empty recipe.

Regression profile uses the exact `the_bumblezone-7.16.1+1.21.1-neoforge.jar` and Resourceful Lib 3.0.12 from the user's mods directory, in an isolated dedicated test world. It verifies that the previously failing recipe has a stable network fingerprint, automatic values are persisted, native values survive reload, manual edits release ownership, and malformed files/unavailable mappings still abort without changing files.

Initial reproduction after the fix wrote 283 entries and preserved all 1,507 native positive entries through reload; 35 unit regression tests passed. The smoke result is recorded in validation-results/bumblezone.json. The expected malformed-file fixture intentionally logs a scan-preparation failure at the end of a passing smoke run.

To reproduce with the supplied installation:

```text
gradlew runServer -PsmokeTest "-PbumblezoneFixtureDir=D:\curseforge\minecraft\Instances\All the Mods 10 - ATM10\mods" --no-configuration-cache
```

The complete ATM10 client/world has not been relaunched by this agent. The installed fix must be exercised by opening the pack and loading a world; startup should begin an automatic scan after ProjectE finishes mapping. No user EMC values or world files were modified to work around the failure.
