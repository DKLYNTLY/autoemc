# ProjectE Integration 8.4.0 coverage

Generated from the SHA-256 verified original artifact by IntegrationArchiveTest. Every listed class is available to the private adapter; generic recipe scanning is not counted as mapper support.

Reference: upstream v8.4.0, commit d3f36579b86e2e3e0cca5883ef5aef1e33d37fe2. Artifact SHA-256: d8cac7f5d085506146dcb4266c3bc386ce60862807113e01300ed28580bac217. The original implementation is executed without registering its mod entry point; its MIT license is included in the release.

Implementation inventory: 130 dedicated mappers, including both custom Industrial Upgrade recipe enumerators outside the Minecraft recipe manager. Target checks precede class loading. Each recipe captures conversions transactionally; rejected or broken recipes do not contribute partial conversions. Exact generated mapping resources and their before/after phases are loaded from the same artifact.

Validation status below distinguishes included implementations from live-tested implementations. Presence in this checklist does not establish runtime parity for an unavailable mod. Successful scans also save actual outcomes to config/autoemc/integration-coverage.json.

| Addon | Dedicated mapper | Recipe source | Required mods | Validation |
| --- | --- | --- | --- | --- |
| ActuallyAdditionsAddon | AACrushingMapper | Recipe manager | actuallyadditions | Included; live test pending |
| ActuallyAdditionsAddon | AAEmpowerMapper | Recipe manager | actuallyadditions | Included; live test pending |
| ActuallyAdditionsAddon | AAFermentingMapper | Recipe manager | actuallyadditions | Included; live test pending |
| ActuallyAdditionsAddon | AALaserMapper | Recipe manager | actuallyadditions | Included; live test pending |
| ActuallyAdditionsAddon | AAPressingMapper | Recipe manager | actuallyadditions | Included; live test pending |
| AlchemistryAddon | AlchemistryAtomizerMapper | Recipe manager | alchemistry | Included; live test pending |
| AlchemistryAddon | AlchemistryCombinerMapper | Recipe manager | alchemistry | Included; live test pending |
| AlchemistryAddon | AlchemistryCompactorMapper | Recipe manager | alchemistry | Included; live test pending |
| AlchemistryAddon | AlchemistryDissolverMapper | Recipe manager | alchemistry | Included; live test pending |
| AlchemistryAddon | AlchemistryFissionMapper | Recipe manager | alchemistry | Included; live test pending |
| AlchemistryAddon | AlchemistryFusionMapper | Recipe manager | alchemistry | Included; live test pending |
| AlchemistryAddon | AlchemistryLiquifierMapper | Recipe manager | alchemistry | Included; live test pending |
| AppliedEnergisticsAddon | AEChargerMapper | Recipe manager | ae2 | Included; live test pending |
| AppliedEnergisticsAddon | AEInscriberMapper | Recipe manager | ae2 | Included; live test pending |
| AppliedEnergisticsAddon | AETransformMapper | Recipe manager | ae2 | Included; live test pending |
| ArsNouveauAddon | ANCrushMapper | Recipe manager | ars_nouveau | Included; live test pending |
| ArsNouveauAddon | ANEnchantingApparatusMapper | Recipe manager | ars_nouveau | Included; live test pending |
| ArsNouveauAddon | ANGlyphMapper | Recipe manager | ars_nouveau | Included; live test pending |
| ArsNouveauAddon | ANImbuementMapper | Recipe manager | ars_nouveau | Included; live test pending |
| AstralSorceryAddon | ASAltarMapper | Recipe manager | astralsorcery | Included; live test pending |
| AstralSorceryAddon | ASFocalTransmutationMapper | Recipe manager | astralsorcery | Included; live test pending |
| AstralSorceryAddon | ASInfusionMapper | Recipe manager | astralsorcery | Included; live test pending |
| AstralSorceryAddon | ASLightwellMapper | Recipe manager | astralsorcery | Included; live test pending |
| ChippedAddon | ChippedWorkbenchMapper | Recipe manager | chipped | Included; live test pending |
| CorailWoodcutterAddon | CWWoodcuttingMapper | Recipe manager | corail_woodcutter | Live server passed |
| CreateAddon | CreateBasinMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateCompactingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateCrushingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateCuttingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateDeployerApplicationMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateHauntingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateItemApplicationMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateMechanicalCraftingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateMillingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateMixingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreatePressingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateSandPaperPolishingMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateSequencedAssemblyMapper | Recipe manager | create | Included; live test pending |
| CreateAddon | CreateSplashingMapper | Recipe manager | create | Included; live test pending |
| CustomMachineryAddon | CMCraftMapper | Recipe manager | custommachinery | Included; live test pending |
| CustomMachineryAddon | CMMachineMapper | Recipe manager | custommachinery | Included; live test pending |
| DraconicEvolutionAddon | DEFusionMapper | Recipe manager | draconicevolution | Included; live test pending |
| ElementalCraftAddon | ECBindingMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECCrystallizationMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECGrindingMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECInfusionMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECInscriptionMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECPureInfusionMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECSawingMapper | Recipe manager | elementalcraft | Included; live test pending |
| ElementalCraftAddon | ECSpellCraftMapper | Recipe manager | elementalcraft | Included; live test pending |
| EnderIOAddon | EIOAlloySmeltingMapper | Recipe manager | enderio | Included; live test pending |
| EnderIOAddon | EIOFermentingMapper | Recipe manager | enderio | Included; live test pending |
| EnderIOAddon | EIOPaintingMapper | Recipe manager | enderio | Included; live test pending |
| EnderIOAddon | EIOSagMillingMapper | Recipe manager | enderio | Included; live test pending |
| EnderIOAddon | EIOSlicingMapper | Recipe manager | enderio | Included; live test pending |
| EnderIOAddon | EIOSoulBindingMapper | Recipe manager | enderio | Included; live test pending |
| EvilCraftAddon | ECBloodInfuserMapper | Recipe manager | evilcraft | Included; live test pending |
| EvilCraftAddon | ECEnvironmentalAccumulatorMapper | Recipe manager | evilcraft | Included; live test pending |
| ExtendedCraftingAddon | ECCombinationMapper | Recipe manager | extendedcrafting | Included; live test pending |
| ExtendedCraftingAddon | ECCompressorMapper | Recipe manager | extendedcrafting | Included; live test pending |
| ExtendedCraftingAddon | ECEnderCrafterMapper | Recipe manager | extendedcrafting | Included; live test pending |
| ExtendedCraftingAddon | ECFluxCrafterMapper | Recipe manager | extendedcrafting | Included; live test pending |
| ExtendedCraftingAddon | ECTableMapper | Recipe manager | extendedcrafting | Included; live test pending |
| FarmersDelightAddon | FDCookingPotMapper | Recipe manager | farmersdelight | Live server passed |
| FarmersDelightAddon | FDCuttingBoardMapper | Recipe manager | farmersdelight | Live server passed |
| FarmingForBlockheadsAddon | FFBMarketMapper | Recipe manager | farmingforblockheads | Included; live test pending |
| IceAndFireCEAddon | IAFDragonForgeMapper | Recipe manager | iceandfire | Included; live test pending |
| ImmersiveEngineeringAddon | IEAlloyMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEArcFurnaceMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEBlastFurnaceMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEBlueprintMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEBottlerMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEClocheMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IECokeOvenMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IECrusherMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEFermenterMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEMetalPressMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IEMixerMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IERefineryMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IESawmillMapper | Recipe manager | immersiveengineering | Included; live test pending |
| ImmersiveEngineeringAddon | IESqueezerMapper | Recipe manager | immersiveengineering | Included; live test pending |
| IndustrialForegoingAddon | IFCrusherMapper | Recipe manager | industrialforegoing | Included; live test pending |
| IndustrialForegoingAddon | IFDissolutionChamberMapper | Recipe manager | industrialforegoing | Included; live test pending |
| IndustrialForegoingAddon | IFStoneWorkGenerateMapper | Recipe manager | industrialforegoing | Included; live test pending |
| IndustrialUpgradeAddon | IndustrialUpgradeFluidMapper | Custom enumerator | industrialupgrade | Live server passed |
| IndustrialUpgradeAddon | IndustrialUpgradeMapper | Custom enumerator | industrialupgrade | Live server passed |
| ModernIndustrializationAddon | MIAssemblyMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIBlastFurnaceMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MICentrifugeMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIChemicalReactorMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MICompressorMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MICoveOvenMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MICuttingMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIDistillationTowerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIDistilleryMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIElectrolyzerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIFusionReactorMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIHeatExchangerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIImplosionCompressorMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIMaceratorMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIMixerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIPackerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIPolarizerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIPressurizerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIUnpackerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIVacuumFreezerMapper | Recipe manager | modern_industrialization | Included; live test pending |
| ModernIndustrializationAddon | MIWiremillMapper | Recipe manager | modern_industrialization | Included; live test pending |
| MysticalAgricultureAddon | MAAwakeningMapper | Recipe manager | mysticalagriculture | Included; live test pending |
| MysticalAgricultureAddon | MAInfusionMapper | Recipe manager | mysticalagriculture | Included; live test pending |
| MysticalAgricultureAddon | MAReprocessorMapper | Recipe manager | mysticalagriculture | Included; live test pending |
| NaturesAuraAddon | NAAltarMapper | Recipe manager | naturesaura | Included; live test pending |
| NaturesAuraAddon | NAOfferingMapper | Recipe manager | naturesaura | Included; live test pending |
| NaturesAuraAddon | NATreeRitualMapper | Recipe manager | naturesaura | Included; live test pending |
| OccultismAddon | OccultismCrushingMapper | Recipe manager | occultism | Included; live test pending |
| OccultismAddon | OccultismRitualMapper | Recipe manager | occultism | Included; live test pending |
| OccultismAddon | OccultismSpiritFireMapper | Recipe manager | occultism | Included; live test pending |
| OccultismAddon | OccultismSpiritTradeMapper | Recipe manager | occultism | Included; live test pending |
| PneumaticCraftAddon | PCRAmadronRecipeMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRAssemblyMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRExplosionCraftingMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRFluidMixerMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRHeatFrameCoolingMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRPressureChamberMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRRefineryMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PneumaticCraftAddon | PCRThermoPlantMapper | Recipe manager | pneumaticcraft | Included; live test pending |
| PsiAddon | PsiTrickMapper | Recipe manager | psi | Included; live test pending |
| TouhouLittleMaidAddon | TLMAltarMapper | Recipe manager | touhou_little_maid | Included; live test pending |
| WootRevivedAddon | WootAnvilMapper | Recipe manager | woot_revived | Included; live test pending |
| WootRevivedAddon | WootFluidConvertorMapper | Recipe manager | woot_revived | Included; live test pending |
| WootRevivedAddon | WootInfuserMapper | Recipe manager | woot_revived | Included; live test pending |

