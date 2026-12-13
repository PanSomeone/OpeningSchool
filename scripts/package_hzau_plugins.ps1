# 构建并打包全部 9 个华农原生插件为 .osplugin，输出到 plugins/ 与 dist/（不再内嵌进 APK assets），
# 并自动刷新 feature/plugins/src/main/assets/market_catalog.json 与 market/catalog.json（Gitee 优先 + GitHub 备用，无示例模块）。
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$Root = Split-Path -Parent $PSScriptRoot
$AssetsCatalog = Join-Path $Root "feature\plugins\src\main\assets\market_catalog.json"
$RootCatalog = Join-Path $Root "market\catalog.json"
$PluginsOutDir = Join-Path $Root "plugins"
$DistDir = Join-Path $Root "dist"
New-Item -ItemType Directory -Force -Path $PluginsOutDir | Out-Null
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

# 确保 APK assets 目录不残留任何内置 .osplugin
Get-ChildItem -Path (Join-Path $Root "feature\plugins\src\main\assets") -Filter "*.osplugin" -ErrorAction SilentlyContinue | Remove-Item -Force

# 自动定位 Android SDK 中的最新 d8.bat（用于把 mergeProjectDexDebug 分片合并为单个 classes.dex）
$localProps = Join-Path $Root "local.properties"
$sdkDir = ""
if (Test-Path $localProps) {
    $line = Get-Content $localProps | Where-Object { $_ -match "^sdk\.dir=" } | Select-Object -First 1
    if ($line) { $sdkDir = ($line -replace "^sdk\.dir=", "").Replace("\:", ":").Replace("\\", "\").Trim() }
}
if (-not $sdkDir -and $env:ANDROID_HOME) { $sdkDir = $env:ANDROID_HOME }
$d8Bat = Get-ChildItem -Path (Join-Path $sdkDir "build-tools") -Filter "d8.bat" -Recurse -ErrorAction Stop |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
if (-not $d8Bat) { throw "未在 Android SDK 中找到 d8.bat" }
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"

$PluginSpecs = @(
    @{ moduleDir = "calendar";       manifestDir = "hzau-calendar";  id = "hzau.calendar";  category = "校园信息" },
    @{ moduleDir = "hzau-health";    manifestDir = "hzau-health";    id = "hzau.health";    category = "校园运动" },
    @{ moduleDir = "hzau-utilities"; manifestDir = "hzau-utilities"; id = "hzau.utilities"; category = "校园生活" },
    @{ moduleDir = "hzau-mobility";  manifestDir = "hzau-mobility";  id = "hzau.mobility";  category = "出行服务" },
    @{ moduleDir = "hzau-freeroom";  manifestDir = "hzau-freeroom";  id = "hzau.freeroom";  category = "学习工具" },
    @{ moduleDir = "hzau-library";   manifestDir = "hzau-library";   id = "hzau.library";   category = "学习工具" },
    @{ moduleDir = "hzau-exams";     manifestDir = "hzau-exams";     id = "hzau.exams";     category = "教务学业" },
    @{ moduleDir = "hzau-venues";    manifestDir = "hzau-venues";    id = "hzau.venues";    category = "校园运动" },
    @{ moduleDir = "hzau-affairs";   manifestDir = "hzau-affairs";   id = "hzau.affairs";   category = "校园服务" }
)

$PackagedEntries = @()

foreach ($spec in $PluginSpecs) {
    $moduleDir = $spec.moduleDir
    $manifestDir = $spec.manifestDir
    $id = $spec.id
    $manifestPath = Join-Path $Root "market\samples\$manifestDir\plugin.json"
    if (-not (Test-Path $manifestPath)) {
        throw "未找到清单文件: $manifestPath"
    }
    $dexCandidates = Get-ChildItem -Path (Join-Path $Root "plugin\$moduleDir\build\intermediates\dex\debug\mergeProjectDexDebug") -Filter "classes.dex" -Recurse -ErrorAction Stop
    if (-not $dexCandidates) {
        throw "未找到编译产物 classes.dex: plugin/$moduleDir"
    }

    $mergeDir = Join-Path $DistDir "_merge_$moduleDir"
    if (Test-Path $mergeDir) { Remove-Item $mergeDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $mergeDir | Out-Null

    if ($dexCandidates.Count -eq 1) {
        $mergedDex = $dexCandidates[0].FullName
    } else {
        $dexArgs = @("--min-api", "26", "--output", $mergeDir) + ($dexCandidates | ForEach-Object { $_.FullName })
        & $d8Bat @dexArgs
        if ($LASTEXITCODE -ne 0) { throw "d8 合并 $id classes.dex 失败" }
        $mergedDex = Join-Path $mergeDir "classes.dex"
    }

    $manifest = Get-Content $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $pkgFileName = "$id-$($manifest.version).osplugin"
    $pluginOut = Join-Path $PluginsOutDir $pkgFileName
    $distOut = Join-Path $DistDir $pkgFileName

    # 清理旧版本同名插件包
    Get-ChildItem -Path $PluginsOutDir -Filter "$id-*.osplugin" -ErrorAction SilentlyContinue | Remove-Item -Force
    Get-ChildItem -Path $DistDir -Filter "$id-*.osplugin" -ErrorAction SilentlyContinue | Remove-Item -Force

    $zip = [System.IO.Compression.ZipFile]::Open($pluginOut, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $manifestPath, "plugin.json", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $mergedDex, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    } finally {
        $zip.Dispose()
    }
    Copy-Item $pluginOut $distOut -Force
    Remove-Item $mergeDir -Recurse -Force -ErrorAction SilentlyContinue

    $hash = (Get-FileHash -Algorithm SHA256 -Path $pluginOut).Hash.ToLowerInvariant()
    $size = (Get-Item $pluginOut).Length

    Write-Host ("[OK] {0,-16} v={1,-6} size={2,6} bytes  sha256={3}" -f $id, $manifest.version, $size, $hash)
    $PackagedEntries += [ordered]@{
        id          = $manifest.id
        name        = $manifest.name
        description = $manifest.description
        category    = $spec.category
        version     = $manifest.version
        url         = "https://gitee.com/PanSomeone/OpeningSchool/raw/main/plugins/$pkgFileName"
        fallbackUrl = "https://raw.githubusercontent.com/PanSomeone/OpeningSchool/main/plugins/$pkgFileName"
        sha256      = $hash
        sizeBytes   = [long]$size
        iconKey     = $manifest.iconKey
        type        = "module"
    }
}

function Write-CatalogJson([string]$Path, [array]$Items) {
    $catalog = [ordered]@{
        version = 2
        plugins = $Items
    }
    $jsonText = $catalog | ConvertTo-Json -Depth 6
    [System.IO.File]::WriteAllText($Path, $jsonText + "`n", (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "[UPDATED] $Path (total plugins: $($catalog.plugins.Count))"
}

Write-CatalogJson -Path $AssetsCatalog -Items $PackagedEntries
Write-CatalogJson -Path $RootCatalog -Items $PackagedEntries
