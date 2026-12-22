# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check dependencies between map engine packages across production source sets."""
from pathlib import Path
import re


ENGINE = Path(__file__).resolve().parents[1] / "core/map-engine/src"


def dependencies(root=ENGINE, prefix="bes.max.bmaps.core.mapengine"):
    packages = {}
    for path in root.glob("*/kotlin/**/*.kt"):
        if "Test" in path.relative_to(root).parts[0]:
            continue
        text = path.read_text(encoding="utf-8")
        package = re.search(r"(?m)^package\s+([\w.]+)", text).group(1)
        if package == prefix or package.startswith(prefix + "."):
            packages.setdefault(package, []).append(text)

    def label(package):
        return package.removeprefix(prefix).lstrip(".") or "root"

    graph = {label(name): set() for name in packages}
    reference = re.compile(r"\b" + re.escape(prefix) + r"(?:\.\w+)*")
    for package, files in packages.items():
        for name in reference.findall("\n".join(files)):
            while name not in packages and name.startswith(prefix + "."):
                name = name.rsplit(".", 1)[0]
            if name in packages and name != package:
                graph[label(package)].add(label(name))
    return graph


def cycles(graph):
    def reachable(start):
        seen = set()
        pending = [start]
        while pending:
            node = pending.pop()
            if node not in seen:
                seen.add(node)
                pending.extend(graph.get(node, ()))
        return seen

    paths = {node: reachable(node) for node in graph}
    groups = []
    for node in sorted(graph):
        group = {other for other in paths if other in paths[node] and node in paths[other]}
        if len(group) > 1 and node == min(group):
            groups.append(group)
    return groups


if __name__ == "__main__":
    graph = dependencies()
    for package, imports in sorted(graph.items()):
        print(package, "->", *sorted(imports))
    if cycles(graph):
        raise SystemExit(f"Package cycles: {cycles(graph)}")
