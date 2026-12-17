<#
.SYNOPSIS
    Builds the complete Windows distribution, backs up user data, updates the installed app, and launches it for testing.
.PARAMETER TestFilter
    Optional gradle test filter pattern (e.g. "*SidebarLyricsCollapseTest*").
.PARAMETER SkipTests
    Skip running tests before updating.
.PARAMETER NoLaunch
    Leave the updated app closed so an offline settings change can be applied before launch.
.PARAMETER SkipStartupCache
    Skip optional Java class archive generation; the app can generate it after launch.
.PARAMETER Note
    A short description/name for the backup checkpoint.
#>
param(
    [string]$TestFilter = "",
    [switch]$SkipTests,
    [switch]$SkipBuild,
    [switch]$ClearArtworkCache,
    [switch]$NoLaunch,
    [switch]$SkipStartupCache,
    [string]$Note = "auto",
    [int]$KeepCheckpoints = 3
)

$ErrorActionPreference = "Stop"

$workspaceRoot = Split-Path -Parent $PSScriptRoot
$appLocalDir = "$env:USERPROFILE\AppData\Local\Auralis"
$appExe = "$appLocalDir\Auralis.exe"
$appCfg = "$appLocalDir\app\Auralis.cfg"
$appDataDir = "$env:USERPROFILE\AppData\Roaming\Auralis"
$backupBaseDir = "$env:USERPROFILE\Downloads\Auralis-checkpoints"
$distributionDir = "$workspaceRoot\windows\build\compose\binaries\main\app\Auralis"

Write-Host "==> Starting Windows app update workflow..." -ForegroundColor Cyan

# 1. Optionally run tests
if (-not $SkipTests) {
    if ($TestFilter -ne "") {
        Write-Host "==> Running Windows tests with filter: $TestFilter..." -ForegroundColor Cyan
        & "$workspaceRoot\gradlew.bat" :windows:test --tests "$TestFilter"
    } else {
        Write-Host "==> Running Windows unit tests..." -ForegroundColor Cyan
        & "$workspaceRoot\gradlew.bat" :windows:test
    }
    if ($LASTEXITCODE -ne 0) {
        Write-Error "Windows tests failed with exit code $LASTEXITCODE. Aborting update."
        exit $LASTEXITCODE
    }
}

# 2. Build the complete distribution, including matching Compose/runtime dependencies
if (-not $SkipBuild) {
    Write-Host "==> Building Windows distribution..." -ForegroundColor Cyan
    & "$workspaceRoot\gradlew.bat" :windows:createDistributable
    if ($LASTEXITCODE -ne 0) {
        Write-Error "Distribution build failed with exit code $LASTEXITCODE. Aborting update."
        exit $LASTEXITCODE
    }
}

# 3. Check paths
if (-not (Test-Path $appLocalDir)) {
    New-Item -ItemType Directory -Path $appLocalDir -Force | Out-Null
}
$distCfg = "$distributionDir\app\Auralis.cfg"
if (-not (Test-Path $appCfg) -and -not (Test-Path $distCfg)) {
    Write-Error "Could not find Auralis.cfg at $appCfg or in distribution ($distCfg)"
    exit 1
}

# 4. Backup user data
if (Test-Path $appDataDir) {
    $timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $cleanNote = ($Note -replace '[^a-zA-Z0-9_-]', '-')
    $backupDir = "$backupBaseDir\before-$cleanNote-$timestamp\Auralis"
    New-Item -ItemType Directory -Path $backupDir -Force | Out-Null
    Write-Host "==> Backing up user data to $backupDir..." -ForegroundColor Cyan
    # Lyrics and artwork/network caches are refetchable, so skip them in update checkpoints.
    Get-ChildItem -LiteralPath $appDataDir | Where-Object { $_.Name -notin @('lyrics', 'artwork-cache', 'cache') } | ForEach-Object {
        Copy-Item -LiteralPath $_.FullName -Destination $backupDir -Recurse -Force
    }
    $backupCount = (Get-ChildItem -Path $backupDir -Recurse -File).Count
    Write-Host "    Preserved $backupCount data files." -ForegroundColor Green

    if ($KeepCheckpoints -ge 1 -and (Test-Path -LiteralPath $backupBaseDir)) {
        $oldCheckpoints = Get-ChildItem -LiteralPath $backupBaseDir -Directory |
            Where-Object { $_.Name -like 'before-*' } |
            Sort-Object LastWriteTime -Descending |
            Select-Object -Skip $KeepCheckpoints
        foreach ($old in $oldCheckpoints) {
            Remove-Item -LiteralPath $old.FullName -Recurse -Force -ErrorAction SilentlyContinue
        }
        if ($oldCheckpoints) {
            Write-Host "    Pruned $($oldCheckpoints.Count) older checkpoint(s); keeping latest $KeepCheckpoints." -ForegroundColor DarkGray
        }
    }
}

