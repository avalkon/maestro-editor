"""Stage a verified native package and its documentation for CI qualification testing."""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import platform
import shutil
import sys
import tarfile

from package_composer import ROOT, TYPES, image_paths, version


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def archive(root: Path, host: str, arch: str, kind: str, dest: Path,
            commit: str = "local build") -> Path:
    if kind not in TYPES.get(host, ()):
        raise ValueError(f"Unsupported {host} package type: {kind}")
    packages = root / "target/packages"
    prefix = f"Composer-{version(root)}-{host}-{arch}"
    if dest.exists():
        raise FileExistsError(f"Refusing to overwrite staged artifacts: {dest}")
    dest.mkdir(parents=True)
    if kind == "app-image":
        image, launcher, runtime = image_paths(packages, host)
        if not launcher.is_file() or not runtime.is_dir():
            raise ValueError("Build and verify the app image before archiving it")
        if any(p.is_file() for p in image.rglob("*.sf2")):
            raise ValueError("Qualification archives must not include a SoundFont")
        if host == "win32":
            output = Path(shutil.make_archive(str(dest / prefix), "zip", image.parent, image.name))
        else:
            output = dest / (prefix + ".tar.gz")
            with tarfile.open(output, "w:gz", dereference=False) as bundle:
                bundle.add(image, arcname=image.name)
    else:
        matches = [p for p in packages.iterdir() if p.is_file() and p.suffix.lower() == "." + kind]
        if len(matches) != 1:
            raise ValueError(f"Expected exactly one .{kind} installer; found {len(matches)}")
        output = dest / (prefix + "." + kind)
        shutil.copy2(matches[0], output)
    for source in ("studio-resources/docs/Composer-User-Manual.pdf",
                   "packaging/DESKTOP-TEST-GUIDE.md"):
        shutil.copy2(root / source, dest / Path(source).name)
    (dest / "BUILD-INFO.txt").write_text(
        f"Composer {version(root)}\nCommit: {commit}\nOS: {host}\nCPU: {arch}\n"
        f"Format: {kind}\nQualification only; not release-signed or notarized.\n"
        "Standard CI build without the optional LOTRO SoundFont.\n", encoding="utf-8")
    files = sorted(dest.iterdir())
    (dest / "SHA256SUMS.txt").write_text(
        "".join(f"{sha256(p)}  {p.name}\n" for p in files), encoding="ascii")
    return output


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kind", choices=TYPES.get(sys.platform, ()))
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    print(archive(ROOT, sys.platform, platform.machine(), args.kind, args.destination.resolve(),
                  os.environ.get("GITHUB_SHA", "local build")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
