# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

import candidate


class PreviewGraphTest(unittest.TestCase):
    def test_api_alone_cannot_replace_android_runtime(self):
        names = ['androidApiElements-published', 'androidSourcesElements-published']
        with self.assertRaises(ValueError):
            candidate.check_variants('mir-core-android', names)

    def test_same_variant_cannot_be_listed_twice(self):
        names = ['jvmApiElements-published', 'jvmRuntimeElements-published', 'jvmSourcesElements-published']
        candidate.check_variants('mir-compose-jvm', names)
        with self.assertRaises(ValueError):
            candidate.check_variants('mir-compose-jvm', names + names[:1])

    def test_runtime_cannot_omit_the_native_aar(self):
        with self.assertRaises(ValueError):
            candidate.check_edges('mir-core-android', 'androidRuntimeElements-published', [])

    def test_redirect_must_select_the_requested_target(self):
        with self.assertRaises(ValueError):
            candidate.check_edges('mir-core', 'iosArm64ApiElements-published', [], 'mir-core-iossimulatorarm64')

    def test_revision_must_match_the_reviewed_git_export(self):
        import rehearsal
        with self.assertRaises(ValueError):
            rehearsal.check_revision('1' * 40, '2' * 40)
        with self.assertRaises(ValueError):
            rehearsal.check_revision('short', 'short')
        rehearsal.check_revision('a' * 40, 'a' * 40)
