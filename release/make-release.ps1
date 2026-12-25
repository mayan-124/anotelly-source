# Signs the Android files with your own key, gathers them with the Windows installer in release\out,
# and with -Publish puts them on a public download page on GitHub. Run it yourself: it asks for your password.
# Build first: .\scripts\gw.ps1 -PsplitApks :app-android:assembleRelease :app-windows:packageExe
param([switch]$Publish)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$out = Join-Path $PSScriptRoot 'out'
$repo = 'mayan-124/anotelly-download'
function Test-Done($what) { if ($LASTEXITCODE -ne 0) { throw "$what failed" } }

$version = [regex]::Match((Get-Content "$root\app-android\build.gradle.kts" -Raw), 'versionName = "([^"]+)"').Groups[1].Value
$apks = "$root\app-android\build\outputs\apk\release"
$exe = "$root\app-windows\build\compose\binaries\main\exe\Anotelly-$version.exe"
foreach ($f in "$apks\app-android-arm64-v8a-release-unsigned.apk", "$apks\app-android-armeabi-v7a-release-unsigned.apk", $exe) {
    if (-not (Test-Path $f)) { throw "Build first. Missing: $f" }
}

$keyDir = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'Anotelly signing key'
$key = Join-Path $keyDir 'anotelly.jks'
if (-not (Test-Path $key)) {
    New-Item -ItemType Directory -Force $keyDir | Out-Null
    Write-Host "Making your signing key. Choose a password (6 letters or more) and do not forget it."
    keytool -genkeypair -keystore $key -alias anotelly -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Anotelly"
    Test-Done 'Making the key'
    Write-Host "Copy the folder '$keyDir' and keep the password somewhere safe. Without both, no update can ever be installed."
}

$sdk = ([regex]::Match((Get-Content "$root\local.properties" -Raw), 'sdk\.dir=(.+)').Groups[1].Value.Trim()) -replace '\\:', ':' -replace '\\\\', '\'
$signer = Get-ChildItem "$sdk\build-tools\*\apksigner.bat" | Sort-Object { [version]($_.Directory.Name -replace '-.*') } | Select-Object -Last 1
if (-not $signer) { throw "apksigner not found in $sdk\build-tools" }

if (Test-Path $out) { Remove-Item "$out\*" -Force } else { New-Item -ItemType Directory $out | Out-Null }
foreach ($p in @(@('arm64-v8a', 'android'), @('armeabi-v7a', 'android-32bit'))) {
    Write-Host "Signing the $($p[1]) file (type your key password):"
    & $signer.FullName sign --ks $key --ks-key-alias anotelly --v4-signing-enabled false --out "$out\Anotelly-$($p[1]).apk" "$apks\app-android-$($p[0])-release-unsigned.apk"
    Test-Done 'Signing'
}
Copy-Item $exe "$out\Anotelly-windows.exe"
Get-ChildItem $out | ForEach-Object { "$((Get-FileHash $_.FullName).Hash.ToLower())  $($_.Name)" } | Set-Content "$out\SHA256SUMS.txt" -Encoding ascii
Write-Host "Ready in $out"

if (-not $Publish) { return }
if ((Read-Host "This makes $repo PUBLIC with version $version. Type PUBLISH to go on") -cne 'PUBLISH') { return }
$mine = gh repo list mayan-124 --limit 200 --json nameWithOwner -q '.[].nameWithOwner'
Test-Done 'Reading your repositories'
if ($mine -notcontains $repo) { gh repo create $repo --public --description "Download Anotelly, a handwriting notebook for Android and Windows"; Test-Done 'Making the repository' }
# Only the page, the privacy note and the licences go there. The code stays private.
$page = Join-Path $env:TEMP "anotelly-page-$(Get-Random)"
gh repo clone $repo $page; Test-Done 'Copying the repository'
Copy-Item "$PSScriptRoot\README.md", "$PSScriptRoot\PRIVACY.md", "$root\LICENSES.md" $page
Copy-Item "$PSScriptRoot\site\*" $page -Recurse -Force
git -C $page add -A
git -C $page -c user.name=mayan-124 -c user.email=mayan-124@users.noreply.github.com commit -m "Anotelly $version download page"
git -C $page push origin HEAD:main; Test-Done 'Sending the page'
gh release create "v$version" (Get-ChildItem $out).FullName --repo $repo --latest --title "Anotelly $version" --notes "Early version. Keep a backup of your notes."
Test-Done 'Making the release'
# The page itself: GitHub Pages from the main branch. It takes a minute to appear.
$pages = gh api "repos/$repo" -q .has_pages
if ($pages -ne 'true') { gh api "repos/$repo/pages" -X POST -f "source[branch]=main" -f "source[path]=/" | Out-Null; Test-Done 'Turning on the page' }
Write-Host "Download page: https://mayan-124.github.io/anotelly-download/"
