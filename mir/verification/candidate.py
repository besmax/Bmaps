# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Prepare and validate the local, pinned mobile preview from the Gradle staging tree."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tomllib
import xml.etree.ElementTree as ET
from zipfile import ZipInfo, ZipFile, ZIP_DEFLATED

from notices import MIR, package_notices, verify_notices
from publication_check import verify_android, verify_android_core, verify_interop, IOS_TARGETS

CATALOG = tomllib.loads((MIR / 'gradle/libs.versions.toml').read_text())
GROUP = CATALOG['libraries']['preview-mir-core']['module'].split(':')[0]
VERSION = CATALOG['versions']['mirPreview']
BASE = Path(*GROUP.split('.'))
TARGETS = ('jvm', 'android', 'iosarm64', 'iossimulatorarm64')
ROOTS = ('mir-core', 'mir-compose')
MODULES = {*ROOTS, 'mir-android-native'} | {f'{root}-{target}' for root in ROOTS for target in TARGETS}
HASHES = ('md5', 'sha1', 'sha256', 'sha512')


def require(ok, label):
    if not ok:
        raise ValueError(f'Invalid candidate: {label}')


def check_dependency(dep):
    group = dep['group']
    require(group != 'bes.max.mir', dep)
    if group == GROUP:
        version = dep['version']
        if isinstance(version, dict):
            version = version['requires']
        require(version == VERSION and dep['module'] in MODULES, dep)


def hashes(path):
    data = path.read_bytes()
    return {name: hashlib.new(name, data).hexdigest() for name in HASHES}


def expected(module):
    stem = f'{module}-{VERSION}'
    ext = 'aar' if module.endswith(('-android', '-native')) else 'klib' if '-ios' in module else 'jar'
    suffixes = ['.pom', '.module', '.' + ext, '-sources.jar', '-javadoc.jar']
    if module in ROOTS:
        suffixes.append('-kotlin-tooling-metadata.json')
    if '-ios' in module:
        suffixes.append('-metadata.jar')
    if module.startswith('mir-compose-ios'):
        suffixes.append('-kotlin_resources.kotlin_resources.zip')
    if module.startswith('mir-core-ios'):
        suffixes.append('-cinterop-mir.klib')
    return {stem + suffix for suffix in suffixes}


def check_pom(path, module):
    pom = ET.parse(path)
    for key in ('name', 'url', 'description', 'scm', 'developers', 'licenses'):
        require(pom.find('{*}' + key) is not None, (path, key))
    for key, value in (('groupId', GROUP), ('artifactId', module), ('version', VERSION)):
        require(pom.findtext('{*}' + key) == value, (path, key))
    for dep in pom.findall('.//{*}dependency'):
        check_dependency(dict(group=dep.findtext('{*}groupId'), module=dep.findtext('{*}artifactId'),
                              version=dep.findtext('{*}version')))


def variants(module):
    if module == 'mir-android-native':
        return {f'releaseVariantRelease{role}Publication': None for role in ('Api', 'Runtime')}
    targets = ('android', 'jvm', 'iosArm64', 'iosSimulatorArm64')
    result = {}
    if module in ROOTS:
        result.update(metadataApiElements=None, metadataSourcesElements=None)
    for target in targets:
        if module not in ROOTS and not module.endswith('-' + target.lower()):
            continue
        roles = ['Api', 'Sources']
        if target.startswith('ios'):
            roles.append('Metadata')
            if module.startswith('mir-compose'):
                roles.append('Resources')
        else:
            roles.append('Runtime')
        for role in roles:
            redirect = f'{module}-{target.lower()}' if module in ROOTS else None
            result[f'{target}{role}Elements-published'] = redirect
    return result


def check_variants(module, names):
    require(sorted(names) == sorted(variants(module)), (module, names))


def check_edges(module, name, dependencies, redirect=None):
    require(variants(module)[name] == redirect, (module, name, redirect))
    required = []
    if not redirect and 'Sources' not in name:
        if module.startswith('mir-compose'):
            required.append('mir-core')
        elif module == 'mir-core-android' and 'Runtime' in name:
            required.append('mir-android-native')
    actual = [dep['module'] for dep in dependencies if dep['group'] == GROUP]
    require(actual == required, (module, name, actual))


def check_files(module, variant):
    name = variant['name']
    require(not variant.get('dependencyConstraints') and not variant.get('capabilities'), (module, name))
    if variants(module)[name]:
        require('files' not in variant, (module, name))
        return
    if 'Sources' in name:
        suffixes = ['-sources.jar']
    elif 'Metadata' in name:
        suffixes = ['-metadata.jar']
    elif 'Resources' in name:
        suffixes = ['-kotlin_resources.kotlin_resources.zip']
    elif module.endswith(('-android', '-native')):
        suffixes = ['.aar']
    elif '-ios' in module:
        suffixes = ['.klib']
        if module.startswith('mir-core-'):
            suffixes.append('-cinterop-mir.klib')
    else:
        suffixes = ['.jar']
    actual = [file['url'] for file in variant.get('files', [])]
    require(sorted(actual) == sorted(f'{module}-{VERSION}{s}' for s in suffixes), (module, name, actual))


def logical_name(module, variant, url):
    if module in ROOTS:
        if variant == 'metadataSourcesElements':
            return f'{module}-kotlin-{VERSION}-sources.jar'
        return f'{module}-metadata-{VERSION}.jar'
    root = module.rsplit('-', 1)[0]
    if module.endswith('-android') and url.endswith('.aar'):
        return f'{root}.aar'
    if url.endswith('.klib'):
        target = variant.split('ApiElements')[0]
        interop = 'Cinterop-mir' if url.endswith('-cinterop-mir.klib') else ''
        return f'{root}-{target}{interop}Main-{VERSION}.klib'
    if url.endswith('.kotlin_resources.zip'):
        return f'{root}-{VERSION}.kotlin_resources.zip'
    return url


