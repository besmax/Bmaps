# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

import central_bundle as bundle


class CentralBundleTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.repo = self.root / 'repo'
        self.repo.mkdir()
        self.file = self.repo / 'example.jar'
        self.file.write_bytes(b'original')
        self.revision = 'a' * 40

    def test_pin_binds_revision_paths_and_content(self):
        original = bundle.pin(self.repo, self.revision)
        self.assertNotEqual(original, bundle.pin(self.repo, 'b' * 40))
        self.file.write_bytes(b'changed')
        self.assertNotEqual(original, bundle.pin(self.repo, self.revision))
        self.file.write_bytes(b'original')
        self.file.rename(self.repo / 'another.jar')
        self.assertNotEqual(original, bundle.pin(self.repo, self.revision))

    def test_zip_contains_only_pinned_maven_paths(self):
        path = self.root / 'central.zip'
        files = bundle.inventory(self.repo)
        bundle.pack(self.repo, path, files)
        with ZipFile(path) as archive:
            self.assertEqual(archive.namelist(), ['example.jar'])
        with self.assertRaises(FileExistsError):
            bundle.pack(self.repo, path, files)

    def test_changed_payload_never_activates(self):
        files = bundle.inventory(self.repo)
        self.file.write_bytes(b'changed')
        path = self.root / 'central.zip'
        with self.assertRaises(ValueError):
            bundle.pack(self.repo, path, files)
        self.assertFalse(path.exists())

    def test_rehearsal_key_and_short_key_id_are_rejected(self):
        for key, listing in [('ABCD', ''), ('A' * 40, 'uid:::::::::Mir local rehearsal <test@invalid.example>:\n')]:
            with self.assertRaises(ValueError):
                bundle.check_key(key, listing)

    def test_unsigned_mode_does_not_run_rehearsal(self):
        script = Path(__file__).with_name('prepare_candidate.sh').read_text()
        self.assertIn('if [[ "$mode" == --unsigned ]]', script)
        self.assertLess(script.index('exit 0'), script.index('rehearsal.py'))

    def test_exact_key_required(self):
        key = 'A' * 40
        listing = f'sec:u:4096:1:id:123::::::scSC:::+:\nfpr:::::::::{key}:\nuid:::::::::Mir Release Signing (besmax):\n'
        bundle.check_key(key, listing)
        with self.assertRaises(ValueError):
            bundle.check_key('B' * 40, listing)
        with self.assertRaises(ValueError):
            bundle.check_key(key, listing.replace('Mir Release Signing (besmax)', 'Mir local rehearsal <test@invalid.example>'))

    def test_expired_or_unusable_primary_key_is_rejected(self):
        key = 'A' * 40
        for state, usage in [('e', 'scSC'), ('r', 'scSC'), ('u', 'cC')]:
            with self.assertRaises(ValueError):
                bundle.check_key(key, f'sec:{state}:4096:1:id:123::::::{usage}:::+:\nfpr:::::::::{key}:')

    def test_build_paths_in_native_payload_block_signing(self):
        for suffix, member in [('aar', 'jni/x86/libmir.so'), ('klib', 'default/targets/ios/included/libbx.a')]:
            archive = self.repo / f'native.{suffix}'
            for root in (b'/tmp/random', b'/Users/developer/work'):
                with ZipFile(archive, 'w') as z:
                    z.writestr(member, b'prefix\x00' + root + b'/mir/build/deps/bgfx-src/bx/src/bx.cpp')
                with self.assertRaises(ValueError):
                    bundle.check_native_paths(self.repo)
            with ZipFile(archive, 'w') as z:
                z.writestr(member, b'prefix\x00./mir/build/deps/bgfx-src/bx/src/bx.cpp')
            bundle.check_native_paths(self.repo)
