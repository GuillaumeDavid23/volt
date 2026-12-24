# VoltNav: signs a Play bundle on the owner's Windows PC (docs/volt/PLAY_INTERNAL_TEST_PREP.md).
# Creates the upload key the first time. keytool and jarsigner ask for the password themselves: this script never
# sees it, stores it or prints it. Plain ASCII on purpose: Windows PowerShell 5.1 misreads UTF-8 without a BOM.
param(
  [string]$Bundle,
  [string]$KeyDir = (Join-Path $HOME 'VoltNav-cles')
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
  New-Item -ItemType Directory -Force $KeyDir | Out-Null
  Write-Host "`nCreation de la cle d'envoi Google Play. Choisis un mot de passe et note-le dans ton gestionnaire." -ForegroundColor Cyan
  Invoke-Tool $keytool @('-genkeypair', '-storetype', 'PKCS12', '-keystore', $key, '-alias', $name, '-keyalg', 'RSA',
    '-keysize', '4096', '-validity', '10950', '-dname', 'CN=VoltNav Upload, O=Hexoria, C=FR')
}

$signed = $Bundle -replace '-non-signe\.aab$', '-SIGNE.aab'
if ($signed -eq $Bundle) { throw 'Le nom du fichier doit finir par -non-signe.aab.' }
Write-Host "`nSignature : tape le mot de passe de la cle d'envoi." -ForegroundColor Cyan
try {
  Invoke-Tool $jarsigner @('-sigalg', 'SHA256withRSA', '-digestalg', 'SHA-256', '-keystore', $key, '-storetype', 'PKCS12',
    '-signedjar', $signed, $Bundle, $name)
  $check = & $jarsigner '-J-Duser.language=en' '-verify' $signed | Out-String
  if ($LASTEXITCODE -ne 0 -or $check -notmatch 'jar verified') { throw 'La signature ne se verifie pas.' }
} catch {
  Remove-Item $signed -ErrorAction SilentlyContinue
  throw
}
Write-Host "`nPret pour Google Play : $signed" -ForegroundColor Green
Write-Host "SHA-256 : $((Get-FileHash $signed -Algorithm SHA256).Hash)"
$cert = & $keytool '-J-Duser.language=en' '-printcert' '-jarfile' $signed | Select-String 'SHA256:' | Select-Object -First 1
Write-Host "Certificat d'envoi (public, a me transmettre) :$("$cert".Trim() -replace '^SHA256:', '')"
Write-Host "Cle d'envoi : $key  (copie-la aussi sur ton NAS)"
