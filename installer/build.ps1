<#
.SYNOPSIS
Builds the setup file for the offline laptop. How and why: installer/README.md.

.EXAMPLE
powershell -ExecutionPolicy Bypass -File installer\build.ps1 -Ui <UI build folder> -MongoZip <zip>
#>
param(
    # The UI build: the folder with index.html and assets\.
    [Parameter(Mandatory)] [string] $Ui,
    # The MongoDB Community zip for Windows, downloaded once.
    [Parameter(Mandatory)] [string] $MongoZip,
    # The Inno Setup 7 command-line compiler. Found in its two usual folders when left out.
    [string] $Iscc
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

# The bundled MongoDB. To move to another version, see [mongodb] in the README.
$mongoVersion = '8.0.34'
$mongoSha256 = '6b021a0864494e4decf278b36477a29eb36072432773e4e62c2f42c302630db0'
$mongoUrl = "https://fastdl.mongodb.org/windows/mongodb-windows-x86_64-$mongoVersion.zip"

# What the application reaches only by name at run time, so jdeps cannot see it.
$modulesByHand = 'jdk.unsupported', 'java.naming', 'java.management', 'java.security.sasl',
    'jdk.naming.dns', 'jdk.charsets', 'jdk.localedata', 'java.desktop'

$repo = Split-Path $PSScriptRoot
$target = Join-Path $repo 'target\installer'
$work = Join-Path $target 'work'
$layout = Join-Path $target 'layout'

function Assert-That([bool] $Condition, [string] $Message) {
    if (-not $Condition) { throw $Message }
}

# Runs a program and stops the build when it fails, which PowerShell does not do by itself.
function Invoke-Program([string] $Program, [string[]] $Arguments) {
    & $Program @Arguments
    Assert-That ($LASTEXITCODE -eq 0) "$Program failed with exit code $LASTEXITCODE."
}

function New-Folder([string] $Path) {
    New-Item -ItemType Directory -Force $Path | Out-Null
}

function Assert-Inputs {
    foreach ($file in 'index.html', 'assets') {
        Assert-That (Test-Path -LiteralPath (Join-Path $Ui $file)) "-Ui is not a UI build, it has no ${file}: $Ui"
    }
    Assert-That (Test-Path -LiteralPath $MongoZip -PathType Leaf) "-MongoZip is not there: $MongoZip. Download it from $mongoUrl"
    $actual = (Get-FileHash -LiteralPath $MongoZip -Algorithm SHA256).Hash
    Assert-That ($actual -eq $mongoSha256) "-MongoZip is not MongoDB $mongoVersion, or it is damaged. SHA-256 expected $mongoSha256, got $actual"
    Assert-That ($Iscc -and (Test-Path -LiteralPath $Iscc -PathType Leaf)) 'Inno Setup 7 was not found. Install it, or give the path of ISCC.exe with -Iscc.'
    Assert-That ($env:JAVA_HOME -and (Test-Path -LiteralPath "$env:JAVA_HOME\bin\jlink.exe")) 'JAVA_HOME must name a JDK.'
    $changes = & git -C $repo status --porcelain
    Assert-That ($LASTEXITCODE -eq 0) 'git could not read this checkout.'
    Assert-That (-not $changes) "The checkout has changes that are not committed:`n$($changes -join "`n")"
}

# The one place the version is written is the application's pom.
function Get-Version {
    $version = ([xml](Get-Content -Raw (Join-Path $repo 'pom.xml'))).project.version -replace '-SNAPSHOT$'
    Assert-That ($version -match '^\d+\.\d+\.\d+$') "The version in pom.xml must be three numbers: $version"
    $version
}

function Add-Application {
    # clean empties target\ too, so nothing of an earlier build is left in the layout.
    Invoke-Program 'mvn' '-B', '-q', '-f', "$repo\pom.xml", 'clean', 'package', '-DskipTests'
    Invoke-Program 'mvn' '-B', '-q', '-f', "$repo\launcher\pom.xml", 'clean', 'package', '-DskipTests'
    New-Folder $work
    New-Folder $layout
    Copy-Item "$repo\target\karate-championship-*.jar" "$work\app.jar"
    Invoke-Program "$env:JAVA_HOME\bin\java.exe" '-Djarmode=tools', '-jar', "$work\app.jar", 'extract', '--destination', $layout
    Copy-Item "$repo\launcher\target\launcher.jar" $layout
    Copy-Item -LiteralPath $Ui "$layout\ui" -Recurse
}

function Add-Runtime {
    $release = (Get-Content (Join-Path $repo '.java-version')).Trim()
    $found = & "$env:JAVA_HOME\bin\jdeps.exe" --ignore-missing-deps --multi-release $release --recursive `
        --print-module-deps --class-path "$layout\lib\*" "$layout\app.jar" "$layout\launcher.jar"
    Assert-That ($LASTEXITCODE -eq 0) "jdeps failed: $found"
    $modules = (@($found -split ',') + $modulesByHand | Sort-Object -Unique) -join ','
    Write-Host "Java modules: $modules"
    Invoke-Program "$env:JAVA_HOME\bin\jlink.exe" '--add-modules', $modules, '--strip-debug',
        '--no-header-files', '--no-man-pages', '--output', "$layout\runtime"
    Assert-Signed "$layout\runtime\bin\javaw.exe"
}

function Assert-Signed([string] $File) {
    $status = (Get-AuthenticodeSignature -LiteralPath $File).Status
    Assert-That ($status -eq 'Valid') "The vendor's signature on $File is not valid: $status"
}

function Add-MongoDb {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $folder = "$layout\mongodb"
    New-Folder "$folder\bin"
    $wanted = @{
        'LICENSE-Community.txt' = "$folder\LICENSE-Community.txt"
        'MPL-2' = "$folder\MPL-2"
        'THIRD-PARTY-NOTICES' = "$folder\THIRD-PARTY-NOTICES"
        'mongod.exe' = "$folder\bin\mongod.exe"
        'vc_redist.x64.exe' = "$work\vc_redist.x64.exe"
    }
    $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $MongoZip).ProviderPath)
    try {
        foreach ($entry in $zip.Entries | Where-Object { $_.Name -and $wanted.ContainsKey($_.Name) }) {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $wanted[$entry.Name])
        }
    } finally {
        $zip.Dispose()
    }
    Set-Content -Encoding ASCII "$folder\SOURCE.txt" @"
