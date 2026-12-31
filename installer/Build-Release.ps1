#Requires -Version 7.2
param(
    [Parameter(Mandatory)][string]$Version
)
$ErrorActionPreference = 'Stop'
if ($Version -notmatch '^(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,4})$') { throw 'Version must be in canonical MAJOR.MINOR.PATCH format' }
$v=[version]$Version
if($v.Major -gt 255 -or $v.Minor -gt 255 -or $v.Build -gt 65535) { throw 'Version outside MSI limits' }

Push-Location "$PSScriptRoot\.."
try {
    $out = Join-Path $PWD 'dist\release-windows'
    $msi = Join-Path $out 'CrossBat-Windows-x64.msi'
    $zip = Join-Path $out 'CrossBat-Windows-x64.zip'
    if ((Test-Path -LiteralPath $msi) -or (Test-Path -LiteralPath $zip)) { throw 'Release output already exists; use a clean checkout' }
    New-Item -ItemType Directory -Path $out -Force | Out-Null

    # Build once. The MSI receives the official public update-verification key;
    # the portable ZIP is created before the key is copied into the installer payload.
    & "$PSScriptRoot\Build-Msi.ps1" -Version $Version -PortableZipPath $zip
    Copy-Item -LiteralPath (Join-Path $PWD "dist\CrossBat-$Version-x64.msi") -Destination $msi
    foreach ($item in @($msi,$zip)) {
        $file = Get-Item -LiteralPath $item
        if ($file.Length -le 0) { throw "Empty release file: $($file.Name)" }
        Get-FileHash -Algorithm SHA256 -LiteralPath $item | Format-List
    }
    $archive = [IO.Compression.ZipFile]::OpenRead($zip)
    try {
        foreach ($relative in @('CrossBat.exe','CrossBat.dll','App.xbf','MainWindow.xbf','CrossBat.pri','Assets/Tray.ico','Assets/plex_regular.ttf','Assets/plex_semibold.ttf','Assets/IBM-Plex-OFL.txt','LICENSE')) {
            $entry = $archive.Entries | Where-Object { $_.FullName.Replace('\','/') -eq $relative }
            if (!$entry -or $entry.Length -le 0) { throw "Missing or empty ZIP file: $relative" }
        }
        if ($archive.Entries | Where-Object { $_.FullName.Replace('\','/') -eq 'CrossBat.update' }) { throw 'Unexpected update key in portable ZIP' }
    } finally { $archive.Dispose() }

    $signature = Get-AuthenticodeSignature -LiteralPath $msi
    Write-Host "MSI Authenticode: $($signature.Status)"
    if ($signature.Status -ne 'NotSigned') { throw "Unexpected Authenticode status: $($signature.Status)" }
    Write-Host 'Release artifacts created; MSI and portable application are not Authenticode-signed by this workflow.'
} finally { Pop-Location }