## Exact mapping resources

- [x] Included: data/actuallyadditions/pe_custom_conversions/actuallyadditions_default.json
- [x] Included: data/ae2/pe_custom_conversions/ae2_default.json
- [x] Included: data/alchemistry/pe_custom_conversions/alchemistry_default.json
- [x] Included: data/allthemodium/pe_custom_conversions/allthemodium_default.json
- [x] Included: data/ars_nouveau/pe_custom_conversions/ars_nouveau_default.json
- [x] Included: data/astralsorcery/pe_custom_conversions/astralsorcery_default.json
- [x] Included: data/blue_skies/pe_custom_conversions/blue_skies_default.json
- [x] Included: data/draconicevolution/pe_custom_conversions/draconicevolution_default.json
- [x] Included: data/elementalcraft/pe_custom_conversions/elementalcraft_default.json
- [x] Included: data/enderio/pe_custom_conversions/enderio_default.json
- [x] Included: data/evilcraft/pe_custom_conversions/evilcraft_default.json
- [x] Included: data/farmersdelight/pe_custom_conversions/farmersdelight_default.json
- [x] Included: data/iceandfire/pe_custom_conversions/iceandfire_default.json
- [x] Included: data/immersiveengineering/pe_custom_conversions/immersiveengineering_default.json
- [x] Included: data/industrialforegoing/pe_custom_conversions/industrialforegoing_default.json
- [x] Included: data/industrialupgrade/pe_custom_conversions/industrialupgrade_default.json
- [x] Included: data/modern_industrialization/pe_custom_conversions/modern_industrialization_default.json
- [x] Included: data/mysticalagriculture/pe_custom_conversions/mysticalagriculture_default.json
- [x] Included: data/naturesaura/pe_custom_conversions/naturesaura_default.json
- [x] Included: data/occultism/pe_custom_conversions/occultism_default.json
- [x] Included: data/pamhc2foodcore/pe_custom_conversions/pamhc2foodcore_default.json
- [x] Included: data/pamhc2foodexpanded/pe_custom_conversions/pamhc2foodexpanded_default.json
- [x] Included: data/pneumaticcraft/pe_custom_conversions/pneumaticcraft_default.json
- [x] Included: data/projecteintegration/pe_custom_conversions/pei_fluids.json
- [x] Included: data/projecteintegration/pe_custom_conversions/pei_metals.json

The item/tag fallback list contains 175 exact 8.4.0 assignments. Fluid values remain normalized graph nodes, with millibucket quantities and exact fractional intermediate costs; fluid/fake group entries are never written as custom item EMC.

Shared fixtures exercise quantities, ingredient alternatives, summed output groups, components, millibuckets, signed returned-item credits, catalysts, subunit arithmetic and overflow. These fixtures do not replace per-mod machine parity tests. See validation.md for recorded runs and remaining scenarios.
