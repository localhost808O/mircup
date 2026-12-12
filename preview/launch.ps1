$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
function Test-MicrupView([int]$port,[string]$title){
    try {return (Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$port/" -TimeoutSec 2).Content.Contains($title)}
    catch {return $false}
}
if (!(Test-MicrupView 8181 'Micrup')) {
    $java = "$HOME/.jdks/ms-21.0.10/bin/java.exe"
    if (!(Test-Path $java)) {$java='java.exe'}
    Start-Process -FilePath $java -WorkingDirectory $root -ArgumentList '-jar','target/micrup-0.1.0.jar' -WindowStyle Hidden
}
if (!(Test-MicrupView 8183 'Galaxy S26 Ultra')) {
    Start-Process -FilePath 'node.exe' -WorkingDirectory $PSScriptRoot -ArgumentList 'galaxy.cjs' -WindowStyle Hidden
}
for ($i=0;$i -lt 15;$i++){
    if ((Test-MicrupView 8181 'Micrup') -and (Test-MicrupView 8183 'Galaxy S26 Ultra')) {break}
    Start-Sleep -Milliseconds 500
}
if ($i -eq 15){throw 'Micrup preview is unavailable'}
Add-Type -AssemblyName System.Windows.Forms
$work=[System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
$height=[Math]::Min(1050,$work.Height-32)
$width=[Math]::Min(540,$work.Width-32)
$x=[Math]::Round($work.X+($work.Width-$width)/2)
$y=[Math]::Round($work.Y+($work.Height-$height)/2)
$browser="C:\Program Files\Google\Chrome\Application\chrome.exe"
Start-Process -FilePath $browser -WindowStyle Normal -ArgumentList @("--app=http://127.0.0.1:8183/", "--window-size=$width,$height", "--window-position=$x,$y", '--no-first-run', '--no-default-browser-check', ('--user-data-dir="'+$root+'\target\galaxy-profile"'))
