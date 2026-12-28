<#
.SYNOPSIS
    拾光（手机版 / TV 版）ADB 局域网无线一键推送安装脚本。
.DESCRIPTION
    无需安装 Android Studio 或模拟器，首次运行自动拉取官方轻量 platform-tools（约 10MB），
    支持无线连接手机或智能电视/电视盒子，自动从 GitHub Releases 拉取最新 APK 或使用本地 APK，
    执行覆盖安装并自动启动应用。
.PARAMETER Target
    安装目标类型：android（手机版）或 tv（电视版）。
.PARAMETER DeviceIp
    设备局域网 IP（支持带端口，如 192.168.1.88:5555；不带端口默认 5555）。
.PARAMETER ApkPath
    可选本地 APK 文件路径；留空时自动从 GitHub Releases 下载最新安装包。
.PARAMETER GitHubToken
    可选 GitHub 只读 Token（私有仓库自动下载最新 Release 时必填，也可通过环境变量 GITHUB_TOKEN 传入）。
.EXAMPLE
    .\scripts\adb-push.ps1 -Target tv -DeviceIp 192.168.1.88
.EXAMPLE
    .\scripts\adb-push.ps1 -Target android -DeviceIp 192.168.1.66:37891 -ApkPath .\ShiGuang-android.apk
