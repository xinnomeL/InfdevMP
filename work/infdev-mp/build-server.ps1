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
$alpha = $GameVersion.StartsWith('a1.')
if ($Rewrite -and !$alpha) { throw 'The AlphaMP rewrite requires an Alpha build.' }
$artifact = if ($Rewrite) { 'alphamp-rewrite' } elseif ($alpha) { 'alphamp' } else { 'infdevmp' }
$port = if ($alpha) { $GameVersion } else { $GameVersion.Substring(4) }
$version = $Release
$shared = (Resolve-Path "$PSScriptRoot/../indev-coop").Path
$classes = (New-Item -ItemType Directory -Force "$PSScriptRoot/build/server-classes-$artifact-$GameVersion").FullName
$profile = (New-Item -ItemType Directory -Force "$PSScriptRoot/build/server-profile-$artifact-$GameVersion").FullName
$destinationPath = (New-Item -ItemType Directory -Force $Destination).FullName
Set-Content "$profile/indevmp-build.txt" $GameVersion -Encoding ascii
if ($Rewrite) { Set-Content "$profile/alphamp-rewrite.txt" 'preview' -Encoding ascii }
if ($alpha -or $port.CompareTo('20100624') -ge 0) {
    $aliases = "$profile/infdev-native-aliases.tsv"
    python "$PSScriptRoot/build-native-aliases.py" "$PSScriptRoot/build/port-20100618/mappings.tiny" "$PSScriptRoot/build/port-$port/mappings.tiny" $aliases
    if ($LASTEXITCODE) { throw 'Infdev native aliases could not be built.' }
}

$names = @(
    'BuildProfile', 'ChunkWorld', 'DedicatedServer', 'EntityKind', 'FiniteTerrain', 'GameJarLocator',
    'IndevMenu', 'IndevWorld', 'LegacyTerrain', 'MenuKind', 'MenuTransfer', 'NativeIndev', 'NativeProjection',
    'NativeTickBridge', 'Peer', 'Pose', 'ServerLog', 'ServerProperties', 'ServerWorld', 'StackData', 'Wire'
)
$sources = @($names | ForEach-Object { "$shared/src/coop/$_.java" })
$sources += @(Get-ChildItem "$PSScriptRoot/src/coop" -Filter '*.java' | Select-Object -ExpandProperty FullName)
& "$JdkBin/javac.exe" --release 8 -proc:none -cp "$shared/build/asm-classes" -d $classes @sources
if ($LASTEXITCODE) { throw 'Infdev server compilation failed.' }
$jar = "$destinationPath/$artifact-server-$version-$GameVersion.jar"
& "$JdkBin/jar.exe" cfe $jar coop.DedicatedServer -C $classes . -C $profile . -C "$shared/build/asm-classes" org -C $shared ASM-LICENSE.txt
if ($LASTEXITCODE) { throw 'Infdev server packaging failed.' }
Write-Output $jar
