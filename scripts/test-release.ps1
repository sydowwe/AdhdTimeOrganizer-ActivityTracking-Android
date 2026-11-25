<#
.SYNOPSIS
    Bump the app version, tag it, build it and install it on the phone connected through adb. Never pushes.

.DESCRIPTION
    A test release: for the phone on your desk, a debug build, against the debug build type's server in
    app/build.gradle.kts (the test server). A release for production is a different script (prod-release.ps1).

      1. refuses a dirty tree (the tag must describe what gets installed) unless -AllowDirty
      2. versionCode + 1 and versionName bumped (patch by default) in app/build.gradle.kts
      3. testDebugUnitTest + assembleDebug; a failure restores the version file and commits nothing
      4. one commit that touches only app/build.gradle.kts, and an annotated tag vX.Y.Z on it
      5. adb install -r on the one connected phone, then reads the installed version back

    -NoBump builds and installs the current version with no commit and no tag (dev iteration).
    It never uninstalls: an uninstall deletes the outbox. A signature mismatch stops with a message.

    -Publish also uploads the build to the test server (decision 28-k-1), between steps 3 and 4: the phone downloads
    it from the web app's /android page, and every debug build already installed is told by its update check. The
    key is the user environment variable ANDROID_TEST_RELEASE_UPLOAD_KEY (the test server's ANDROID_RELEASE_UPLOAD_KEY).
    Only a bumped, clean build is published, so the tag is exactly what phones install. A failed upload restores the
    version file and commits nothing, as a failed build does; nothing is ever pushed to git.
    The rules are in CLAUDE.md, section "Versioning".

.EXAMPLE
    ./scripts/test-release.ps1                  # patch bump, tag, build, install
    ./scripts/test-release.ps1 -Bump minor      # 1.1.1 -> 1.2.0
    ./scripts/test-release.ps1 -Version 2.0.0   # explicit versionName (versionCode is still +1)
    ./scripts/test-release.ps1 -NoBump          # just rebuild and reinstall
    ./scripts/test-release.ps1 -Bump minor -Publish   # and put it on the test server's download page
#>
[CmdletBinding()]
param(
    [ValidateSet('patch', 'minor', 'major')]
    [string] $Bump = 'patch',
    [string] $Version,
    [switch] $NoBump,
    [switch] $NoInstall,
    [switch] $SkipTests,
    [switch] $AllowDirty,
    [switch] $Publish,
    [string] $Serial,
    [string] $Trailer
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$gradleFile = Join-Path $root 'app\build.gradle.kts'
$buildConfigFile = Join-Path $root 'app\build\generated\source\buildConfig\debug\com\timeorganizer\usagetracker\BuildConfig.java'
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
$prodRoot = 'https://backend.adhdtimeorganizer.com/'
$uploadKeyVariable = 'ANDROID_TEST_RELEASE_UPLOAD_KEY'
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Fail([string] $message) {
    Write-Host "test-release: $message" -ForegroundColor Red
    exit 1
}

# curl.exe rather than Invoke-WebRequest, as in prod-release.ps1: a raw binary body and a status code instead of an
# exception. Returns the status (0 when there was no answer) and the body. The key goes in a header file, never on
# the command line, where other processes could read it.
function Invoke-Curl([string[]] $curlArgs, [string] $headerLine) {
    # curl writes errors to stderr; under Windows PowerShell 5.1 with 'Stop' that would throw mid-run.
    $ErrorActionPreference = 'Continue'
    $bodyFile = [System.IO.Path]::GetTempFileName()
    $headerFile = $null
    try {
        $all = @('-sS', '-o', $bodyFile, '-w', '%{http_code}', '--max-time', '300')
        if ($headerLine) {
            $headerFile = [System.IO.Path]::GetTempFileName()
            [System.IO.File]::WriteAllText($headerFile, "$headerLine`n", $utf8)
            $all += @('-H', "@$headerFile")
        }
        $output = @(& curl.exe @all @curlArgs 2>&1 | ForEach-Object { "$_" })
        $status = 0
        [void] [int]::TryParse((($output | Select-Object -Last 1) -replace '\D', ''), [ref] $status)
        $body = if (Test-Path $bodyFile) { [System.IO.File]::ReadAllText($bodyFile) } else { '' }
        return [pscustomobject] @{ Status = $status; Body = $body; Error = (($output | Select-Object -SkipLast 1) -join "`n") }
    } finally {
        Remove-Item $bodyFile -ErrorAction SilentlyContinue
        if ($headerFile) { Remove-Item $headerFile -ErrorAction SilentlyContinue }
    }
}

# Not named Git: command names are case-insensitive, so `& git` inside a function called Git calls itself forever.
function Invoke-Git {
    $output = & git -C $root @args 2>&1
    if ($LASTEXITCODE -ne 0) { Fail "git $($args -join ' ') failed:`n$output" }
    return $output
}

# ---- the current version ----------------------------------------------------------------------------------
$gradle = [System.IO.File]::ReadAllText($gradleFile)
$codeMatch = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)')
$nameMatch = [regex]::Match($gradle, 'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"')
$idMatch = [regex]::Match($gradle, 'applicationId\s*=\s*"([^"]+)"')
if (-not $codeMatch.Success -or -not $nameMatch.Success -or -not $idMatch.Success) {
    Fail 'app/build.gradle.kts must hold versionCode = N, versionName = "X.Y.Z" and applicationId literally'
}
$package = $idMatch.Groups[1].Value
$oldCode = [int] $codeMatch.Groups[1].Value
$parts = @([int] $nameMatch.Groups[1].Value, [int] $nameMatch.Groups[2].Value, [int] $nameMatch.Groups[3].Value)
$oldName = $parts -join '.'

if ($NoBump) {
    $newCode = $oldCode
    $newName = $oldName
} else {
    $newCode = $oldCode + 1
    if ($Version) {
        if ($Version -notmatch '^\d+\.\d+\.\d+$') { Fail "-Version must be X.Y.Z, got '$Version'" }
        if ($Version -eq $oldName) { Fail "-Version $Version is already the current version" }
        $newName = $Version
    } else {
        switch ($Bump) {
            'major' { $parts = @(($parts[0] + 1), 0, 0) }
            'minor' { $parts = @($parts[0], ($parts[1] + 1), 0) }
            'patch' { $parts = @($parts[0], $parts[1], ($parts[2] + 1)) }
        }
        $newName = $parts -join '.'
    }
    $tag = "v$newName"
    if (Invoke-Git tag -l $tag) { Fail "tag $tag already exists" }

    $dirty = Invoke-Git status --porcelain --untracked-files=no
    if ($dirty -and -not $AllowDirty) {
        Fail ("uncommitted changes would be in the APK but not in the tag:`n$($dirty -join "`n")`n" +
            'Commit them first, or pass -AllowDirty to tag anyway.')
    }
    if ($dirty) { Write-Host 'test-release: WARNING - the tag will not contain the uncommitted changes above.' -ForegroundColor Yellow }
}

# ---- -Publish: checked before the build, so a missing key costs nothing ------------------------------------
$uploadKey = $null
if ($Publish) {
    if ($NoBump) { Fail '-Publish needs a bump: a published build is a named version, with its tag. Drop -NoBump.' }
    if ($dirty) { Fail '-Publish refuses a dirty tree: phones would install what the tag does not contain. Commit first.' }
    $uploadKey = [Environment]::GetEnvironmentVariable($uploadKeyVariable)
    if (-not $uploadKey) {
        Fail ("$uploadKeyVariable is not set: it is the value the test server's ANDROID_RELEASE_UPLOAD_KEY holds, set once " +
            'as a user environment variable on this PC (CLAUDE.md, Versioning). Or drop -Publish.')
    }
}

# ---- the phone --------------------------------------------------------------------------------------------
function Find-Adb {
    foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)) {
        if ($sdk -and (Test-Path (Join-Path $sdk 'platform-tools\adb.exe'))) { return Join-Path $sdk 'platform-tools\adb.exe' }
    }
    $props = Join-Path $root 'local.properties'
    if (Test-Path $props) {
        $line = Select-String -Path $props -Pattern '^sdk\.dir=(.+)$' | Select-Object -First 1
        if ($line) {
            $sdk = $line.Matches[0].Groups[1].Value -replace '\\\\', '\' -replace '\\:', ':'
            if (Test-Path (Join-Path $sdk 'platform-tools\adb.exe')) { return Join-Path $sdk 'platform-tools\adb.exe' }
        }
    }
    $default = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    if (Test-Path $default) { return $default }
    return $null
}

