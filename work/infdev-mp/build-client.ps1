param(
    [ValidateSet("inf-20100227-1433", "inf-20100313", "inf-20100316", "inf-20100320", "inf-20100321-1857", "inf-20100325-1640", "inf-20100327", "inf-20100330-1611", "inf-20100413-1953", "inf-20100414", "inf-20100415", "inf-20100420", "inf-20100607", "inf-20100608", "inf-20100611", "inf-20100615", "inf-20100616-1808", "inf-20100617-1205", "inf-20100617-1531", "inf-20100618", "inf-20100624", "inf-20100625-0922", "inf-20100625-1917", "inf-20100627", "inf-20100629", "inf-20100630-1340", "inf-20100630-1835", "a1.0.1_01", "a1.0.2_01", "a1.0.2_02", "a1.0.3", "a1.0.4", "a1.0.4-launcher", "a1.0.5", "a1.0.5-2149", "a1.0.5_01", "a1.0.6", "a1.0.6_01", "a1.0.6_03", "a1.0.7", "a1.0.8_01", "a1.0.9", "a1.0.10", "a1.0.11", "a1.0.12", "a1.0.13", "a1.0.13_01", "a1.0.13_01-1038", "a1.0.13_01-1444", "a1.0.14", "a1.0.14-1603", "a1.0.14-1659", "a1.0.14-1659-launcher", "a1.0.15", "a1.0.16", "a1.0.16_01", "a1.0.16_02", "a1.0.17_02", "a1.0.17_03", "a1.0.17_04", "a1.1.0", "a1.1.0-101847", "a1.1.0-101847-launcher", "a1.1.0-131933", "a1.1.1", "a1.1.2", "a1.1.2_01", "a1.2.0", "a1.2.0-2057", "a1.2.0_01", "a1.2.0_02", "a1.2.0_02-launcher", "a1.2.1_01", "a1.2.2", "a1.2.2-1624", "a1.2.2-1938", "a1.2.3", "a1.2.3_01", "a1.2.3_01-0956", "a1.2.3_01-0958", "a1.2.3_02", "a1.2.3_04", "a1.2.3_05", "a1.2.4_01", "a1.2.5", "a1.2.6")]
    [string] $GameVersion = "inf-20100227-1433",
    [string] $Release = "0.2.13",
    [string] $JdkBin = 'C:/Program Files/Java/jdk-25.0.2/bin',
    [string] $Destination = "$PSScriptRoot/build",
    [switch] $Rewrite
)
$ErrorActionPreference = 'Stop'
$march = $GameVersion -ne 'inf-20100227-1433'
$transition = $GameVersion -in @('inf-20100321-1857', 'inf-20100325-1640', 'inf-20100327', 'inf-20100330-1611', 'inf-20100413-1953', 'inf-20100414', 'inf-20100415', 'inf-20100420', 'inf-20100607', 'inf-20100608', 'inf-20100611', 'inf-20100615', 'inf-20100616-1808', 'inf-20100617-1205', 'inf-20100617-1531', 'inf-20100618', 'inf-20100624', 'inf-20100625-0922', 'inf-20100625-1917', 'inf-20100627', 'inf-20100629', 'inf-20100630-1340', 'inf-20100630-1835', 'a1.0.1_01', 'a1.0.2_01')
$alpha = $GameVersion.StartsWith('a1.')
$transition = $transition -or $alpha
if ($Rewrite -and !$alpha) { throw 'The AlphaMP rewrite requires an Alpha build.' }
$artifact = if ($Rewrite) { 'alphamp-rewrite' } elseif ($alpha) { 'alphamp' } else { 'infdevmp' }
$port = if ($alpha) { $GameVersion } else { $GameVersion.Substring(4) }
$version = $Release
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$build = "$PSScriptRoot/build"
$classes = (New-Item -ItemType Directory -Force "$build/client-classes-$artifact-$GameVersion").FullName
$destinationPath = (New-Item -ItemType Directory -Force $Destination).FullName
$classpath = (Get-Content "$root/work/feb14-client-classpath.txt" -Raw).Trim()
$shared = "$root/work/indev-coop/src/coop"
$sources = @('BuildProfile','Peer','Pose','StackData','TextInput','Wire','Game','ChunkOrder','PoseInterpolation','EarlySkin','MenuKind','EntityKind') | ForEach-Object { "$shared/$_.java" }
$sources += @("$root/work/classic-mp/client/coop/ClassicAddress.java", "$root/work/pcmp/src/coop/ClassicLink.java")
$sources += @("$shared/mixin/ChunkOrderHooks.java", "$PSScriptRoot/src/coop/InfdevItems.java")
$sources += @(Get-ChildItem "$PSScriptRoot/client" -Recurse -Filter '*.java' |
    Where-Object { $alpha -or $_.Directory.Name -ne 'infdevmixin' -or $_.Name -notlike 'Alpha*' } |
    Select-Object -ExpandProperty FullName)