This folder holds MongoDB Community Server $mongoVersion, unchanged, as published by MongoDB, Inc.
under the Server Side Public License in LICENSE-Community.txt.

Its source code: https://github.com/mongodb/mongo/tree/r$mongoVersion
"@
    Add-VisualCppRuntime "$folder\bin"
    Invoke-Program "$folder\bin\mongod.exe" '--version'
}

# The four DLLs mongod.exe needs, from the Microsoft installer inside MongoDB's own zip: running that
# installer needs an administrator. It is a signed exe with cabinets appended, and the second holds
# the packages. a12 is the one with the 64-bit DLLs, for this pinned zip.
function Add-VisualCppRuntime([string] $Destination) {
    Assert-Signed "$work\vc_redist.x64.exe"
    $bytes = [IO.File]::ReadAllBytes("$work\vc_redist.x64.exe")
    $text = [Text.Encoding]::GetEncoding(28591).GetString($bytes)
    $magic = "MSCF`0`0`0`0"
    $first = $text.IndexOf($magic, [StringComparison]::Ordinal)
    $second = $text.IndexOf($magic, $first + [BitConverter]::ToInt32($bytes, $first + 8), [StringComparison]::Ordinal)
    $cabinet = New-Object byte[] ([BitConverter]::ToInt32($bytes, $second + 8))
    [Array]::Copy($bytes, $second, $cabinet, 0, $cabinet.Length)
    [IO.File]::WriteAllBytes("$work\packages.cab", $cabinet)

    # Named in full: another expand.exe, the Unix one, is often on the path first.
    $expand = "$env:SystemRoot\System32\expand.exe"
    Invoke-Program $expand "$work\packages.cab", '-F:a12', $work | Out-Null
    foreach ($dll in 'msvcp140.dll', 'msvcp140_1.dll', 'vcruntime140.dll', 'vcruntime140_1.dll') {
        Invoke-Program $expand "$work\a12", "-F:$dll", $Destination | Out-Null
        Assert-Signed "$Destination\$dll"
    }
}

if (-not $Iscc) {
    $Iscc = "$env:LOCALAPPDATA\Programs", $env:ProgramFiles, ${env:ProgramFiles(x86)} |
        ForEach-Object { "$_\Inno Setup 7\ISCC.exe" } |
        Where-Object { Test-Path -LiteralPath $_ } |
        Select-Object -First 1
}

Assert-Inputs
$version = Get-Version
Write-Host "Building version $version"
Add-Application
Add-Runtime
Add-MongoDb
Invoke-Program $Iscc '--quiet', "-DVersion=$version", "-DLayout=$layout", "-DOutputDir=$target", "$PSScriptRoot\karate-championship.iss"

$setup = Join-Path $target "KarateChampionship-Setup-$version.exe"
$hash = (Get-FileHash -LiteralPath $setup -Algorithm SHA256).Hash.ToLower()
Set-Content -Encoding ASCII "$setup.sha256" "$hash  $(Split-Path -Leaf $setup)"
Write-Host "Built $setup"
Write-Host "SHA-256 $hash"
