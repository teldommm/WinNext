$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

foreach ($marker in @('settings.gradle', 'gradlew', 'app/build.gradle')) {
    if (-not (Test-Path -LiteralPath (Join-Path $root $marker) -PathType Leaf)) {
        throw 'Extract the cumulative ZIP into the WinNext repository root first.'
    }
}

$obsoleteFiles = @(
    '.gitmodules'
    'WinLite-3.0-Refactor.md'
    'WinNext-DirectXInput-Cpp.patch'
    'android_sysvshm/README.md'
    'app/gradle.properties'
    'app/gradle/wrapper/gradle-wrapper.jar'
    'app/gradle/wrapper/gradle-wrapper.properties'
    'app/gradlew'
    'app/gradlew.bat'
    'app/java_file_list.txt'
    'app/local.properties'
    'logo.png'
)

foreach ($file in $obsoleteFiles) {
    $path = Join-Path $root $file
    if (Test-Path -LiteralPath $path) {
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
            throw "Expected a file at $file."
        }
        Remove-Item -LiteralPath $path -Force
    }
}

foreach ($directory in @('app/gradle/wrapper', 'app/gradle')) {
    $path = Join-Path $root $directory
    if ((Test-Path -LiteralPath $path -PathType Container) -and
        -not (Get-ChildItem -LiteralPath $path -Force)) {
        [System.IO.Directory]::Delete($path)
    }
}

Write-Output 'WinNext repository cleanup complete.'