$adb = Find-Adb
$target = $null
if (-not $NoInstall) {
    if (-not $adb) {
        Write-Host 'test-release: adb not found - the build will not be installed.' -ForegroundColor Yellow
    } else {
        $ready = @(& $adb devices | Select-String "`tdevice$" | ForEach-Object { ($_.Line -split "`t")[0] })
        if ($Serial) {
            if ($ready -notcontains $Serial) { Fail "device $Serial is not connected and authorized" }
            $target = $Serial
        } elseif ($ready.Count -eq 1) {
            $target = $ready[0]
        } elseif ($ready.Count -gt 1) {
            Fail "several devices are connected ($($ready -join ', ')); pass -Serial"
        } else {
            Write-Host 'test-release: no authorized device - the build will not be installed.' -ForegroundColor Yellow
        }
    }
}

# ---- build ------------------------------------------------------------------------------------------------
$original = $gradle
if (-not $NoBump) {
    $edited = [regex]::new('versionCode\s*=\s*\d+').Replace($gradle, "versionCode = $newCode", 1)
    $edited = [regex]::new('versionName\s*=\s*"[^"]+"').Replace($edited, "versionName = `"$newName`"", 1)
    [System.IO.File]::WriteAllText($gradleFile, $edited, $utf8)
}

Write-Host "test-release: $oldName ($oldCode) -> $newName ($newCode)" -ForegroundColor Cyan
Push-Location $root
try {
    # @(...) around the if: a one-element array coming out of it unwraps to a string, which @tasks splats per character.
    $tasks = @(if ($SkipTests) { 'assembleDebug' } else { 'testDebugUnitTest', 'assembleDebug' })
    & .\gradlew.bat @tasks
    $gradleExit = $LASTEXITCODE
} finally {
    Pop-Location
}
if ($gradleExit -ne 0) {
    if (-not $NoBump) { [System.IO.File]::WriteAllText($gradleFile, $original, $utf8) }
    Fail 'the build or the tests failed; the version file is restored and nothing was committed'
}

# ---- where the build points: the debug build type's server, as Gradle generated it -------------------------
$serverMatch = [regex]::Match([System.IO.File]::ReadAllText($buildConfigFile), 'String SERVER_ROOT = "([^"]+)"')
if (-not $serverMatch.Success) { Fail "cannot find SERVER_ROOT in $buildConfigFile" }
$serverRoot = $serverMatch.Groups[1].Value
if ($serverRoot -eq $prodRoot) {
    Write-Host "test-release: WARNING - this build talks to PRODUCTION ($serverRoot)." -ForegroundColor Yellow
}

$aapt = $null
if ($adb) {
    $aapt = Get-ChildItem (Join-Path (Split-Path (Split-Path $adb -Parent) -Parent) 'build-tools') -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name | Select-Object -Last 1
}
if ($aapt) {
    $badging = (& (Join-Path $aapt.FullName 'aapt2.exe') dump badging $apk | Select-String '^package:' | Select-Object -First 1).Line
    if ($badging -notmatch "versionCode='$newCode'" -or $badging -notmatch "versionName='$([regex]::Escape($newName))'") {
        if (-not $NoBump) { [System.IO.File]::WriteAllText($gradleFile, $original, $utf8) }
        Fail "the APK says $badging, expected $newName ($newCode); version file restored"
    }
}

# ---- publish: before the commit and tag, so a failed upload leaves nothing to undo -------------------------
$published = $null
$hash = $null
if ($Publish) {
    function Fail-Publish([string] $message) {
        [System.IO.File]::WriteAllText($gradleFile, $original, $utf8)
        Fail "$message`nThe version file is restored and nothing was committed."
    }
    # A debug build on production's channel would be offered to release builds, which can never install it.
    if ($serverRoot -eq $prodRoot) { Fail-Publish 'this debug build talks to production; -Publish only uploads to the test server' }
    $releaseRoute = "${serverRoot}api/android-release"

    $latest = Invoke-Curl -curlArgs @("$releaseRoute/latest")
    if ($latest.Status -eq 200) {
        $publishedCode = [int] ($latest.Body | ConvertFrom-Json).versionCode
        if ($publishedCode -ge $newCode) { Fail-Publish "$serverRoot already publishes versionCode $publishedCode; this build is $newCode" }
    } elseif ($latest.Status -ne 204) {
        Fail-Publish "$releaseRoute/latest answered $($latest.Status): $($latest.Error)$($latest.Body)"
    }

    $hash = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLowerInvariant()
    Write-Host "test-release: uploading $newName ($newCode) to $releaseRoute" -ForegroundColor Cyan
    $upload = Invoke-Curl -curlArgs @('-X', 'POST', '-H', 'Content-Type: application/vnd.android.package-archive',
        '--data-binary', "@$apk", "${releaseRoute}?versionCode=$newCode&versionName=$newName&sha256=$hash") `
        -headerLine "X-Release-Upload-Key: $uploadKey"
    if ($upload.Status -eq 201) { $published = 'published' }
    elseif ($upload.Status -eq 200) { $published = 'was published already (same file)' }
    elseif ($upload.Status -eq 401) { Fail-Publish "the test server refused the key (401): $uploadKeyVariable is not its ANDROID_RELEASE_UPLOAD_KEY" }
    elseif ($upload.Status -eq 404) { Fail-Publish 'the test server answers 404: ANDROID_RELEASE_UPLOAD_KEY is not set in its environment' }
    else { Fail-Publish "the upload failed (status $($upload.Status)): $($upload.Error)$($upload.Body)" }
}

# ---- commit and tag ---------------------------------------------------------------------------------------
$commit = $null
if (-not $NoBump) {
    $message = "chore: version $newName (code $newCode)"
    if ($Trailer) { $message = "$message`n`n$Trailer" }
    # Native call, not Invoke-Git: a function's $args may swallow the "--" that limits the commit to one file.
    $commitOut = & git -C $root commit -m $message -- app/build.gradle.kts 2>&1
    if ($LASTEXITCODE -ne 0) { Fail "git commit failed:`n$commitOut" }
    Invoke-Git tag -a $tag -m "$newName (code $newCode)" | Out-Null
    $commit = (Invoke-Git rev-parse --short HEAD) | Select-Object -First 1
}

