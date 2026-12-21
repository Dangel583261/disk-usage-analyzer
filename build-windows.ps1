$ErrorActionPreference = 'Stop'

if ($env:OS -ne 'Windows_NT') {
    throw 'Run this script on Windows.'
}

Get-Command mvn, jpackage -ErrorAction Stop | Out-Null

Push-Location -LiteralPath $PSScriptRoot
try {
    mvn -B -ntp clean package
    if ($LASTEXITCODE -ne 0) {
        throw "Maven build failed with exit code $LASTEXITCODE."
    }

    $packageDir = 'target/portable'
    $inputDir = Join-Path $packageDir 'input'
    New-Item -ItemType Directory -Force $inputDir | Out-Null
    Copy-Item -LiteralPath 'target/DiskUsageAnalyzer.jar' -Destination $inputDir

    jpackage --type app-image `
        --name 'Disk Usage Analyzer' `
        --vendor Tange `
        --input $inputDir `
        --main-jar DiskUsageAnalyzer.jar `
        --main-class com.tange.diskusage.Main `
        --icon packaging/windows/DiskUsageAnalyzer.ico `
        --dest $packageDir
    if ($LASTEXITCODE -ne 0) {
        throw "jpackage failed with exit code $LASTEXITCODE."
    }

    $appDir = Join-Path $packageDir 'Disk Usage Analyzer'
    $archive = Join-Path $packageDir 'DiskUsageAnalyzer-windows.zip'
    Compress-Archive -LiteralPath $appDir -DestinationPath $archive

    Write-Output "Executable: $(Join-Path $appDir 'Disk Usage Analyzer.exe')"
    Write-Output "Portable ZIP: $archive"
}
finally {
    Pop-Location
}
