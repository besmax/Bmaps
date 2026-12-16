# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Verify a complete Mir M05 budget selection without evaluating measurements."""

import argparse
from decimal import Decimal, InvalidOperation
import hashlib
import json
from pathlib import Path


V1 = Path(__file__).with_name("budgets-v1.json")
V1_SHA256 = "f5e1c663d5ea1728febcca1a76cb7c0fbe2df80bc83c61ce6cf9f4bf52fcd2b3"


def unique_fields(pairs):
    fields = {}
    for key, value in pairs:
        if key in fields:
            raise ValueError(f"duplicate field {key!r}")
        fields[key] = value
    return fields


def exact_float(token):
    # A slightly relaxed percentage can round back to the frozen value.
    value = float(token)
    if Decimal(token) != value:
        raise ValueError("inexact budget number")
    return value


def check_selection(path):
    selection = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique_fields,
                           parse_float=exact_float)
    canonical = json.dumps(selection, sort_keys=True, separators=(",", ":"), allow_nan=False)
    if hashlib.sha256(canonical.encode()).hexdigest() != V1_SHA256:
        raise ValueError("selection differs from the frozen Mir M05 v1 thresholds or workload")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("selection", type=Path, nargs="?", default=V1)
    args = parser.parse_args()
    try:
        check_selection(args.selection)
    except (OSError, ValueError, InvalidOperation, RecursionError) as error:
        parser.error(str(error))
    print("Mir M05 v1 selection verified. No renderer measurements evaluated.")


if __name__ == "__main__":
    main()
