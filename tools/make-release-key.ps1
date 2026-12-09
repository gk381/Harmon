# Makes harmon for Android's release signing key, once, ever, and android/keystore.properties.
#
#   powershell -ExecutionPolicy Bypass -File android\tools\make-release-key.ps1
#
# Every update must be signed with this key: Android refuses an update signed with any other.
# Back up the .jks file and its password somewhere safe (not in the repo). If they're lost,
# everyone has to uninstall harmon and install it again.

$ErrorActionPreference = 'Stop'
$jks = Join-Path $HOME 'harmon-release.jks'
$props = Join-Path (Split-Path $PSScriptRoot -Parent) 'keystore.properties'

if (Test-Path $jks) {
    Write-Host "A key already exists at $jks. Not making another one." -ForegroundColor Yellow
    exit 1
}

# keytool comes with every JDK, Android Studio's included
$candidates = @(
    $(if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\keytool.exe' }),
    (Join-Path $env:ProgramFiles 'Android\Android Studio\jbr\bin\keytool.exe'),
    $(Get-Command keytool.exe -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source),
    (Get-ChildItem (Join-Path $env:ProgramFiles 'Eclipse Adoptium') -Filter keytool.exe -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName),
    (Get-ChildItem (Join-Path $HOME 'Android') -Filter keytool.exe -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName)
) | Where-Object { $_ -and (Test-Path $_) }
$keytool = $candidates | Select-Object -First 1
if (-not $keytool) {
    Write-Host 'No keytool found. Install Android Studio or a JDK first.' -ForegroundColor Red
    exit 1
}

Write-Host ''
Write-Host 'Choose a password for the key (at least 6 characters). Only you will know it.' -ForegroundColor Cyan
& $keytool -genkeypair -keystore $jks -storetype PKCS12 -alias harmon -keyalg RSA -keysize 4096 `
    -validity 36500 -dname 'CN=Gaganatha, O=Harmon, C=LK'
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $jks)) {
    Write-Host 'The key was not made.' -ForegroundColor Red
    exit 1
}

$secure = Read-Host 'Type the same password once more, for the build (it stays in android\keystore.properties on this PC)' -AsSecureString
$plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
$store = $jks -replace '\\', '/'
"storeFile=$store`nstorePassword=$plain`nkeyAlias=harmon`nkeyPassword=$plain`n" | Set-Content -Encoding ascii $props

# Check the password opens the key before saying it's done
& $keytool -list -keystore $jks -storepass $plain -alias harmon *> $null
if ($LASTEXITCODE -ne 0) {
    Remove-Item $props
    Write-Host 'That password does not open the key. Run this script again after deleting' $jks -ForegroundColor Red
    exit 1
}

Write-Host ''
Write-Host "Done. The key is $jks" -ForegroundColor Green
Write-Host 'Back up that file and its password now (a USB drive or a password manager). Never share them.' -ForegroundColor Green
