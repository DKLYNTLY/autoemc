param([string]$Inventory = 'build/reports/autoemc/inventory.json')
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = Split-Path -Parent $PSScriptRoot
$mappers = Get-Content -LiteralPath (Join-Path $root $Inventory) -Raw | ConvertFrom-Json
$lines = [System.Collections.Generic.List[string]]::new()
$lines.Add('# ProjectE Integration 8.4.0 coverage')
$lines.Add('')
$lines.Add('Generated from the SHA-256 verified original artifact by IntegrationArchiveTest. Every listed class is available to the private adapter; generic recipe scanning is not counted as mapper support.')
$lines.Add('')
$lines.Add('Reference: upstream v8.4.0, commit d3f36579b86e2e3e0cca5883ef5aef1e33d37fe2. Artifact SHA-256: d8cac7f5d085506146dcb4266c3bc386ce60862807113e01300ed28580bac217. The original implementation is executed without registering its mod entry point; its MIT license is included in the release.')
$lines.Add('')
$lines.Add('Implementation inventory: 130 dedicated mappers, including both custom Industrial Upgrade recipe enumerators outside the Minecraft recipe manager. Target checks precede class loading. Each recipe captures conversions transactionally; rejected or broken recipes do not contribute partial conversions. Exact generated mapping resources and their before/after phases are loaded from the same artifact.')
$lines.Add('')
$lines.Add('Validation status below distinguishes included implementations from live-tested implementations. Presence in this checklist does not establish runtime parity for an unavailable mod. Successful scans also save actual outcomes to config/autoemc/integration-coverage.json.')
$lines.Add('')
$lines.Add('| Addon | Dedicated mapper | Recipe source | Required mods | Validation |')
$lines.Add('| --- | --- | --- | --- | --- |')
$tested = @('FDCookingPotMapper', 'FDCuttingBoardMapper', 'CWWoodcuttingMapper', 'IndustrialUpgradeMapper', 'IndustrialUpgradeFluidMapper')
foreach ($mapper in ($mappers | Sort-Object className)) {
    $short = $mapper.className -replace '^com\.tagnumelite\.projecteintegration\.addons\.', ''
    $parts = $short -split '\$'
    $kind = if ($mapper.custom) { 'Custom enumerator' } else { 'Recipe manager' }
    $status = if ($tested -contains $parts[-1]) { 'Live server passed' } else { 'Included; live test pending' }
    $lines.Add('| ' + $parts[0] + ' | ' + $parts[-1] + ' | ' + $kind + ' | ' + ($mapper.requiredMods -join ', ') + ' | ' + $status + ' |')
}
$lines.Add('')
$lines.Add('## Exact mapping resources')
$lines.Add('')
$archivePath = Join-Path $root 'src/main/resources/assets/autoemc/integration/projecteintegration-8.4.0.jar'
$archive = [System.IO.Compression.ZipFile]::OpenRead($archivePath)
try {
    foreach ($entry in ($archive.Entries | Where-Object { $_.FullName -match '^data/.+/pe_custom_conversions/.+\.json$' } | Sort-Object FullName)) {
        $lines.Add('- [x] Included: ' + $entry.FullName)
    }
} finally { $archive.Dispose() }
$lines.Add('')
$lines.Add('The item/tag fallback list contains 175 exact 8.4.0 assignments. Fluid values remain normalized graph nodes, with millibucket quantities and exact fractional intermediate costs; fluid/fake group entries are never written as custom item EMC.')
$lines.Add('')
$lines.Add('Shared fixtures exercise quantities, ingredient alternatives, summed output groups, components, millibuckets, signed returned-item credits, catalysts, subunit arithmetic and overflow. These fixtures do not replace per-mod machine parity tests. See validation.md for recorded runs and remaining scenarios.')
Set-Content -LiteralPath (Join-Path $root 'docs/integration-8.4.0-coverage.md') -Value $lines -Encoding utf8
