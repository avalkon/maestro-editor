"""Build and verify Composer with the host JDK's jpackage.

The release scripts use this shared implementation to avoid divergent
installer metadata and verification between Windows, macOS and Linux.
No generated installer, runtime, or SoundFont is written outside target/.
"""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
NAME = "Composer"
MAIN = "com.digero.maestro.noteedit.StudioFrame"
TYPES = {"linux": ("app-image", "deb", "rpm"),
         "win32": ("app-image", "msi", "exe"),
         "darwin": ("app-image", "dmg", "pkg")}
ICON_SUFFIX = {"linux": ".png", "win32": ".ico", "darwin": ".icns"}
WINDOWS_UPGRADE_UUID = "2f054ad2-9297-4c55-bae0-12be74fd5318"
MAC_ID = "com.lotrocomposer.composer"
BANK = Path("soundfonts/LotroInstruments.sf2")
BANK_METADATA = Path("studio-resources/soundfonts/lotro-distribution.properties")
MODULES = "java.se,jdk.unsupported,jdk.charsets,jdk.crypto.ec"


def version(root: Path) -> str:
    node = ET.parse(root / "pom.xml").getroot().find("{http://maven.apache.org/POM/4.0.0}version")
    value = node.text.strip() if node is not None and node.text else ""
    if not re.fullmatch(r"\d+\.\d+\.\d+", value):
        raise ValueError(f"Expected a numeric major.minor.patch Maven version, got {value!r}")
    return value


def valid_soundfont(path: Path) -> bool:
    """Reject pointers and truncated/non-SF2 RIFF files before packaging."""
    try:
        with path.open("rb") as stream:
            header = stream.read(12)
        return (len(header) == 12 and header[:4] == b"RIFF"
                and header[8:] == b"sfbk"
                and 12 < path.stat().st_size == struct.unpack_from("<I", header, 4)[0] + 8)
    except OSError:
        return False


def verify_bank_distribution(root: Path, with_soundfont: bool = False) -> None:
    """Reject stale metadata even when native installers omit the bank.

    A checkout can contain an LFS pointer or the real binary. A public
    source-only checkout need not contain the asset at all.
    """
    fields = {}
    for line in (root / BANK_METADATA).read_text(encoding="ascii").splitlines():
        key, sep, value = line.strip().partition("=")
        if sep and not key.startswith(("#", "!")):
            fields[key.strip()] = value.strip()
    sha = fields.get("sha256", "")
    size_text = fields.get("size", "")
    if (not re.fullmatch(r"[0-9a-f]{64}", sha)
            or not re.fullmatch(r"[0-9]+", size_text)
            or not 12 < int(size_text) <= 0xffffffff + 8):
        raise ValueError("Invalid pinned SoundFont distribution metadata")
    expected = (int(size_text), sha)
    checksum_file = root / "soundfonts/SHA256SUMS.txt"
    if checksum_file.exists() and checksum_file.read_text(encoding="ascii").strip() != f"{sha}  {BANK.as_posix()}":
        raise ValueError("SoundFont SHA256SUMS.txt does not match the pinned distribution metadata")
    bank = root / BANK
    if not bank.exists():
        if with_soundfont:
            raise ValueError(f"Real, complete LOTRO SoundFont required: {bank}")
        print("SoundFont not in source checkout; verify the separate release asset before publishing.")
        return
    with bank.open("rb") as stream:
        prefix = stream.read(1024)
        if prefix.startswith(b"version https://git-lfs.github.com/spec/v1"):
            if with_soundfont:
                raise ValueError(f"Real, complete LOTRO SoundFont required (not an LFS pointer): {bank}")
            match = re.fullmatch(
                rb"version https://git-lfs.github.com/spec/v1\r?\noid sha256:([0-9a-f]{64})\r?\nsize ([0-9]+)\r?\n?",
                prefix)
            if not match or bank.stat().st_size != len(prefix):
                raise ValueError("Malformed SoundFont Git LFS pointer")
            actual = (int(match.group(2)), match.group(1).decode("ascii"))
        else:
            if not valid_soundfont(bank):
                raise ValueError(f"Invalid or incomplete LOTRO SoundFont: {bank}")
            stream.seek(0)
            actual = (bank.stat().st_size, hashlib.file_digest(stream, "sha256").hexdigest())
    if actual != expected:
        raise ValueError(f"SoundFont distribution metadata mismatch: expected {expected[0]} bytes SHA-256 {expected[1]}, got {actual[0]} bytes SHA-256 {actual[1]}. Verify the canonical bank and update the metadata before packaging.")
    print(f"SoundFont distribution verified: {actual[0]} bytes SHA-256 {actual[1]}")


