$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$descriptor = 'app/native/platform/owned_descriptor.cpp'
if (-not (Test-Path -LiteralPath (Join-Path $root $descriptor) -PathType Leaf)) {
    $descriptor = 'app/src/main/cpp/platform/owned_descriptor.cpp'
}
foreach ($file in $descriptor,'docs/WinLite-3.0-Refactor.md','gradlew') {
    if (-not (Test-Path -LiteralPath (Join-Path $root $file) -PathType Leaf)) {
        throw 'Extract the complete overlay into the WinNext project first.'
    }
}
function Remove-OriginalFile([string]$file, [string[]]$hashes) {
    $path = $root
    foreach ($part in $file.Split('/')) {
        $path = Join-Path $path $part
        if (-not (Test-Path -LiteralPath $path)) { return }
        if ((Get-Item -LiteralPath $path -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
            Write-Host "Kept link path $file"
            return
        }
    }
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { return }
    if ($hashes -contains (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash) {
        Remove-Item -LiteralPath $path
        Write-Host "Removed $file"
    } else {
        Write-Host "Kept modified $file"
    }
}
Remove-OriginalFile 'WinLite-3.0-Refactor.md' @('1d793bcb90e9f53edd65afefce79cddcc557a7b4f833315b001f48d79703e7e9','756532d16e0894b7c176db2c98277c6581a1fa257d1aade4984ed11d330ddaeb')
Remove-OriginalFile 'WinNext-DirectXInput-Cpp.patch' @('985e33d0b501ab927b9e0a66b9504d91b11575da96b1f2834fcd8affb285b314','a0dce558f71224d2a25392f07556bdc4c8aa0179220bc55c32b5db87fd820ccc')
Remove-OriginalFile 'app/gradle.properties' @('1496551cf0ffb32a4b306bc7b44d5d6a13059b63997cdbba296db30971a46931','561149c86f0daffe99f811520deaaf045d007d6ead49b87812a2d2bc7066f413')
Remove-OriginalFile 'app/gradle/wrapper/gradle-wrapper.jar' @('d3b261c2820e9e3d8d639ed084900f11f4a86050a8f83342ade7b6bc9b0d2bdd')
Remove-OriginalFile 'app/gradle/wrapper/gradle-wrapper.properties' @('15a915a7596b78527cbd8d8c5c82293e743c8476ba7582c19a9e8dd5bcd20325','3f132e383623486783abdfbb8550329a98873a0985878678e4a982dc052cf5bf')
Remove-OriginalFile 'app/gradlew' @('118b816808c173a1c973d1702f1e2dbf90a11a74885df433e5a61bc9645672d9','fc977a94723af68aaffa4e5d60496fb4aeed1884b6b19e5e2f2fd7612673313d')
Remove-OriginalFile 'app/gradlew.bat' @('18774a0ac0203f6893bf1db3291a0d77f06cd1b4dca2a43b51e7009da3e28cfa','8e327fcb99d29ce0fe3ee2fec6e6a25de815a2df83a6a44a553dea89ffc92955')
Remove-OriginalFile 'app/local.properties' @('bef5c138b0a6433f8a440c9881d161f042d163385ba07645c4e789c817164942','d92310a5a053857a294cd3248cb99f9357f7e3bb96048240779b73efbdd72184')
Remove-OriginalFile 'app/src/main/cpp/ludashix11/base/joined_thread.h' @('b3f4199f388b5ec84b181026fd43dc645e3376aa45e22b8187cf4620723ea1db','d5e96c7119f65b4837bd4886575939d777aa0bc7f532b16ac429aafd7e039a5c')
Remove-OriginalFile 'app/src/main/cpp/ludashix11/base/owned_descriptor.cpp' @('6c1a783f90f3bdda766c9643fdd2c5450cda670dc894ed71da97ba8c80d796a0','96a287dcd8c9c0382c480355f5af9c3401e9d6b2da383a822c5e29971b19aff5')
Remove-OriginalFile 'app/src/main/cpp/ludashix11/base/owned_descriptor.h' @('5a4aa9b5cf9930348e2f08431dd8704cb6d6bda7f9f2516b598c4ebb5a966ee1','f654433812a6d39d530cb05653d90fbe1c73d648cd9dd73c5477f75c150b009b')