def metadata(path, module, update=False):
    data = json.loads(path.read_text())
    check_dependency(data['component'])
    require(data['component']['group'] == GROUP, path)
    root = next((name for name in ROOTS if module.startswith(name + '-')), module)
    require(data['component']['module'] == root, path)
    if root != module:
        require(data['component']['url'] == f'../../{root}/{VERSION}/{root}-{VERSION}.module', path)
    check_variants(module, [v['name'] for v in data['variants']])
    for variant in data['variants']:
        check_files(module, variant)
        for dep in variant.get('dependencies', []):
            check_dependency(dep)
        redirect = variant.get('available-at')
        check_edges(module, variant['name'], variant.get('dependencies', []),
                    redirect['module'] if redirect else None)
        if redirect:
            check_dependency(redirect)
            target = redirect['module']
            require(redirect['group'] == GROUP and
                    redirect['url'] == f'../../{target}/{VERSION}/{target}-{VERSION}.module', redirect)
        for file in variant.get('files', []):
            require(file['url'] in expected(module), file['url'])
            require(file.get('name') == logical_name(module, variant['name'], file['url']), (module, file))
            artifact = path.parent / file['url']
            values = dict(size=artifact.stat().st_size, **hashes(artifact))
            if update:
                file.update(values)
            else:
                require(all(file.get(k) == v for k, v in values.items()), artifact)
    if update:
        path.write_text(json.dumps(data, indent=2) + '\n')


def validate(repository, signed=False):
    require((repository / BASE).is_dir(), BASE)
    allowed = set()
    for module in sorted(MODULES):
        folder = repository / BASE / module / VERSION
        for name in sorted(expected(module)):
            path = folder / name
            require(path.is_file(), path)
            allowed.add(path)
            if signed:
                allowed.add(folder / (name + '.asc'))
            if path.suffix == '.pom':
                check_pom(path, module)
            elif path.suffix == '.module':
                metadata(path, module)
            elif path.suffix in ('.jar', '.aar', '.klib'):
                verify_notices(path, module)
                if module == 'mir-android-native' and name.endswith('-sources.jar'):
                    with ZipFile(path) as archive:
                        require(not any(item.startswith('native/tests/') for item in archive.namelist()), path)
                if name.endswith('-cinterop-mir.klib'):
                    target, = [t for t in IOS_TARGETS if module.endswith(t.replace('_', ''))]
                    verify_interop(path, target)
                if path.suffix == '.aar' and module == 'mir-android-native':
                    verify_android(path)
                if path.suffix == '.aar' and module == 'mir-core-android':
                    verify_android_core(path)
            for ext, digest in hashes(path).items():
                sidecar = folder / f'{name}.{ext}'
                require(sidecar.is_file() and sidecar.read_text().strip() == digest, sidecar)
                allowed.add(sidecar)
    entries = list(repository.rglob('*'))
    require(not any(p.is_symlink() for p in entries), 'symlink')
    require({p for p in entries if p.is_file()} == allowed, 'unexpected files')


def write_archive(path, sources):
    with ZipFile(path, 'x', compression=ZIP_DEFLATED) as archive:
        for directory in sources:
            native = directory.resolve() == MIR / 'native'
            for file in sorted(directory.rglob('*')):
                require(not file.is_symlink(), file)
                if native and file.is_relative_to(directory / 'tests'):
                    continue
                if file.is_file():
                    base = directory if directory.name == 'html' else directory.parent
                    if base != directory and file.suffix in ('.gz', '.o', '.dylib', '.so', '.a'):
                        raise ValueError(f'Unexpected native build product {file}')
                    entry = ZipInfo(file.relative_to(base).as_posix())
                    archive.writestr(entry, file.read_bytes(), compress_type=ZIP_DEFLATED)


def stage(source, repository):
    docs = MIR / 'build/dokka/html'
    require((docs / 'index.html').is_file(), docs)
    require({p.name for p in (source / BASE).iterdir()} == MODULES, 'module list')
    repository.mkdir(parents=True, exist_ok=False)
    for module in sorted(MODULES):
        relative = BASE / module / VERSION
        output = repository / relative
        output.mkdir(parents=True)
        for filename in sorted(expected(module)):
            target = output / filename
            original = source / relative / filename
            if filename.endswith('-javadoc.jar'):
                write_archive(target, [docs])
            elif module == 'mir-android-native' and filename.endswith('-sources.jar'):
                write_archive(target, [MIR / 'native', MIR / 'deps'])
            else:
                for ext, digest in hashes(original).items():
                    require((original.parent / f'{filename}.{ext}').read_text().strip() == digest, original)
                shutil.copyfile(original, target)
            if target.suffix in ('.jar', '.aar', '.klib'):
                package_notices(target, module)
        metadata(output / f'{module}-{VERSION}.module', module, update=True)
        for name in expected(module):
            for ext, digest in hashes(output / name).items():
                (output / f'{name}.{ext}').write_text(digest)
    validate(repository)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('repository', type=Path)
    parser.add_argument('--stage-from', type=Path)
    args = parser.parse_args()
    if args.stage_from:
        stage(args.stage_from, args.repository)
    else:
        validate(args.repository)
    print(f'{len(MODULES)} Mir modules checked at {GROUP}:{VERSION}')
