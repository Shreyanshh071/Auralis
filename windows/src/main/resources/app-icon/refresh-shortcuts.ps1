param(
    [Parameter(Mandatory = $true)][string]$Executable,
    [Parameter(Mandatory = $true)][string]$Icon,
    [string[]]$ShortcutDirectories
)

$ErrorActionPreference = 'Stop'
$Executable = [IO.Path]::GetFullPath($Executable)
$Icon = [IO.Path]::GetFullPath($Icon)
if (-not [IO.File]::Exists($Executable) -or -not [IO.File]::Exists($Icon)) {
    throw 'Auralis executable or icon is missing'
}

if (-not $PSBoundParameters.ContainsKey('ShortcutDirectories')) {
    $pinned = Join-Path $env:APPDATA 'Microsoft\Internet Explorer\Quick Launch\User Pinned'
    $ShortcutDirectories = @(
        [Environment]::GetFolderPath('DesktopDirectory')
        [Environment]::GetFolderPath('Programs')
        (Join-Path $pinned 'TaskBar')
        (Join-Path $pinned 'ImplicitAppShortcuts')
    )
}

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

public static class AuralisShellIcons {
    [DllImport("shell32.dll", ExactSpelling = true, CharSet = CharSet.Unicode)]
    private static extern void SHChangeNotify(int eventId, uint flags, string path, IntPtr unused);

    public static void ItemUpdated(string path) {
        const int UpdateItem = 0x00002000;
        const uint PathUnicode = 0x0005;
        SHChangeNotify(UpdateItem, PathUnicode, path, IntPtr.Zero);
    }
}
'@

$shell = New-Object -ComObject WScript.Shell
$iconLocation = "$Icon,0"
$failed = $false
foreach ($directory in $ShortcutDirectories) {
    if (-not $directory -or -not [IO.Directory]::Exists($directory)) { continue }
    $recurse = $directory -ne [Environment]::GetFolderPath('DesktopDirectory')
    foreach ($file in Get-ChildItem -LiteralPath $directory -Filter '*.lnk' -File -Recurse:$recurse -ErrorAction SilentlyContinue) {
        $shortcut = $null
        $matchesTarget = $false
        try {
            $shortcut = $shell.CreateShortcut($file.FullName)
            if (-not $shortcut.TargetPath) { continue }
            $target = [IO.Path]::GetFullPath([Environment]::ExpandEnvironmentVariables($shortcut.TargetPath))
            $matchesTarget = $target -eq $Executable
            if (-not $matchesTarget) { continue }
            if ($shortcut.IconLocation -ne $iconLocation) {
                $shortcut.IconLocation = $iconLocation
                $shortcut.Save()
            }
            [AuralisShellIcons]::ItemUpdated($file.FullName)
        } catch {
            if ($matchesTarget) { $failed = $true }
        } finally {
            if ($null -ne $shortcut) {
                [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($shortcut)
            }
        }
    }
}
[AuralisShellIcons]::ItemUpdated($Executable)
if ($failed) { throw 'Could not update one or more Auralis shortcuts' }
