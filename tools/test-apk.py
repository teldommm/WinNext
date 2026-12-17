#!/usr/bin/env python3
"""Check release assets, ARM64 libraries and JVM native method exports."""

import argparse
import re
import subprocess
import tempfile
import tomllib
from pathlib import Path
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
LIBRARY_DIR = 'lib/arm64-v8a/'
LIBRARIES = {
    'libwinlite_core.so', 'libwinlite_files.so', 'libwinlite_midi.so',
    'libwinlite_platform.so', 'libwinlite_steam.so', 'libwinlite_x11.so',
    'libsteam_optional.so', 'libVkLayer_vulkan_pacer.so', 'liblsfg_dxbc.so',
    'libfakeinput.so', 'libssbs.so', 'libhook_impl.so', 'libmain_hook.so',
    'libfile_redirect_hook.so', 'libgsl_alloc_hook.so',
}
ASSETS = {
    'assets/imagefs.tar.zst', 'assets/proton-9.0-arm64ec.tar.zst',
    'assets/graphics_driver/wrapper.tzst', 'assets/xinput/SHA256SUMS',
}
ASSETS.update(
    f'assets/xinput/{arch}/{dll}.dll'
    for arch in ('x86_64', 'i386', 'arm64x')
    for dll in ('xinput1_1', 'xinput1_2', 'xinput1_3', 'xinput1_4', 'xinput9_1_0', 'xinputuap')
)


def jni_name(value):
    special = {'/': '_', '_': '_1', ';': '_2', '[': '_3'}
    return ''.join(
        char if char.isascii() and char.isalnum()
        else special.get(char, f'_0{ord(char):04x}')
        for char in value
    )


def native_methods(classes):
    # javap reads the descriptors and JVM names emitted by Kotlin, including nested classes.
    paths = sorted((classes / 'com/winlite').rglob('*.class'))
    for offset in range(0, len(paths), 100):
        output = subprocess.check_output(['javap', '-p', '-s', *paths[offset:offset + 100]], text=True)
        method_name = None
        for line in output.splitlines():
            owner = re.match(r'^.*\b(?:class|interface) (com\.winlite\.[\w.$]+)', line)
            if owner:
                class_name = owner[1].replace('.', '/')
            declaration = re.match(r'^  .+\bnative\b.+\s([^ (]+)\(', line)
            if declaration:
                method_name = declaration[1]
            descriptor = re.match(r'^    descriptor: \((.*)\)', line)
            if descriptor and method_name:
                yield 'Java_' + jni_name(class_name + '/') + jni_name(method_name), jni_name(descriptor[1])
            if line.startswith('    descriptor:') or owner:
                method_name = None


def apk_exports(apk):
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory() as temporary:
        names = set(archive.namelist())
        missing = ASSETS.union(LIBRARY_DIR + name for name in LIBRARIES) - names
        if missing:
            raise SystemExit('Missing APK entries: ' + ', '.join(sorted(missing)))
        exports = set()
        for name in sorted(names):
            if not name.startswith('lib/') or not name.endswith('.so'):
                continue
            if not name.startswith(LIBRARY_DIR):
                raise SystemExit(f'Unexpected APK ABI: {name}')
            binary = Path(archive.extract(name, temporary))
            with binary.open('rb') as library:
                header = library.read(20)
            if header[:6] != b'\x7fELF\x02\x01' or header[18:20] != b'\xb7\x00':
                raise SystemExit(f'Expected an AArch64 ELF library: {name}')
            symbols = subprocess.check_output(['readelf', '--dyn-syms', '--wide', binary], text=True)
            exports.update(re.findall(r'\bDEFAULT\s+\d+\s+(Java_\w+)\b', symbols))
            if binary.name == 'libwinlite_core.so':
                dynamic = subprocess.check_output(['readelf', '-d', binary], text=True)
                if 'libwinlite_x11.so' in dynamic or 'libwinlite_steam.so' in dynamic:
                    raise SystemExit('Core links to X11 or Steam')
        return exports


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('sdk', type=Path)
    parser.add_argument('--classes', type=Path, default=ROOT / 'app/build/tmp/kotlin-classes/release')
    args = parser.parse_args()

    with (ROOT / 'gradle/libs.versions.toml').open('rb') as catalog:
        build_tools = args.sdk / 'build-tools' / tomllib.load(catalog)['versions']['buildTools']
    subprocess.run([build_tools / 'apksigner', 'verify', args.apk], check=True)
    info = subprocess.check_output([build_tools / 'aapt2', 'dump', 'badging', args.apk], text=True)
    if not info.startswith("package: name='com.winlite.bionic'"):
        raise SystemExit('Unexpected APK application ID')

    exports = apk_exports(args.apk)
    methods = set(native_methods(args.classes))
    if not methods:
        raise SystemExit(f'No native declarations found in {args.classes}')
    expected = {name for short, signature in methods for name in (short, short + '__' + signature)}
    missing = {short + '__' + signature for short, signature in methods
               if short not in exports and short + '__' + signature not in exports}
    if missing:
        raise SystemExit('Missing JNI exports:\n' + '\n'.join(sorted(missing)))
    unused = {symbol for symbol in exports - expected if symbol.startswith('Java_com_winlite_')}
    if unused:
        raise SystemExit('JNI exports without app declarations:\n' + '\n'.join(sorted(unused)))
    print(f'APK signature, resources, ARM64 libraries and {len(methods)} JNI declarations verified')


if __name__ == '__main__':
    main()
