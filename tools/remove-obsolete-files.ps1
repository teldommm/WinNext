$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$manifest = Join-Path $PSScriptRoot 'obsolete-files.tsv'
foreach ($marker in @('settings.gradle', 'app/native/CMakeLists.txt', 'tools/obsolete-files.tsv')) {
    if (-not (Test-Path -LiteralPath (Join-Path $root $marker) -PathType Leaf)) {
        throw 'Extract the cumulative ZIP into the WinNext repository root first.'
    }
}

$kept = $false
foreach ($line in (Get-Content -LiteralPath $manifest -Encoding UTF8)) {
    $original, $replacement, $hashes = $line -split "`t", 3
    $path = Join-Path $root $original
    if (-not (Test-Path -LiteralPath $path)) { continue }

    $ancestor = $path
    while ($ancestor -ne $root -and
           -not ((Get-Item -LiteralPath $ancestor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        $ancestor = Split-Path -Parent $ancestor
    }
    if ($ancestor -ne $root -or -not (Test-Path -LiteralPath $path -PathType Leaf)) {
        Write-Warning "Kept non-regular path $original"
        $kept = $true
        continue
    }
    if ($replacement -ne '-' -and -not (Test-Path -LiteralPath (Join-Path $root $replacement) -PathType Leaf)) {
        Write-Warning "Kept $original because $replacement is missing"
        $kept = $true
        continue
    }

    $actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
    if (($hashes -split ',') -notcontains $actual) {
        Write-Warning "Kept locally changed file $original"
        $kept = $true
        continue
    }

    Remove-Item -LiteralPath $path -Force
    $directory = Split-Path -Parent $path
    while ($directory -ne $root -and -not (Get-ChildItem -LiteralPath $directory -Force)) {
        [IO.Directory]::Delete($directory)
        $directory = Split-Path -Parent $directory
    }
}

if ($kept) {
    throw 'Review the retained files before building.'
}
Write-Output 'WinNext repository cleanup complete.'
