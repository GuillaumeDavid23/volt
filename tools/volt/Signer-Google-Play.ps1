# VoltNav: signs a Play bundle on the owner's Windows PC (docs/volt/PLAY_INTERNAL_TEST_PREP.md).
# The upload key exists since 24 December 2026: a new one is never made here. jarsigner asks for the password itself,
# unless the owner saved it once with -Enregistrer: encrypted by Windows for this account on this PC (DPAPI), never printed.
# Signer.cmd next to it starts it whatever the script policy of Windows, and keeps the window open. Plain ASCII on purpose: Windows PowerShell 5.1 misreads UTF-8 without a BOM.
param(
  [string]$Bundle,
  [string]$KeyDir = (Join-Path $HOME 'VoltNav-cles'),
  # Public certificate of the upload key (RELEASES.json, play_upload_certificate): Play refuses any other key.
  [string]$Certificate = 'B2:43:51:54:3E:EF:10:EE:93:A2:CE:08:15:4A:52:1C:BD:CE:14:08:B4:59:23:D8:68:4D:C8:C8:30:31:C6:C8',
  # Typed once by the owner, in this window: the next bundles are then signed without asking.
  [switch]$Enregistrer
)
$ErrorActionPreference = 'Stop'

function Find-Jdk {
  $dirs = @()
  if ($env:JAVA_HOME) { $dirs += $env:JAVA_HOME }
  foreach ($root in @($env:ProgramFiles, $env:LOCALAPPDATA)) {
    if (-not $root) { continue }
    foreach ($p in @('Android\Android Studio\jbr', 'Programs\Android Studio\jbr', 'Java\*', 'Eclipse Adoptium\*',
        'Microsoft\jdk*', 'Zulu\*', 'Amazon Corretto\*')) {
      $dirs += @(Get-Item (Join-Path $root $p) -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
    }
  }
  $onPath = Get-Command jarsigner -ErrorAction SilentlyContinue
  if ($onPath) { $dirs += (Split-Path (Split-Path $onPath.Source)) }
  foreach ($d in $dirs) {
    foreach ($ext in @('.exe', '')) {
      $k = Join-Path $d "bin/keytool$ext"; $j = Join-Path $d "bin/jarsigner$ext"
      if ((Test-Path $k) -and (Test-Path $j)) { return @($k, $j) }
    }
  }
  throw 'Aucun JDK trouve (keytool et jarsigner). Installe Android Studio ou un JDK 17, puis relance.'
}

# The password goes to the tool by an environment variable: never on a command line, where other programs could read it.
function Use-Password([Security.SecureString]$secret, [scriptblock]$action) {
  $env:VOLTNAV_UPLOAD_PASSWORD = (New-Object Net.NetworkCredential('', $secret)).Password
  try { & $action } finally { Remove-Item Env:VOLTNAV_UPLOAD_PASSWORD -ErrorAction SilentlyContinue }
}

function Invoke-Tool([string]$exe, [string[]]$options) {
  & $exe @options
  if ($LASTEXITCODE -ne 0) { throw "Echec de $(Split-Path $exe -Leaf) (code $LASTEXITCODE). Rien n'a ete envoye." }
}

$keytool, $jarsigner = Find-Jdk
$key = Join-Path $KeyDir 'voltnav-play-upload.p12'
$name = 'voltnav-upload'
if (-not (Test-Path $key)) {
  throw "Cle d'envoi introuvable : $key. Elle existe deja : remets la copie a cet endroit, n'en cree pas une autre."
}
$savedFile = Join-Path $KeyDir 'voltnav-play-upload.dpapi'
if ($Enregistrer) {
  $secret = Read-Host "Mot de passe de la cle d'envoi (rien ne s'affiche)" -AsSecureString
  Use-Password $secret {
    & $keytool '-list' '-keystore' $key '-storetype' 'PKCS12' '-alias' $name '-storepass:env' 'VOLTNAV_UPLOAD_PASSWORD' | Out-Null
  }
  if ($LASTEXITCODE -ne 0) { throw 'Mot de passe refuse : rien n''a ete enregistre.' }
  $secret | ConvertFrom-SecureString | Set-Content $savedFile -Encoding Ascii
  Write-Host "Enregistre, chiffre par Windows pour ce compte : $savedFile" -ForegroundColor Green
  Write-Host 'Pour revenir en arriere, supprime ce fichier.'
  return
}

if (-not $Bundle) {
  $Bundle = Get-ChildItem $PSScriptRoot -Filter 'VoltNav-*-non-signe.aab' | Sort-Object LastWriteTime |
    Select-Object -Last 1 -ExpandProperty FullName
}
if (-not $Bundle -or -not (Test-Path $Bundle)) { throw 'Fichier VoltNav-...-non-signe.aab introuvable a cote du script.' }
$Bundle = (Resolve-Path $Bundle).Path

# The download is checked against the checksum published with it, before anything is signed.
$sumFile = "$Bundle.sha256"
if (-not (Test-Path $sumFile)) { throw "Fichier d'empreinte introuvable : $sumFile" }
$expected = ((Get-Content $sumFile -Raw).Trim() -split '\s+')[0]
if ((Get-FileHash $Bundle -Algorithm SHA256).Hash -ne $expected) { throw 'Fichier abime ou modifie : empreinte differente.' }

$signed = $Bundle -replace '-non-signe\.aab$', '-SIGNE.aab'
if ($signed -eq $Bundle) { throw 'Le nom du fichier doit finir par -non-signe.aab.' }
$options = @('-sigalg', 'SHA256withRSA', '-digestalg', 'SHA-256', '-keystore', $key, '-storetype', 'PKCS12')
$files = @('-signedjar', $signed, $Bundle, $name)
try {
  if (Test-Path $savedFile) {
    Use-Password (Get-Content $savedFile | ConvertTo-SecureString) {
      Invoke-Tool $jarsigner ($options + @('-storepass:env', 'VOLTNAV_UPLOAD_PASSWORD') + $files)
    }
  } else {
    Write-Host "`nSignature : tape le mot de passe de la cle d'envoi." -ForegroundColor Cyan
    Invoke-Tool $jarsigner ($options + $files)
  }
  $check = & $jarsigner '-J-Duser.language=en' '-verify' $signed | Out-String
  if ($LASTEXITCODE -ne 0 -or $check -notmatch 'jar verified') { throw 'La signature ne se verifie pas.' }
  $cert = & $keytool '-J-Duser.language=en' '-printcert' '-jarfile' $signed | Select-String 'SHA256:' | Select-Object -First 1
  $cert = "$cert".Trim() -replace '^SHA256:\s*', ''
  if ($cert -ne $Certificate) { throw "Ce n'est pas la cle d'envoi de VoltNav : certificat $cert" }
} catch {
  Remove-Item $signed -ErrorAction SilentlyContinue
  throw
}
Write-Host "`nPret pour Google Play : $signed" -ForegroundColor Green
Write-Host "SHA-256 : $((Get-FileHash $signed -Algorithm SHA256).Hash)"
Write-Host "Cle d'envoi : $key  (copie-la aussi sur ton NAS)"
