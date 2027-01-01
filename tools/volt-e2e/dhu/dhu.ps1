<#
Android Auto of a phone or an emulator on this Windows PC, in Google's Desktop Head Unit (docs/volt/CAR_TESTS.md).
  .\dhu.ps1 pair <ip:port> <code>   once: "Pair device with pairing code" in the phone's Wireless debugging
  .\dhu.ps1 connect <ip:port>       the address at the top of Wireless debugging, another port than the pairing one
  .\dhu.ps1 start [wide|standard|small]
  .\dhu.ps1 drive                   VoltNav Debug drives the route by itself, once its guidance runs (never with VOLT_GPS=app)
  .\dhu.ps1 stop                    closes the window and the link
  .\dhu.ps1 save-aa <folder>        copies the phone's own Android Auto (read only) for an emulator
  .\dhu.ps1 install-aa <folder>     installs it in an emulator, after checking that Google signed it
Several devices: set $env:ANDROID_SERIAL first (adb devices). A USB cable needs neither pair nor connect.
#>
param([Parameter(Mandatory = $true)][string]$Action, [string]$Target, [string]$Code)
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$adb = "$sdk\platform-tools\adb.exe"
$aa = 'com.google.android.projection.gearhead'
$googleSigner = 'fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf'
$state = "$env:LOCALAPPDATA\voltnav-dhu.txt"

function Invoke-Adb {
  & $adb @args
  if ($LASTEXITCODE -ne 0) { throw "adb $args" }
}
# The phone connected last, unless a cable or ANDROID_SERIAL says otherwise.
if (-not $env:ANDROID_SERIAL -and $Action -notin 'pair', 'connect' -and (Test-Path $state)) {
  $env:ANDROID_SERIAL = (Get-Content $state).Trim()
}

switch ($Action) {
  'pair' { Invoke-Adb pair $Target $Code }
  'connect' {
    # adb connect succeeds even when it does not connect: the device has to answer.
    & $adb connect $Target
    Invoke-Adb -s $Target get-state
    Set-Content $state $Target
  }
  'start' {
    $screen = if ($Target) { $Target } else { 'standard' }
    $version = Invoke-Adb shell dumpsys package $aa | Select-String 'versionName=' | Select-Object -First 1
    if (-not $version -or "$version" -match 'stub') { throw "No real Android Auto on this device ($version)" }
    Invoke-Adb forward tcp:5277 tcp:5277
    "Android Auto $("$version".Trim()). Unlock the screen, and start its head unit server if nothing appears."
    & "$sdk\extras\google\auto\desktop-head-unit.exe" -c "$PSScriptRoot\$screen.ini"
  }
  'drive' {
    Invoke-Adb shell dumpsys activity service fr.hexoria.volt.debug/app.organicmaps.car.AndroidAutoService AUTO_DRIVE
  }
  'stop' {
    Get-Process desktop-head-unit -ErrorAction SilentlyContinue | Stop-Process
    & $adb forward --remove tcp:5277
    if ($env:ANDROID_SERIAL -match ':') { & $adb disconnect $env:ANDROID_SERIAL }
    Remove-Item $state -ErrorAction SilentlyContinue
  }
  'save-aa' {
    New-Item -ItemType Directory -Force $Target | Out-Null
    foreach ($line in Invoke-Adb shell pm path $aa) {
      Invoke-Adb pull ($line.Trim() -replace '^package:', '') $Target
    }
  }
  'install-aa' {
    if ("$(Invoke-Adb shell getprop ro.kernel.qemu)".Trim() -ne '1') { throw 'Only for an emulator' }
    $apks = (Get-ChildItem $Target -Filter *.apk).FullName
    $apksigner = Get-ChildItem "$sdk\build-tools\*\apksigner.bat" | Select-Object -Last 1
    foreach ($apk in $apks) {
      $signers = & $apksigner verify --print-certs $apk | Select-String 'certificate SHA-256 digest: (\w+)'
      if ($signers.Matches.ForEach({ $_.Groups[1].Value }) -notcontains $googleSigner) { throw "Not signed by Google: $apk" }
    }
    Invoke-Adb install-multiple -r @apks
  }
  default { Get-Help $PSCommandPath; Get-Content $PSCommandPath -TotalCount 12 }
}
