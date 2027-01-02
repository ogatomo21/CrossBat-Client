#Requires -Version 7.2
param([string]$Version, [string]$PortableZipPath)
$ErrorActionPreference='Stop'
Push-Location "$PSScriptRoot\.."
try {
    if(!$Version){$Version=([version]([xml](Get-Content windows/Package.appxmanifest -Raw)).Package.Identity.Version).ToString(3)}
    $v=[version]$Version
    if($v.ToString(3) -ne $Version -or $v.Major -gt 255 -or $v.Minor -gt 255 -or $v.Build -gt 65535){throw 'Invalid MSI version'}
    $wix='.wrangler\wix\wix.exe'
    if(!(Test-Path $wix)){
        dotnet tool install wix --tool-path .wrangler/wix --version 5.0.2 --allow-roll-forward
        if($LASTEXITCODE){throw 'WiX install failed'}
    }
    if(!(Test-Path installer/update.pub)){throw 'Missing update verification key'}
    $stage=Join-Path $PWD "dist\msi-$Version-$([guid]::NewGuid().ToString('N'))"
    dotnet publish windows/CrossBat.csproj -c Release -p:Platform=x64 -p:WindowsPackageType=None "-p:Version=$Version" -o $stage
    if($LASTEXITCODE){throw 'Publish failed'}
    # Keep MSI and ZIP self-contained, but reject accidental reintroduction of optional AI/ML/Widgets.
    foreach ($relative in @('CrossBat.exe','CrossBat.dll','CrossBat.runtimeconfig.json','coreclr.dll','hostfxr.dll','hostpolicy.dll','Microsoft.ui.xaml.dll','Microsoft.WindowsAppRuntime.dll','DWriteCore.dll')) {
        $required = Join-Path $stage $relative
        if (!(Test-Path -LiteralPath $required -PathType Leaf) -or (Get-Item -LiteralPath $required).Length -le 0) { throw "Missing self-contained runtime file: $relative" }
    }
    foreach ($relative in @('DirectML.dll','onnxruntime.dll','Microsoft.Windows.Widgets.dll')) {
        if (Test-Path -LiteralPath (Join-Path $stage $relative)) { throw "Unexpected optional runtime: $relative" }
    }
    if ($PortableZipPath) {
        if (Test-Path -LiteralPath $PortableZipPath) { throw 'Portable ZIP already exists' }
        foreach ($relative in @('CrossBat.exe','CrossBat.dll','App.xbf','MainWindow.xbf','CrossBat.pri','Assets\Tray.ico','Assets\plex_regular.ttf','Assets\plex_semibold.ttf','Assets\IBM-Plex-OFL.txt','LICENSE')) {
            if (!(Test-Path -LiteralPath (Join-Path $stage $relative) -PathType Leaf)) { throw "Missing portable file: $relative" }
        }
        [IO.Compression.ZipFile]::CreateFromDirectory($stage,$PortableZipPath,[IO.Compression.CompressionLevel]::SmallestSize,$false)
    }
    Copy-Item installer/update.pub "$stage\CrossBat.update"
    $payload=Join-Path $stage 'Payload.wxs'
    $xml=[Text.StringBuilder]::new()
    [void]$xml.AppendLine('<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs"><Fragment><ComponentGroup Id="Payload" Directory="INSTALLFOLDER">')
    $folders=@{}
    foreach($file in (Get-ChildItem -LiteralPath $stage -Recurse -File | Where-Object Extension -ne '.pdb')){
        $relative=[IO.Path]::GetRelativePath($stage,$file.FullName)
        $sub=[IO.Path]::GetDirectoryName($relative)
        $id='F'+[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes('CrossBat/Windows/x64/'+$relative.ToLowerInvariant()))).Substring(0,32)
        $guid=[guid]::ParseExact($id.Substring(1),'N')
        $src=[Security.SecurityElement]::Escape($file.FullName)
        $dir=if($sub){' Subdirectory="'+[Security.SecurityElement]::Escape($sub)+'"'}else{''}
        [void]$xml.AppendLine("<Component Id='$id' Guid='$guid'$dir><File Source='$src' Id='$id'/><RegistryValue Root='HKCU' Key='Software\OgaTomo\CrossBat\Files' Name='$id' Type='integer' Value='1' KeyPath='yes'/>")
        if(!$folders.ContainsKey($sub)){
            [void]$xml.AppendLine("<RemoveFolder Id='R$id' On='uninstall'/>")
            $folders[$sub]=$true
        }
        [void]$xml.AppendLine('</Component>')
    }
    [void]$xml.AppendLine('</ComponentGroup></Fragment></Wix>')
    [IO.File]::WriteAllText($payload,$xml.ToString())
    & $wix build installer/CrossBat.wxs $payload -arch x64 -d "Version=$Version" -intermediateFolder "$stage\obj" -o "dist\CrossBat-$Version-x64.msi"
    if($LASTEXITCODE){throw 'MSI build failed'}
} finally {Pop-Location}
