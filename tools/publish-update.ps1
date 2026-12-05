param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('web', 'apk')]
    [string]$Mode,

    [int]$WebCode = 0,
    [string]$WebVersion = '',
    [string]$WebNotes = '',
    [string]$ApkNotes = '',
    [int]$MinApkCode = 10,
    [string]$Repo = 'bendanxiaogou520/hfut-assistant-updates'
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Invoke-Native {
    param(
        [Parameter(Mandatory = $true)]
        [scriptblock]$Cmd
    )
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $global:LASTEXITCODE = 0
        & $Cmd 2>&1 | Out-Host
        return $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
}

$ghExe = 'C:\Program Files\GitHub CLI\gh.exe'
$appDir = Split-Path -Parent $PSScriptRoot
$webHtmlPath = Join-Path $appDir 'web\index.html'
$badgePath = Join-Path $appDir 'web\hfut_badge.svg'
$gradlePath = Join-Path $appDir 'app\build.gradle'

if (-not (Test-Path $webHtmlPath)) { throw "Missing $webHtmlPath" }
if (-not (Test-Path $gradlePath)) { throw "Missing $gradlePath" }

$gradleText = Get-Content $gradlePath -Raw -Encoding UTF8
$vcMatch = [regex]::Match($gradleText, 'versionCode\s+(\d+)')
$vnMatch = [regex]::Match($gradleText, 'versionName\s+"([^"]+)"')
if (-not $vcMatch.Success -or -not $vnMatch.Success) {
    throw "Cannot parse versionCode/versionName from $gradlePath"
}
$apkCode = [int]$vcMatch.Groups[1].Value
$apkVersion = $vnMatch.Groups[1].Value
$apkDistPath = Join-Path $appDir "dist\工大助手_v$apkVersion.apk"

$webSha256 = (Get-FileHash $webHtmlPath -Algorithm SHA256).Hash.ToLowerInvariant()

