# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check dependencies between map engine packages across production source sets."""
from pathlib import Path
import re
import subprocess
from functools import lru_cache

if __package__:
    from .check_mir_kdoc import compiler_classpath
else:
    from check_mir_kdoc import compiler_classpath


ENGINE = Path(__file__).resolve().parents[1] / "core/map-engine/src"


@lru_cache(maxsize=1)
def production_graph():
    return dependencies(ENGINE)


def dependencies(root=None, prefix="bes.max.bmaps.core.mapengine"):
    if root is None:
        return production_graph()
    packages = {}
    files = sorted(path for path in root.glob("*/*/**/*.kt")
                   if path.relative_to(root).parts[1] in ("java", "kotlin")
                   and not path.relative_to(root).parts[0].lower().endswith("test"))
    source = Path(__file__).with_name("EngineReferences.java")
    result = subprocess.run(["java", "-Dstdout.encoding=UTF-8", "-cp", compiler_classpath(), str(source), *files],
                            check=True, stdout=subprocess.PIPE, encoding="utf-8")
    for path, text in zip(files, result.stdout.splitlines(), strict=True):
        text = re.sub(r"\s*\.\s*", ".", text)
        declaration = re.search(r"\bpackage\s+([\w.]+)", text)
        if not declaration:
            raise ValueError(f"No package declaration in {path}")
        package = declaration.group(1)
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
