"""Device-independent packager regressions; run with python3 -m unittest discover -s tools -p 'test_package_composer.py'."""
from pathlib import Path
import hashlib
import struct
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import package_composer as pc


class PackageTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="composer packaging ")
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.stage = self.root / "stage"
        self.bank = self.root / pc.BANK
        self.bank.parent.mkdir(parents=True)
        self.metadata = self.root / pc.BANK_METADATA
        self.metadata.parent.mkdir(parents=True)
        self.metadata.write_text("size=16\nsha256=" + "a"*64 + "\nurl=\n")
        (self.root / "pom.xml").write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0"><version>0.14.0</version></project>')
        for path in ("target/Composer.jar", "lib/Maestro-engine.jar"):
            jar = self.root / path
            jar.parent.mkdir(parents=True, exist_ok=True)
            with zipfile.ZipFile(jar, "w") as z:
                z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n")
        for name in ("LICENSE", "LICENSE-Maestro.txt", "engine-source/LICENSE.TXT",
                     "packaging/THIRD-PARTY-NOTICES.txt", "packaging/licenses/Apache-2.0.txt"):
            f = self.root / name
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_text("test license")

    def create_bank(self):
        self.bank.write_bytes(b"RIFF" + struct.pack("<I", 8) + b"sfbk" + b"data")

    def test_bank_validation(self):
        self.assertFalse(pc.valid_soundfont(self.bank))
        for content in (b"version https://git-lfs.github.com/spec/v1", b"RIFF\x04\0\0\0WAVE",
                        b"RIFF\xff\0\0\0sfbkdata"):
            self.bank.write_bytes(content)
            self.assertFalse(pc.valid_soundfont(self.bank))
        self.create_bank()
        self.assertTrue(pc.valid_soundfont(self.bank))

    def test_distribution_matches_lfs_pointer_or_binary(self):
        self.create_bank()
        data = self.bank.read_bytes()
        sha = hashlib.sha256(data).hexdigest()
        self.metadata.write_text(f"size={len(data)}\nsha256={sha}\nurl=\n")
        pc.verify_bank_distribution(self.root, True)
        checksums = self.root / "soundfonts/SHA256SUMS.txt"
        checksums.write_text("stale checksum")
        with self.assertRaisesRegex(ValueError, "SHA256SUMS.txt"):
            pc.verify_bank_distribution(self.root)
        checksums.write_text(f"{sha}  {pc.BANK.as_posix()}\n")
        self.bank.write_bytes(data[:-1] + b"x")  # different hash, same length/header
        with self.assertRaisesRegex(ValueError, "metadata mismatch"):
            pc.verify_bank_distribution(self.root)
        self.bank.write_text(f"version https://git-lfs.github.com/spec/v1\noid sha256:{sha}\nsize {len(data)}\n")
        pc.verify_bank_distribution(self.root)
        with self.assertRaisesRegex(ValueError, "not an LFS pointer"):
            pc.verify_bank_distribution(self.root, True)
        self.bank.write_text(f"version https://git-lfs.github.com/spec/v1\noid sha256:{'a'*64}\nsize {len(data)}\n")
        with self.assertRaisesRegex(ValueError, "metadata mismatch"):
            pc.verify_bank_distribution(self.root)
        self.bank.write_text("version https://git-lfs.github.com/spec/v1\nmalformed\n")
        with self.assertRaisesRegex(ValueError, "Malformed"):
            pc.verify_bank_distribution(self.root)
        self.bank.unlink()
        pc.verify_bank_distribution(self.root)
        with self.assertRaisesRegex(ValueError, "Real, complete"):
            pc.verify_bank_distribution(self.root, True)

    def test_stage_has_only_intended_payload(self):
        self.create_bank()
        pc.stage_payload(self.root, self.stage, False)
        self.assertFalse((self.stage / pc.BANK).exists())
        self.assertTrue((self.stage / "launcher/Composer.jar").is_file())
        self.assertTrue((self.stage / "lib/Maestro-engine.jar").is_file())
        self.assertTrue((self.stage / "licenses/Apache-2.0.txt").is_file())
        self.assertTrue((self.stage / "LICENSE-Composer.txt").is_file())
        self.assertTrue((self.stage / "LICENSE-Maestro.txt").is_file())
        pc.stage_payload(self.root, self.root / "with bank", True)
        self.assertEqual(self.bank.read_bytes(), (self.root / "with bank" / pc.BANK).read_bytes())
        self.bank.write_text("LFS pointer")
        with self.assertRaises(ValueError):
            pc.stage_payload(self.root, self.root / "invalid stage", True)

    def test_native_options(self):
        self.assertEqual(pc.version(self.root), "0.14.0")
        self.assertEqual(pc.native_version("darwin", "0.14.0"), "1.14.0")
        self.assertEqual(pc.native_version("darwin", "1.0.0"), "2.0.0")
        self.assertEqual(pc.native_version("linux", "0.14.0"), "0.14.0")
        for platform, kinds in pc.TYPES.items():
            with self.subTest(platform=platform):
                association = pc.write_association(self.root, self.root, platform)
                props = association.read_text()
                self.assertIn("extension=cmpsr\n", props)
                self.assertIn("mime-type=application/x-lotro-composer\n", props)
                self.assertIn("project" + pc.ICON_SUFFIX[platform], props)
                image_args = pc.image_options(self.root, platform, "0.14.0",
                                             self.root, self.stage, association)
                self.assertEqual(image_args[image_args.index("--main-jar")+1], "launcher/Composer.jar")
                self.assertEqual("--file-associations" in image_args, platform == "darwin")
                self.assertEqual(image_args[image_args.index("--app-version")+1],
                                 pc.native_version(platform, "0.14.0"))
                for kind in kinds[1:]:
                    args = pc.installer_options(self.root, platform, kind, "0.14.0",
                                                self.root, self.stage, association)
                    self.assertIn("--file-associations", args)
                    self.assertIn("--app-image", args)
                    self.assertNotIn("--input", args)
                    if platform == "linux":
                        self.assertIn("lotro-composer", args)
                        self.assertNotIn("--win-menu", args)
                    elif platform == "win32":
                        self.assertIn(pc.WINDOWS_UPGRADE_UUID, args)
                    else:
                        self.assertIn(pc.MAC_ID, args)
        self.assertEqual(pc.properties_value("C:\\My Folder\\é.ico"), "C:\\\\My Folder\\\\\\u00e9.ico")
        with self.assertRaises(ValueError):
            pc.package(self.root, "linux", "msi", False)

    def test_probe_requires_complete_matching_report(self):
        cases = [
            ("", False),
            ("version=0.13.1\nruntime=bundled\nengine=ok\nmanual=ok\nicons=6\ncodec=ok\nsoundfontSetup=ok\nsoundfontDownload=pending\nsoundfont=present\n", False),
            ("version=0.14.0\nruntime=bundled\nengine=ok\nmanual=ok\nicons=6\ncodec=ok\nsoundfontSetup=ok\nsoundfontDownload=pending\nsoundfont=missing\n", False),
            ("version=0.14.0\nruntime=bundled\nengine=ok\nmanual=ok\nicons=6\ncodec=ok\nsoundfontSetup=ok\nsoundfont=present\n", False),
            ("version=0.14.0\nruntime=bundled\nengine=ok\nmanual=ok\nicons=6\ncodec=ok\nsoundfontSetup=ok\nsoundfontDownload=invalid\nsoundfont=present\n", False),
            ("version=0.14.0\nruntime=bundled\nengine=ok\nmanual=ok\nicons=6\ncodec=ok\nsoundfontSetup=ok\nsoundfontDownload=pending\nsoundfont=present\n", True),
        ]
        for i, (report, valid) in enumerate(cases):
            with self.subTest(i=i):
                work = self.root / f"verify-{i}"
                work.mkdir()
                def launcher(args, **kwargs):
                    self.assertEqual(args[1], "--package-check")
                    self.assertNotIn("JAVA_HOME", kwargs["env"])
                    self.assertTrue(kwargs["check"])
                    if report:
                        Path(args[2]).write_text(report)
                with patch.object(pc.subprocess, "run", launcher):
                    if valid:
                        pc.verify(Path("Composer"), Path("runtime"), work, "0.14.0", True)
                    else:
                        with self.assertRaises(RuntimeError):
                            pc.verify(Path("Composer"), Path("runtime"), work, "0.14.0", True)

    def test_no_publication_until_launcher_verified(self):
        def fake_run(args, root):
            if "--type" not in args:  # fake Maven produces the fixture JAR above
                return
            kind = args[args.index("--type")+1]
            dest = Path(args[args.index("--dest")+1])
            if kind == "app-image":
                image, launcher, runtime = pc.image_paths(dest, "linux")
                launcher.parent.mkdir(parents=True)
                launcher.touch()
                runtime.mkdir(parents=True)
            else:
                (dest / "lotro-composer.deb").write_text("test installer")
        def success(launcher, runtime, work, release, with_soundfont):
            self.assertIn("relocated app", launcher.parts)
            self.assertTrue(launcher.exists())
            self.assertTrue(runtime.exists())
        with patch.object(pc, "jpackage_executable", return_value="jpackage"), \
             patch.object(pc.shutil, "which", return_value="mvn"), \
             patch.object(pc, "run", fake_run):
            with patch.object(pc, "verify", side_effect=RuntimeError("bad launcher")):
                with self.assertRaises(RuntimeError):
                    pc.package(self.root, "linux", "deb", False)
                self.assertEqual(list((self.root / "target/packages").iterdir()), [])
            with patch.object(pc, "verify", success):
                output = pc.package(self.root, "linux", "deb", False)
                self.assertEqual(output, [self.root / "target/packages/lotro-composer.deb"])
                self.assertTrue(output[0].is_file())


if __name__ == "__main__":
    unittest.main()