$tmpRoot = Join-Path $env:TEMP ('hfut-updates-pub-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
$tmpApkCopy = $null

try {
    $cloneCode = Invoke-Native { & $ghExe repo clone $Repo $tmpRoot -- --depth 1 }
    if ($cloneCode -ne 0 -or -not (Test-Path (Join-Path $tmpRoot '.git'))) {
        if (Test-Path $tmpRoot) { Remove-Item $tmpRoot -Recurse -Force -ErrorAction SilentlyContinue }
        New-Item -ItemType Directory -Path $tmpRoot -Force | Out-Null
        if ((Invoke-Native { git -C $tmpRoot init -b main }) -ne 0) { throw 'git init failed' }
        if ((Invoke-Native { git -C $tmpRoot remote add origin "https://github.com/$Repo.git" }) -ne 0) { throw 'git remote add failed' }
    } else {
        Invoke-Native { git -C $tmpRoot checkout -B main } | Out-Null
    }

    Invoke-Native { git -C $tmpRoot config user.name 'bendanxiaogou520' } | Out-Null
    Invoke-Native { git -C $tmpRoot config user.email 'bendanxiaogou520@users.noreply.github.com' } | Out-Null

    $oldManifest = $null
    $manifestPath = Join-Path $tmpRoot 'version.json'
    if (Test-Path $manifestPath) {
        try {
            $oldManifest = Get-Content $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
        } catch {
            $oldManifest = $null
        }
    }

    if ($WebCode -le 0) {
        if ($oldManifest -and $oldManifest.webCode) {
            $WebCode = ([int]$oldManifest.webCode) + 1
        } else {
            $WebCode = 1
        }
    }
    if (-not $WebVersion) {
        $WebVersion = "$apkVersion.$WebCode"
    }

    $webOutDir = Join-Path $tmpRoot 'web'
    New-Item -ItemType Directory -Path $webOutDir -Force | Out-Null
    Copy-Item $webHtmlPath (Join-Path $webOutDir 'index.html') -Force
    if (Test-Path $badgePath) {
        Copy-Item $badgePath (Join-Path $webOutDir 'hfut_badge.svg') -Force
    }

    $rawWebBase = "https://raw.githubusercontent.com/$Repo/main/web/index.html"
    $webTagUrl = "https://cdn.jsdmirror.com/gh/$Repo@web-$WebCode/web/index.html"
    $webUrls = @(
        "https://gh-proxy.org/$rawWebBase",
        $webTagUrl,
        "https://gh-proxy.com/$rawWebBase",
        "https://fastly.jsdelivr.net/gh/$Repo@web-$WebCode/web/index.html",
        $rawWebBase
    )

    $finalApkCode = if ($oldManifest -and $oldManifest.apkCode) { [int]$oldManifest.apkCode } else { $apkCode }
    $finalApkVersion = if ($oldManifest -and $oldManifest.apkVersion) { [string]$oldManifest.apkVersion } else { $apkVersion }
    $finalApkNotes = if ($oldManifest -and $oldManifest.apkNotes) { [string]$oldManifest.apkNotes } else { '' }
    $finalApkSha256 = if ($oldManifest -and $oldManifest.apkSha256) { [string]$oldManifest.apkSha256 } else { '' }
    $finalApkSize = if ($oldManifest -and $oldManifest.apkSize) { [int64]$oldManifest.apkSize } else { 0 }
    $finalApkUrls = if ($oldManifest -and $oldManifest.apkUrls) { @($oldManifest.apkUrls) } else { @() }

    $apkAssetName = "hfut-assistant-v$apkVersion.apk"
    $releaseTag = "v$apkVersion"

    if ($Mode -eq 'apk') {
        if (-not (Test-Path $apkDistPath)) {
            throw "Missing APK: $apkDistPath"
        }
        $apkItem = Get-Item $apkDistPath
        $finalApkCode = $apkCode
        $finalApkVersion = $apkVersion
        $finalApkSha256 = (Get-FileHash $apkDistPath -Algorithm SHA256).Hash.ToLowerInvariant()
        $finalApkSize = [int64]$apkItem.Length
        $finalApkNotes = if ($ApkNotes) { $ApkNotes } else { "客户端升级至 v$apkVersion" }
        $ghReleaseUrl = "https://github.com/$Repo/releases/download/$releaseTag/$apkAssetName"
        $finalApkUrls = @(
            "https://gh-proxy.org/$ghReleaseUrl",
            "https://gh-proxy.com/$ghReleaseUrl",
            $ghReleaseUrl
        )
        $tmpApkCopy = Join-Path $env:TEMP $apkAssetName
        Copy-Item $apkDistPath $tmpApkCopy -Force
    }

    $readmePath = Join-Path $tmpRoot 'README.md'
    if (-not (Test-Path $readmePath)) {
        [IO.File]::WriteAllText($readmePath, "# HFUT Assistant Updates`n`nPublic OTA web assets and signed APK release channel for HFUT Assistant.`n", [Text.UTF8Encoding]::new($false))
    }

    $manifestObj = [ordered]@{
        schema     = 1
        updatedAt  = (Get-Date).ToString('yyyy-MM-ddTHH:mm:sszzz')
        apkCode    = $finalApkCode
        apkVersion = $finalApkVersion
        apkNotes   = $finalApkNotes
        apkSha256  = $finalApkSha256
        apkSize    = $finalApkSize
        apkUrls    = $finalApkUrls
        minApkCode = $MinApkCode
        webCode    = $WebCode
        webVersion = $WebVersion
        webNotes   = $(if ($WebNotes) { $WebNotes } else { "界面更新至 #$WebCode" })
        webSha256  = $webSha256
        webUrls    = $webUrls
    }
    $manifestJson = $manifestObj | ConvertTo-Json -Depth 6
    [IO.File]::WriteAllText($manifestPath, $manifestJson, [Text.UTF8Encoding]::new($false))

    if ((Invoke-Native { git -C $tmpRoot add -A }) -ne 0) { throw 'git add failed' }
    $status = git -C $tmpRoot status --porcelain
    if ($status) {
        if ((Invoke-Native { git -C $tmpRoot commit -m "release: web #$WebCode (apk v$finalApkVersion)" }) -ne 0) {
            throw 'git commit failed'
        }
    }

    $webTag = "web-$WebCode"
    if ((Invoke-Native { git -C $tmpRoot tag -f $webTag }) -ne 0) { throw 'git tag failed' }
    if ((Invoke-Native { git -C $tmpRoot push -u origin main --force }) -ne 0) { throw 'git push main failed' }
    if ((Invoke-Native { git -C $tmpRoot push origin $webTag --force }) -ne 0) { throw 'git push tag failed' }

    if ($Mode -eq 'apk') {
        $relNotes = if ($ApkNotes) { $ApkNotes } else { "工大助手 v$apkVersion" }
        $viewCode = Invoke-Native { & $ghExe release view $releaseTag --repo $Repo }
        if ($viewCode -eq 0) {
            if ((Invoke-Native { & $ghExe release upload $releaseTag $tmpApkCopy --repo $Repo --clobber }) -ne 0) {
                throw 'gh release upload failed'
            }
        } else {
            if ((Invoke-Native { & $ghExe release create $releaseTag $tmpApkCopy --repo $Repo --title "工大助手 v$apkVersion" --notes $relNotes }) -ne 0) {
                throw 'gh release create failed'
            }
        }
    }

    try {
        Invoke-WebRequest -Uri "https://purge.jsdelivr.net/gh/$Repo@main/version.json" -TimeoutSec 8 -UseBasicParsing | Out-Null
        Invoke-WebRequest -Uri "https://purge.jsdelivr.net/gh/$Repo@main/web/index.html" -TimeoutSec 8 -UseBasicParsing | Out-Null
    } catch {
        Write-Warning "CDN purge skipped: $($_.Exception.Message)"
    }

    Write-Host "PUBLISH_OK mode=$Mode apk=v$finalApkVersion($finalApkCode) web=#$WebCode($WebVersion) webSha=$webSha256"
} finally {
    if ($tmpApkCopy -and (Test-Path $tmpApkCopy)) {
        Remove-Item $tmpApkCopy -Force -ErrorAction SilentlyContinue
    }
    if (Test-Path $tmpRoot) {
        Remove-Item $tmpRoot -Recurse -Force -ErrorAction SilentlyContinue
    }
}
