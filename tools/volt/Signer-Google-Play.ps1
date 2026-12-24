# VoltNav: signs a Play bundle on the owner's Windows PC (docs/volt/PLAY_INTERNAL_TEST_PREP.md).
# The upload key exists since 24 December 2026: a new one is never made here. jarsigner asks for the password itself:
# this script never sees it, stores it or prints it. Plain ASCII on purpose: Windows PowerShell 5.1 misreads UTF-8 without a BOM.
param(
  [string]$Bundle,
  [string]$KeyDir = (Join-Path $HOME 'VoltNav-cles'),
  # Public certificate of the upload key (RELEASES.json, play_upload_certificate): Play refuses any other key.
  [string]$Certificate = 'B2:43:51:54:3E:EF:10:EE:93:A2:CE:08:15:4A:52:1C:BD:CE:14:08:B4:59:23:D8:68:4D:C8:C8:30:31:C6:C8'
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

function Invoke-Tool([string]$exe, [string[]]$options) {
  & $exe @options
  if ($LASTEXITCODE -ne 0) { throw "Echec de $(Split-Path $exe -Leaf) (code $LASTEXITCODE). Rien n'a ete envoye." }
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

$keytool, $jarsigner = Find-Jdk
$key = Join-Path $KeyDir 'voltnav-play-upload.p12'
$name = 'voltnav-upload'
if (-not (Test-Path $key)) {
  throw "Cle d'envoi introuvable : $key. Elle existe deja : remets la copie a cet endroit, n'en cree pas une autre."
}

$signed = $Bundle -replace '-non-signe\.aab$', '-SIGNE.aab'
if ($signed -eq $Bundle) { throw 'Le nom du fichier doit finir par -non-signe.aab.' }
Write-Host "`nSignature : tape le mot de passe de la cle d'envoi." -ForegroundColor Cyan
try {
  Invoke-Tool $jarsigner @('-sigalg', 'SHA256withRSA', '-digestalg', 'SHA-256', '-keystore', $key, '-storetype', 'PKCS12',
    '-signedjar', $signed, $Bundle, $name)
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