def stage_payload(root: Path, stage: Path, with_soundfont: bool) -> None:
    for source, destination in (
        ("target/Composer.jar", "launcher/Composer.jar"),
        ("lib/Maestro-engine.jar", "lib/Maestro-engine.jar"),
        ("LICENSE", "LICENSE-Composer.txt"),
        ("LICENSE-Maestro.txt", "LICENSE-Maestro.txt"),
        ("engine-source/LICENSE.TXT", "licenses/engine-source-LICENSE.TXT"),
        ("packaging/THIRD-PARTY-NOTICES.txt", "THIRD-PARTY-NOTICES.txt"),
        ("packaging/licenses/Apache-2.0.txt", "licenses/Apache-2.0.txt"),
    ):
        src, dest = root / source, stage / destination
        if src.suffix == ".jar" and not zipfile.is_zipfile(src):
            raise ValueError(f"Build or restore the actual JAR first: {src}")
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dest)
    if with_soundfont:
        src = root / BANK
        if not valid_soundfont(src):
            raise ValueError(f"Real, complete LOTRO SoundFont required: {src}")
        dest = stage / BANK
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dest)


def icon(root: Path, platform: str, name: str) -> Path:
    return root / "packaging/icons" / (name + ICON_SUFFIX[platform])


def properties_value(value: str) -> str:
    """Properties files use ISO-8859-1 with escaped Unicode; preserve spaces in paths."""
    output = []
    for char in value:
        if char == "\\":
            output.append("\\\\")
        elif ord(char) > 127:
            for offset in range(0, len(char.encode("utf-16-be")), 2):
                output.append("\\u" + char.encode("utf-16-be")[offset:offset+2].hex())
        else:
            output.append(char)
    return "".join(output)


def write_association(root: Path, work: Path, platform: str) -> Path:
    props = work / "composer-project.properties"
    props.write_text("extension=cmpsr\nmime-type=application/x-lotro-composer\n"
                     "description=Composer project\nicon="
                     + properties_value(str(icon(root, platform, "project"))) + "\n", encoding="ascii")
    return props


def native_version(platform: str, release: str) -> str:
    # CFBundleVersion requires a positive first component in jpackage 21.
    # Offset every macOS major version so the native upgrade order remains
    # monotonic, including the eventual transition from Composer 0.x to 1.x.
    if platform == "darwin":
        major, minor, patch = map(int, release.split("."))
        return f"{major + 1}.{minor}.{patch}"
    return release


def common(root: Path, platform: str, release: str, dest: Path) -> list[str]:
    return ["--dest", str(dest), "--name", NAME, "--app-version", native_version(platform, release),
            "--vendor", "Sinduriel of Sting",
            "--description", "LOTRO music composition and arrangement",
            "--icon", str(icon(root, platform, "composer"))]


def image_options(root: Path, platform: str, release: str, dest: Path,
                  stage: Path, association: Path) -> list[str]:
    args = ["--type", "app-image", *common(root, platform, release, dest),
            "--input", str(stage), "--main-jar", "launcher/Composer.jar", "--main-class", MAIN,
            "--add-modules", MODULES,
            "--jlink-options", "--strip-debug --no-header-files --no-man-pages",
            "--java-options", "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED"]
    if platform == "darwin":
        # The association lives in the bundle's Info.plist on macOS.
        args += ["--mac-package-identifier", MAC_ID,
                 "--file-associations", str(association)]
    return args


def installer_options(root: Path, platform: str, kind: str, release: str,
                      dest: Path, image: Path, association: Path) -> list[str]:
    args = ["--type", kind, *common(root, platform, release, dest),
            "--app-image", str(image), "--file-associations", str(association),
            "--license-file", str(root / "LICENSE"),
            "--about-url", "https://github.com/avalkon/composer"]
    if platform == "linux":
        args += ["--linux-package-name", "lotro-composer", "--linux-shortcut",
                 "--linux-menu-group", "AudioVideo"]
        if kind == "rpm":
            args += ["--linux-rpm-license-type", "MIT"]
    elif platform == "win32":
        args += ["--win-menu", "--win-shortcut", "--win-upgrade-uuid", WINDOWS_UPGRADE_UUID]
    elif platform == "darwin":
        args += ["--mac-package-identifier", MAC_ID]
    return args


def image_paths(dest: Path, platform: str) -> tuple[Path, Path, Path]:
    if platform == "linux":
        image = dest / NAME
        return image, image / "bin/Composer", image / "lib/runtime"
    if platform == "win32":
        image = dest / NAME
        return image, image / "Composer.exe", image / "runtime"
    image = dest / (NAME + ".app")
    return image, image / "Contents/MacOS/Composer", image / "Contents/runtime/Contents/Home"


