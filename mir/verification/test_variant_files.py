# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

import candidate


class VariantFilesTest(unittest.TestCase):
    def test_api_needs_the_matching_interop(self):
        module = 'mir-core-iosarm64'
        variant = dict(name='iosArm64ApiElements-published', files=[dict(url=f'{module}-{candidate.VERSION}.klib')])
        with self.assertRaises(ValueError):
            candidate.check_files(module, variant)
        variant['files'].append(dict(url=f'{module}-{candidate.VERSION}-cinterop-mir.klib'))
        candidate.check_files(module, variant)

    def test_root_cannot_redirect_and_supply_files(self):
        variant = dict(name='jvmApiElements-published', files=[dict(url='mir-core.jar')])
        with self.assertRaises(ValueError):
            candidate.check_files('mir-core', variant)

    def test_android_cannot_substitute_a_pom_or_expose_private_coordinates(self):
        variant = dict(name='androidRuntimeElements-published')
        for suffix in ('.pom', '.module', '-sources.jar'):
            variant['files'] = [dict(url=f'mir-core-android-{candidate.VERSION}{suffix}')]
            with self.assertRaises(ValueError):
                candidate.check_files('mir-core-android', variant)
        variant['files'] = [dict(url=f'mir-core-android-{candidate.VERSION}.aar')]
        candidate.check_files('mir-core-android', variant)
        for key in ('dependencyConstraints', 'capabilities'):
            with self.assertRaises(ValueError):
                candidate.check_files('mir-core-android', dict(variant, **{key: [dict(group='bes.max.mir')]}))