# ---- install ----------------------------------------------------------------------------------------------
$installed = 'not installed'
if ($adb -and $target) {
    $out = (& $adb -s $target install -r $apk 2>&1 | ForEach-Object { "$_" }) -join "`n"
    if ($out -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_FAILED_VERSION_DOWNGRADE') {
        Write-Host "test-release: the phone refused the install:`n$out" -ForegroundColor Red
        Write-Host "test-release: not uninstalling - that deletes the outbox. Do it yourself if you accept that:  adb uninstall $package" -ForegroundColor Red
        exit 1
    }
    if ($out -notmatch 'Success') { Fail "adb install failed:`n$out" }
    $line = & $adb -s $target shell dumpsys package $package 2>$null | Select-String 'versionName=' | Select-Object -First 1
    $installed = if ($line) { $line.Line.Trim() } else { 'installed (version unreadable)' }
}

Write-Host ''
Write-Host "test-release: done. $newName (code $newCode)" -ForegroundColor Green
if ($commit) { Write-Host "  commit   $commit   tag $tag   (nothing pushed)" }
Write-Host "  server   $serverRoot"
Write-Host "  phone    $installed"
if ($published) {
    $webAppRoot = [regex]::Match([System.IO.File]::ReadAllText($buildConfigFile), 'String WEB_APP_ROOT = "([^"]+)"').Groups[1].Value
    Write-Host "  publish  $published - download page ${webAppRoot}android"
    Write-Host "  sha-256  $hash"
}
