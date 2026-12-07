<#
.SYNOPSIS
    Adds the gaming-overlay step to a built Auralis MSI (run by the Gradle MSI tasks).
.DESCRIPTION
    Gaming overlays take OpenGL Auralis for a game: NVIDIA's showed "Press Alt+Z" at every start, and
    RivaTuner draws its frame counter on it. Only an administrator may exclude an app from them, so the
    installer does it: after the files are in place it runs "Auralis.exe --game-overlays-setup", which
    (only when something is left to change on that PC) asks Windows for approval and excludes Auralis.
    See GameOverlayOptOut.kt. jpackage clears its resource folder before building, so the step is added
    to the finished MSI's tables instead of its WiX source.
    A second step, on every install including the app's own silent updates, runs
    "Auralis.exe --prepare-libvlc" so libVLC's plugin cache is rebuilt during the install rather than
    at the first start after it (PREPARE_LIBVLC_ARGUMENT in Main.kt).
#>
param([Parameter(Mandatory = $true)][string]$Msi)

$ErrorActionPreference = "Stop"
$installer = New-Object -ComObject WindowsInstaller.Installer
$database = $installer.GetType().InvokeMember("OpenDatabase", "InvokeMethod", $null, $installer, @($Msi, 1))

function Invoke-Sql([string]$sql) {
    $view = $database.GetType().InvokeMember("OpenView", "InvokeMethod", $null, $database, @($sql))
    [void]$view.GetType().InvokeMember("Execute", "InvokeMethod", $null, $view, $null)
    $view
}

function Read-Rows([string]$sql, [int]$fields) {
    $view = Invoke-Sql $sql
    $rows = @()
    while ($true) {
        $record = $view.GetType().InvokeMember("Fetch", "InvokeMethod", $null, $view, $null)
        if ($null -eq $record) { break }
        $row = @()
        for ($field = 1; $field -le $fields; $field++) {
            $row += [string]$record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, [object[]]@([int]$field))
        }
        $rows += , $row
    }
    [void]$view.GetType().InvokeMember("Close", "InvokeMethod", $null, $view, $null)
    , $rows
}

# The launcher's File key ("AURALIS.EXE|Auralis.exe" or "Auralis.exe" in FileName).
$exe = (Read-Rows "SELECT ``File``, ``FileName`` FROM ``File``" 2) |
    Where-Object { ($_[1] -split '\|')[-1] -ieq "Auralis.exe" } | Select-Object -First 1
if ($null -eq $exe) { throw "Auralis.exe not found in $Msi" }
$finalize = [int](Read-Rows "SELECT ``Sequence`` FROM ``InstallExecuteSequence`` WHERE ``Action`` = 'InstallFinalize'" 1)[0][0]

# Runs Auralis.exe with [argument] after InstallFinalize (the files exist), when [condition] holds.
# Type 18 (an installed EXE) + 64 (its exit code never fails the install).
function Add-Step([string]$action, [string]$argument, [string]$condition, [int]$sequence) {
    if ((Read-Rows "SELECT ``Action`` FROM ``CustomAction`` WHERE ``Action`` = '$action'" 1).Count -gt 0) {
        Write-Host "$action already in $Msi"
        return
    }
    $view = Invoke-Sql "INSERT INTO ``CustomAction`` (``Action``, ``Type``, ``Source``, ``Target``) VALUES ('$action', 82, '$($exe[0])', '$argument')"
    [void]$view.GetType().InvokeMember("Close", "InvokeMethod", $null, $view, $null)
    $view = Invoke-Sql "INSERT INTO ``InstallExecuteSequence`` (``Action``, ``Condition``, ``Sequence``) VALUES ('$action', '$condition', $sequence)"
    [void]$view.GetType().InvokeMember("Close", "InvokeMethod", $null, $view, $null)
    Write-Host "Added $action to $Msi"
}

# Gaming overlays: not on uninstall, and not in silent installs (no one to approve the elevation).
Add-Step "AuralisGameOverlaySetup" "--game-overlays-setup" "NOT REMOVE AND UILevel >= 4" ($finalize + 1)
# libVLC's plugin cache (see PREPARE_LIBVLC_ARGUMENT in Main.kt): on every install, including the
# app's own /passive updates, so the first start after an update doesn't rebuild it (20s measured).
Add-Step "AuralisPrepareLibVlc" "--prepare-libvlc" "NOT REMOVE" ($finalize + 2)

[void]$database.GetType().InvokeMember("Commit", "InvokeMethod", $null, $database, $null)
[System.Runtime.InteropServices.Marshal]::ReleaseComObject($database) | Out-Null