#>
param(
    [ValidateSet("android", "tv")]
    [string]$Target = "",
    [string]$DeviceIp = "",
    [string]$ApkPath = "",
    [string]$GitHubToken = $env:GITHUB_TOKEN,
    [string]$Repo = "gudaqi/MyDramaTV"
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$AdbDir = Join-Path $ScriptDir ".adb"
$CacheDir = Join-Path $ScriptDir ".cache"
$StateFile = Join-Path $CacheDir "last_targets.json"
New-Item -ItemType Directory -Force -Path $CacheDir | Out-Null

# Ensure-Adb 返回可用的 adb.exe 绝对路径，若本机未安装则自动下载官方精简 platform-tools。
function Ensure-Adb {
    $sysAdb = Get-Command adb -ErrorAction SilentlyContinue
    if ($sysAdb) {
        return $sysAdb.Source
    }
    $localAdb = Join-Path $AdbDir "platform-tools\adb.exe"
    if (Test-Path $localAdb) {
        return $localAdb
    }
    Write-Host "[1/4] 本机未检测到 adb，正在下载 Google 官方轻量 platform-tools（约 10MB）..." -ForegroundColor Cyan
    New-Item -ItemType Directory -Force -Path $AdbDir | Out-Null
    $zipPath = Join-Path $AdbDir "platform-tools.zip"
    Invoke-WebRequest -Uri "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zipPath -UseBasicParsing
    Expand-Archive -Path $zipPath -DestinationPath $AdbDir -Force
    Remove-Item $zipPath -Force -ErrorAction SilentlyContinue
    if (-not (Test-Path $localAdb)) {
        throw "自动下载 platform-tools 失败，请检查网络或手动安装 adb。"
    }
    return $localAdb
}

# Load-SavedState 读取上次成功推送的设备 IP 记忆。
function Load-SavedState {
    if (Test-Path $StateFile) {
        try {
            return Get-Content $StateFile -Raw -Encoding UTF8 | ConvertFrom-Json
        } catch {}
    }
    return [PSCustomObject]@{ androidIp = ""; tvIp = "" }
}

# Save-State 持久化本次推送的设备 IP，方便下次一键回车复用。
function Save-State($state) {
    $state | ConvertTo-Json | Set-Content $StateFile -Encoding UTF8
}

# Download-LatestReleaseApk 从 GitHub Releases 拉取指定标签下的最新 APK 安装包。
function Download-LatestReleaseApk([string]$repoName, [string]$tagName, [string]$token) {
    $headers = @{
        "Accept"     = "application/vnd.github+json"
        "User-Agent" = "MyDramaTV-AdbPush"
    }
    if (-not [string]::IsNullOrWhiteSpace($token)) {
        $headers["Authorization"] = "Bearer $($token.Trim())"
    }
    $apiUrl = "https://api.github.com/repos/$repoName/releases/tags/$tagName"
    Write-Host "[2/4] 正在查询 GitHub Release ($tagName)..." -ForegroundColor Cyan
    $rel = Invoke-RestMethod -Uri $apiUrl -Headers $headers -Method Get
    $apkAssets = @($rel.assets | Where-Object { $_.name -like "*.apk" })
    $asset = $apkAssets | Where-Object { $_.name -like "ShiGuang*.apk" } | Select-Object -First 1
    if (-not $asset) {
        $asset = $apkAssets | Sort-Object updated_at -Descending | Select-Object -First 1
    }
    if (-not $asset) {
        throw "Release $tagName 中未找到 .apk 附件。"
    }
    $outApk = Join-Path $CacheDir $asset.name
    Write-Host "[2/4] 正在下载 $($asset.name) ($([math]::Round($asset.size / 1MB, 1)) MB)..." -ForegroundColor Cyan
    if (-not [string]::IsNullOrWhiteSpace($token)) {
        $dlHeaders = @{
            "Accept"        = "application/octet-stream"
            "Authorization" = "Bearer $($token.Trim())"
            "User-Agent"    = "MyDramaTV-AdbPush"
        }
        Invoke-WebRequest -Uri $asset.url -Headers $dlHeaders -OutFile $outApk -UseBasicParsing
    } else {
        $mirrorOk = $false
        foreach ($prefix in @("https://gh-proxy.org/", "https://hk.gh-proxy.org/", "")) {
            try {
                Invoke-WebRequest -Uri "$prefix$($asset.browser_download_url)" -OutFile $outApk -UseBasicParsing
                $mirrorOk = $true
                break
            } catch {}
        }
        if (-not $mirrorOk) {
            throw "下载安装包失败，请检查网络后重试。"
        }
    }
    return $outApk
}

$state = Load-SavedState

if ([string]::IsNullOrWhiteSpace($Target)) {
    $choice = Read-Host "请选择推送目标 [1] 手机版 (android)  [2] 电视版 (tv)（默认 2）"
    $Target = if ($choice -eq "1") { "android" } else { "tv" }
}

$defaultIp = if ($Target -eq "tv") { $state.tvIp } else { $state.androidIp }
if ([string]::IsNullOrWhiteSpace($DeviceIp)) {
    $prompt = if ($defaultIp) { "请输入设备局域网 IP（直接回车使用上次：$defaultIp）" } else { "请输入设备局域网 IP（如 192.168.1.88 或 192.168.1.88:5555）" }
    $inputIp = Read-Host $prompt
    $DeviceIp = if ([string]::IsNullOrWhiteSpace($inputIp)) { $defaultIp } else { $inputIp.Trim() }
}
if ([string]::IsNullOrWhiteSpace($DeviceIp)) {
    throw "设备 IP 不能为空。"
}
if ($DeviceIp -notmatch ":\d+$") {
    $DeviceIp = "$DeviceIp`:5555"
}

$adb = Ensure-Adb

if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $tag = if ($Target -eq "tv") { "latest-tv" } else { "latest" }
    if ([string]::IsNullOrWhiteSpace($GitHubToken)) {
        $GitHubToken = Read-Host "私有仓库请粘贴 GitHub 只读 Token（公开仓库直接回车，或粘贴本地 .apk 路径）"
        if ($GitHubToken -and (Test-Path $GitHubToken.Trim('"'))) {
            $ApkPath = $GitHubToken.Trim('"')
            $GitHubToken = ""
        }
    }
    if ([string]::IsNullOrWhiteSpace($ApkPath)) {
        $ApkPath = Download-LatestReleaseApk -repoName $Repo -tagName $tag -token $GitHubToken
    }
}

if (-not (Test-Path $ApkPath)) {
    throw "找不到 APK 文件：$ApkPath"
}

Write-Host "[3/4] 正在无线连接设备 $DeviceIp ..." -ForegroundColor Cyan
& $adb connect $DeviceIp
if ($LASTEXITCODE -ne 0) {
    throw "ADB 连接失败，请确认设备与电脑在同一 Wi-Fi 且已开启「ADB / 无线调试」。"
}

if ($Target -eq "tv") { $state.tvIp = $DeviceIp } else { $state.androidIp = $DeviceIp }
Save-State $state

Write-Host "[4/4] 正在无线覆盖安装 $(Split-Path -Leaf $ApkPath) ..." -ForegroundColor Cyan
& $adb -s $DeviceIp install -r -d $ApkPath
if ($LASTEXITCODE -ne 0) {
    throw "安装失败，请在手机/电视屏幕上确认允许 USB/ADB 安装提示后重试。"
}

$pkg = if ($Target -eq "tv") { "com.mydramatv.tv" } else { "com.mydramatv.android" }
& $adb -s $DeviceIp shell am start -n "$pkg/.MainActivity" | Out-Null
Write-Host "推送安装成功！已在设备 $DeviceIp 上自动启动 $pkg。" -ForegroundColor Green