def verify(launcher: Path, runtime: Path, work: Path, release: str,
           with_soundfont: bool) -> None:
    # Run from an unrelated directory without a system Java on PATH.
    # The JVM's java.home is checked by the probe itself.
    # PATH is not needed by jpackage launchers. Keep Windows system variables
    # and dynamic-loader paths that may be needed by the native runtime.
    test_dir = work / "unrelated cwd"
    test_dir.mkdir()
    result = test_dir / "package-check.properties"
    env = os.environ.copy()
    for key in ("JAVA_HOME", "JDK_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "CLASSPATH"):
        env.pop(key, None)
    if sys.platform != "win32":
        env["PATH"] = str(test_dir)
    else:
        env["PATH"] = str(Path(env.get("SystemRoot", "C:/Windows")) / "System32")
    subprocess.run([str(launcher), "--package-check", str(result), str(runtime)],
                   cwd=test_dir, env=env, check=True, timeout=120)
    if not result.is_file():
        raise RuntimeError("Native launcher returned without a package-check report")
    values = dict(line.split("=", 1) for line in result.read_text(encoding="ascii").splitlines()
                  if "=" in line and not line.startswith("#"))
    expected = {"version": release, "runtime": "bundled", "engine": "ok",
                "manual": "ok", "icons": "6", "codec": "ok", "soundfontSetup": "ok"}
    if with_soundfont:
        expected["soundfont"] = "present"
    if any(values.get(key) != value for key, value in expected.items()):
        raise RuntimeError(f"Native package check failed: {values}")
    if values.get("soundfontDownload") not in ("pending", "configured"):
        raise RuntimeError("Native package did not report SoundFont download setup")
    if values.get("soundfont") not in ("present", "missing"):
        raise RuntimeError("Native package did not report SoundFont status")
    print("Native launcher verified:", values, flush=True)


def jpackage_executable() -> str:
    exe = "jpackage.exe" if sys.platform == "win32" else "jpackage"
    java_home = os.environ.get("JAVA_HOME")
    resolved = str(Path(java_home) / "bin" / exe) if java_home else shutil.which(exe)
    if not resolved or not Path(resolved).is_file():
        raise RuntimeError("A full JDK 21+ with jpackage/jlink is required")
    return resolved


def run(options: list[str], root: Path) -> None:
    subprocess.run(options, cwd=root, check=True)


def package(root: Path, platform: str, kind: str, with_soundfont: bool) -> list[Path]:
    if platform not in TYPES or kind not in TYPES[platform]:
        raise ValueError(f"{kind} cannot be built on {platform}; use {TYPES.get(platform, ())}")
    verify_bank_distribution(root, with_soundfont)
    release = version(root)
    jpackage = jpackage_executable()
    maven = shutil.which("mvn")
    if not maven:
        raise RuntimeError("Maven (mvn) is required")
    run([maven, "clean", "package"], root)
    target = root / "target"
    packages = target / "packages"
    packages.mkdir(exist_ok=True)
    # Publish only after all requested build steps and checks succeed.
    with tempfile.TemporaryDirectory(prefix="composer-package-", dir=target) as directory:
        work = Path(directory)
        stage, images, installers = work / "input", work / "images", work / "installers"
        images.mkdir()
        installers.mkdir()
        stage_payload(root, stage, with_soundfont)
        association = write_association(root, work, platform)
        run([jpackage, *image_options(root, platform, release, images, stage, association)], root)
        image, launcher, runtime = image_paths(images, platform)
        # Relocate before probing to catch hard-coded paths in launcher/JAR.
        relocated = work / "relocated app"
        relocated.mkdir()
        image.rename(relocated / image.name)
        image, launcher, runtime = image_paths(relocated, platform)
        verify(launcher, runtime, work, release, with_soundfont)
        if kind == "app-image":
            artifacts = [image]
        else:
            run([jpackage, *installer_options(root, platform, kind, release, installers, image, association)], root)
            artifacts = [file for file in installers.iterdir()
                         if file.is_file() and file.suffix.lower() == "." + kind]
            if not artifacts:
                raise RuntimeError(f"jpackage did not produce a .{kind} installer")
        outputs = [packages / file.name for file in artifacts]
        if any(path.exists() for path in outputs):
            raise FileExistsError("Refusing to replace an existing package")
        for file, destination in zip(artifacts, outputs):
            file.rename(destination)
        return outputs


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kind", nargs="?", default="app-image",
                        choices=sorted({kind for kinds in TYPES.values() for kind in kinds}))
    parser.add_argument("--with-soundfont", action="store_true",
                        help="Include the real local bank (only if you may distribute it)")
    args = parser.parse_args()
    try:
        for path in package(ROOT, sys.platform, args.kind, args.with_soundfont):
            print(f"Package ready: {path}")
        return 0
    except (ValueError, OSError, RuntimeError, subprocess.SubprocessError) as exc:
        print(f"Packaging failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