# 5. Stop running process
$running = Get-Process -Name Auralis -ErrorAction SilentlyContinue
if ($running) {
    Write-Host "==> Closing running Auralis instance(s)..." -ForegroundColor Yellow
    $running | Stop-Process -Force
    Start-Sleep -Milliseconds 1200
}

# Credential files belong to the Windows user, never to the application image.
# Verify the deployment itself leaves every saved connection byte-for-byte intact.
$sessionHashes = @{}
foreach ($sessionName in @('account-session.bin', 'youtube-session.properties', 'youtube-accounts.properties', 'youtube-session-source.properties', 'spotify-session.properties')) {
    $sessionPath = Join-Path $appDataDir $sessionName
    if (Test-Path -LiteralPath $sessionPath) {
        $sessionHashes[$sessionName] = (Get-FileHash -LiteralPath $sessionPath -Algorithm SHA256).Hash
    }
}

if ($ClearArtworkCache) {
    $artCache = "$appDataDir\artwork-cache"
    if (Test-Path $artCache) {
        Write-Host "==> Clearing artwork cache at $artCache..." -ForegroundColor Cyan
        Remove-Item -Path "$artCache\*" -Recurse -Force -ErrorAction SilentlyContinue
    }
}

# 6. Update the complete app image. Copying only project jars can leave an incompatible
# installed Compose runtime (including libraries shrunk by a previous release installer).
$distributionDir = "$workspaceRoot\windows\build\compose\binaries\main\app\Auralis"
if (-not (Test-Path -LiteralPath "$distributionDir\Auralis.exe")) {
    throw "Missing Windows distribution at $distributionDir"
}
Write-Host "==> Updating installed application and runtime..." -ForegroundColor Cyan
function Copy-AppImage([string]$destination) {
    $vlcPath = 'app\resources\vlc'
    $sourceVlc = Join-Path $distributionDir $vlcPath
    $targetVlc = Join-Path $destination $vlcPath
    if (-not (Test-Path -LiteralPath $targetVlc -PathType Container)) {
        Get-ChildItem -LiteralPath $distributionDir | ForEach-Object {
            Copy-Item -LiteralPath $_.FullName -Destination $destination -Recurse -Force
        }
        return
    }

    # VLC indexes plugin DLLs by file timestamp and size. Keep the installed files when
    # their contents match so an ordinary app update can reuse the native plugin cache.
    foreach ($folder in @('', 'app', 'app\resources')) {
        $source = Join-Path $distributionDir $folder
        $target = Join-Path $destination $folder
        $vlcAncestor = @{ '' = 'app'; 'app' = 'resources'; 'app\resources' = 'vlc' }[$folder]
        Get-ChildItem -LiteralPath $source | Where-Object Name -NE $vlcAncestor | ForEach-Object {
            if ($folder -eq '' -and $_.Name -eq 'runtime') {
                # A stopped JVM can briefly keep an unchanged runtime DLL mapped.
                $sourceRuntime = $_.FullName
                $targetRuntime = Join-Path $target 'runtime'
                foreach ($file in Get-ChildItem -LiteralPath $sourceRuntime -Recurse -File) {
                    $relative = $file.FullName.Substring($sourceRuntime.Length + 1)
                    $installed = Join-Path $targetRuntime $relative
                    if ((Test-Path -LiteralPath $installed -PathType Leaf) -and
                        (Get-FileHash -LiteralPath $file.FullName).Hash -eq (Get-FileHash -LiteralPath $installed).Hash) {
                        continue
                    }
                    New-Item -ItemType Directory -Path (Split-Path -Parent $installed) -Force | Out-Null
                    Copy-Item -LiteralPath $file.FullName -Destination $installed -Force
                }
            } else {
                Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force
            }
        }
    }
    if (Test-Path -LiteralPath $sourceVlc -PathType Container) {
        $vlcChanged = $false
        foreach ($file in Get-ChildItem -LiteralPath $sourceVlc -Recurse -File) {
            $relative = $file.FullName.Substring($sourceVlc.Length + 1)
            $target = Join-Path $targetVlc $relative
            if ($relative -eq 'plugins\plugins.dat') { continue }
            if ((Test-Path -LiteralPath $target -PathType Leaf) -and
                (Get-FileHash -LiteralPath $file.FullName).Hash -eq (Get-FileHash -LiteralPath $target).Hash) { continue }
            New-Item -ItemType Directory -Path (Split-Path -Parent $target) -Force | Out-Null
            Copy-Item -LiteralPath $file.FullName -Destination $target -Force
            if ($file.Extension -eq '.dll') { $vlcChanged = $true }
        }
        $pluginCache = Join-Path $targetVlc 'plugins\plugins.dat'
        if ($vlcChanged -and (Test-Path -LiteralPath $pluginCache -PathType Leaf)) {
            Remove-Item -LiteralPath $pluginCache -Force
        }
    }
}