$intermediary = if ($transition) { "$build/port-$port/intermediary" } elseif ($GameVersion -eq "inf-20100320") { "$build/mar20/intermediary" } elseif ($GameVersion -eq "inf-20100316") { "$build/mar16/intermediary" } elseif ($march) { "$build/mar13/intermediary" } else { "$build/intermediary" }
$resources = (New-Item -ItemType Directory -Force "$build/client-profile-$artifact-$GameVersion").FullName
Copy-Item "$PSScriptRoot/resources/*" $resources -Force
$metadata = Get-Content "$resources/fabric.mod.json" -Raw | ConvertFrom-Json
$metadata.version = $version
if ($alpha) {
    $metadata.id = if ($Rewrite) { 'alphamp-rewrite' } else { 'alphamp' }
    $metadata.name = if ($Rewrite) { 'AlphaMP Rewrite' } else { 'AlphaMP' }
    $fabricNumber = (($GameVersion.Split('-')[0].Substring(3) -split '[._]') | ForEach-Object { [int]$_ }) -join '.'
    $normalized = "1.0.0-alpha.$fabricNumber"
    $versionMetadata = "$build/port-$port/version.json"
    $accepted = @($GameVersion, $normalized)
    if (Test-Path $versionMetadata) { $accepted += (Get-Content $versionMetadata -Raw | ConvertFrom-Json).normalizedVersion }
    $metadata.depends.minecraft = @($accepted | Select-Object -Unique)
} elseif ($march) { $metadata.depends.minecraft = @("0.31." + $port) }
$metadata | ConvertTo-Json -Depth 8 | Set-Content "$resources/fabric.mod.json" -Encoding ascii
if ($transition -or $GameVersion -in @('inf-20100227-1433', 'inf-20100316', 'inf-20100320')) {
    $mixins = Get-Content "$resources/infdevmp.mixins.json" -Raw | ConvertFrom-Json
    if ($march) { $mixins.client += 'BowHooks' }
    if (!$march) { $mixins.client += 'EarlyFarmlandHooks' }
    if ($transition -or $GameVersion -in @('inf-20100227-1433', 'inf-20100320')) { $mixins.client += @('ContainerBlockHooks', 'ContainerScreenHooks') }
    if ($alpha -or $port.CompareTo('20100327') -ge 0) { $mixins.client += 'FarmTickHooks' }
    if ($alpha -or $port.CompareTo('20100413') -ge 0) { $mixins.client += 'NaturalSpawnerHooks' }
    if ($alpha -or $port.CompareTo('20100618') -ge 0) { $mixins.client += 'MinecartHooks' }
    if ($alpha) {
        $mixins.client += @('AlphaRedstoneHooks', 'AlphaCircuitControls', 'AlphaCircuitChunk', 'AlphaPressurePlate')
        if ($Rewrite -and (Select-String -Quiet -Path "$build/port-$port/mappings.tiny" -Pattern 'C_56739928$')) {
            $mixins.client += 'AlphaBoatItemHooks'
        }
    }
    $mixins | ConvertTo-Json -Depth 8 | Set-Content "$resources/infdevmp.mixins.json" -Encoding ascii
}
Set-Content "$resources/indevmp-build.txt" $GameVersion -Encoding ascii
if ($Rewrite) { Set-Content "$resources/alphamp-rewrite.txt" 'preview' -Encoding ascii }
& "$JdkBin/javac.exe" --release 8 -proc:none -cp "$intermediary;$classpath" -d $classes @sources
if ($LASTEXITCODE) { throw 'Infdev client compilation failed.' }
$jar = "$destinationPath/$artifact-client-$version-$GameVersion.jar"
& "$JdkBin/jar.exe" cf $jar -C $classes . -C $resources .
if ($LASTEXITCODE) { throw 'Infdev client packaging failed.' }
Write-Output $jar
