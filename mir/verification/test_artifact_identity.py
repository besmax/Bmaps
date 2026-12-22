# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import json
from pathlib import Path
import tempfile
import unittest

import candidate


class ArtifactIdentityTest(unittest.TestCase):
    def test_correct_url_cannot_mask_an_invalid_logical_name(self):
        module = 'mir-android-native'
        url = f'{module}-{candidate.VERSION}.aar'
        component = dict(group=candidate.GROUP, module=module, version=candidate.VERSION)
        variants = [dict(name=name, files=[dict(name=url, url=url)]) for name in candidate.variants(module)]
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / 'native.module'
            path.write_text(json.dumps(dict(component=component, variants=variants)))
            (path.parent / url).touch()
            candidate.metadata(path, module, update=True)
            data = json.loads(path.read_text())
            file = data['variants'][0]['files'][0]
            for bad in (url + '.pom', '../' + url, None):
                file['name'] = bad
                path.write_text(json.dumps(data))
                with self.subTest(bad=bad), self.assertRaises(ValueError):
                    candidate.metadata(path, module)