Copy-AppImage $appLocalDir
$packageCaches = Get-ChildItem -Path "$env:LOCALAPPDATA\Packages\*\LocalCache\Local\Auralis" -ErrorAction SilentlyContinue
foreach ($pkgCache in $packageCaches) {
    Write-Host "==> Syncing update to package virtualized cache: $($pkgCache.FullName)..." -ForegroundColor Cyan
    Copy-AppImage $pkgCache.FullName
}

foreach ($sessionName in $sessionHashes.Keys) {
    $sessionPath = Join-Path $appDataDir $sessionName
    if (-not (Test-Path -LiteralPath $sessionPath) -or (Get-FileHash -LiteralPath $sessionPath -Algorithm SHA256).Hash -ne $sessionHashes[$sessionName]) {
        throw "Saved connection changed during deployment: $sessionName. User data backup: $backupDir"
    }
}
Write-Host "    Saved account connections preserved." -ForegroundColor Green

# 6b. Build this build's class archive now. Each build names its own (Auralis.cfg); without it the
# first launch loads every class from the jars and shows a black window for seconds, and the app
# only builds it itself 45s into that launch. Uses the class list recorded by the last full start.
$appDir = "$appLocalDir\app"
$archiveName = (Select-String -LiteralPath $appCfg -Pattern '-Dauralis\.cdsArchive=(\S+)').Matches | Select-Object -First 1 | ForEach-Object { $_.Groups[1].Value }
$classList = "$appDir\auralis-classes.lst"
if (-not $SkipStartupCache -and $archiveName -and -not (Test-Path -LiteralPath "$appDir\$archiveName") -and (Test-Path -LiteralPath $classList) -and (Get-Item -LiteralPath $classList).Length -ge 200000) {
    Write-Host "==> Building class archive $archiveName..." -ForegroundColor Cyan
    Get-ChildItem -LiteralPath $appDir -Filter 'auralis-cds-*.jsa*' | Where-Object { $_.Name -ne $archiveName } | ForEach-Object {
        $_.IsReadOnly = $false; Remove-Item -LiteralPath $_.FullName -Force
    }
    # The same class path, in the same order, as the launcher gives the app, or the JVM rejects the archive.
    $classPath = (Get-Content -LiteralPath $appCfg | Where-Object { $_ -like 'app.classpath=*' } |
        ForEach-Object { $_.Substring('app.classpath='.Length).Replace('$APPDIR', $appDir) }) -join ';'
    $dumpList = "$appDir\auralis-classes.dump.lst"
    $partial = "$appDir\$archiveName.partial"
    Copy-Item -LiteralPath $classList -Destination $dumpList -Force
    & "$appLocalDir\runtime\bin\java.exe" -Xshare:dump "-XX:SharedClassListFile=$dumpList" "-XX:SharedArchiveFile=$partial" -cp $classPath *> "$appDir\auralis-cds.log"
    $dumpExit = $LASTEXITCODE
    Remove-Item -LiteralPath $dumpList -Force -ErrorAction SilentlyContinue
    if ($dumpExit -eq 0 -and (Test-Path -LiteralPath $partial)) {
        Move-Item -LiteralPath $partial -Destination "$appDir\$archiveName" -Force
        Write-Host "    Class archive ready." -ForegroundColor Green
    } else {
        Remove-Item -LiteralPath $partial -Force -ErrorAction SilentlyContinue
        Write-Warning "Class archive build failed (see $appDir\auralis-cds.log); the app builds it itself after its first launch."
    }
}

# 7. Launch Auralis
if ($NoLaunch) {
    Write-Host "==> Update complete. Launch skipped as requested." -ForegroundColor Green
    exit 0
}
Write-Host "==> Launching $appExe on interactive desktop..." -ForegroundColor Cyan
$shell = New-Object -ComObject "Shell.Application"
$shell.ShellExecute($appExe, "", "", "open", 1)

Start-Sleep -Seconds 3
$newProcesses = Get-Process -Name Auralis -ErrorAction SilentlyContinue
if ($newProcesses) {
    Write-Host "==> Auralis successfully running with PID(s): $(($newProcesses.Id) -join ', ')" -ForegroundColor Green
} else {
    Write-Warning "Could not detect running Auralis process. Please check manually."
}
