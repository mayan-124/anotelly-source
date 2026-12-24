# Runs the Gradle wrapper with the workarounds this PC needs (see docs/phase1-pen-spike.md):
# the user folder has a space, which breaks the JDK's loopback sockets. TEMP/TMP must also
# point at a short folder because Gradle worker processes (SQLDelight) do not inherit
# JAVA_TOOL_OPTIONS.
#   .\scripts\gw.ps1 jvmTest :app-android:assembleDebug
$short = 'C:\atmp'
New-Item -ItemType Directory -Force $short | Out-Null
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$short"
$env:TEMP = $short
$env:TMP = $short
$offlineArgs = @()
if ($env:ANOTELLY_OFFLINE -eq '1') { $offlineArgs += @('--offline', '-Pandroid.builder.sdkDownload=false') }
& "$PSScriptRoot\..\gradlew.bat" @offlineArgs @args
exit $LASTEXITCODE
