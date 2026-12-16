#!/usr/bin/env python3
"""Fast architecture guard: vendor SDK imports must stay in optional adapter modules."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
ALLOWED_PREFIXES = (
    "ekam-firebase/",
    "ekam-launchdarkly/",
    "ekam-sentry/",
)
FORBIDDEN = (
    "com.google.firebase",
    "com.launchdarkly",
    "io.sentry",
)
SOURCE_ROOTS = ("ekam-core/src", "ekam-platform/src", "ekam-android/src",
                "ekam-testing/src", "feature")

def violations(root: Path = ROOT):
    found = []
    for source_root in SOURCE_ROOTS:
        base = root / source_root
        if not base.exists():
            continue
        for path in base.rglob("*.kt"):
            rel = path.relative_to(root).as_posix()
            if rel.startswith(ALLOWED_PREFIXES):
                continue
            for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
                stripped = line.strip()
                if stripped.startswith("import ") and any(name in stripped for name in FORBIDDEN):
                    found.append(f"{rel}:{number}: {stripped}")
    return found

if __name__ == "__main__":
    errors = violations()
    if errors:
        print("\n".join(errors), file=sys.stderr)
        sys.exit(1)
    print("Vendor SDK boundary verified.")
