param([string]$Jar = 'build/libs/autoemc-2.1.3.jar')
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$path = Join-Path $root $Jar
$archive = [System.IO.Compression.ZipFile]::OpenRead($path)
try {
    if (@($archive.Entries | Where-Object FullName -match '/smoke/').Count -ne 0) { throw 'Development smoke helpers leaked into the release' }
    $metadataReader = [System.IO.StreamReader]::new($archive.GetEntry('META-INF/neoforge.mods.toml').Open())
    try { $metadata = $metadataReader.ReadToEnd() } finally { $metadataReader.Dispose() }
    if ($metadata -notmatch '(?s)modId = "projecteintegration"\s+type = "optional"') { throw 'Companion dependency is not optional' }
    $resource = $archive.GetEntry('assets/autoemc/integration/projecteintegration-8.3.1.jar')
    $stream = $resource.Open()
    try { $embeddedHash = [Convert]::ToHexString([System.Security.Cryptography.SHA256]::HashData($stream)).ToLowerInvariant() } finally { $stream.Dispose() }
    if ($embeddedHash -ne 'e3c3bbfb4cf284aa639a87370cd3b02fdfb20729dae9aaacd9a439382cced951') { throw 'Embedded reference artifact changed' }
    if (!$archive.GetEntry('assets/autoemc/integration/LICENSE-ProjectE-Integration.txt')) { throw 'Missing upstream license' }
    if ($archive.GetEntry('META-INF/jarjar/metadata.json')) { throw 'Unexpected separately discovered nested mod' }
    $report = [ordered]@{ passed = $true; artifact = $Jar; sha256 = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant(); embedded831Sha256 = $embeddedHash; companionOptional = $true; smokeClasses = 0; upstreamLicenseIncluded = $true }
    New-Item -ItemType Directory -Path (Join-Path $root 'docs/validation-results') -Force | Out-Null
    $report | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $root 'docs/validation-results/release-package.json') -Encoding utf8
    $report | ConvertTo-Json
} finally { $archive.Dispose() }
