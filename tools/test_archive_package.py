"""Regression tests for qualification artifact layout and integrity."""
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest
import zipfile

from archive_package import archive, sha256


class ArchiveTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / "pom.xml").write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0"><version>0.14.0</version></project>')
        for path in ("studio-resources/docs/Composer-User-Manual.pdf",
                     "packaging/DESKTOP-TEST-GUIDE.md"):
            p = self.root / path
            p.parent.mkdir(parents=True)
            p.write_bytes(b"test documentation")
        self.packages = self.root / "target/packages"
        self.packages.mkdir(parents=True)

    def test_windows_image_archive_and_checksums(self):
        image = self.packages / "Composer"
        (image / "runtime").mkdir(parents=True)
        (image / "Composer.exe").write_bytes(b"exe")
        dest = self.root / "portable"
        output = archive(self.root, "win32", "AMD64", "app-image", dest, "test-commit")
        with zipfile.ZipFile(output) as z:
            self.assertIn("Composer/Composer.exe", z.namelist())
        self.assertIn(sha256(output) + "  " + output.name, (dest / "SHA256SUMS.txt").read_text())
        self.assertIn("test-commit", (dest / "BUILD-INFO.txt").read_text())
        self.assertTrue((dest / "Composer-User-Manual.pdf").is_file())
        with self.assertRaises(FileExistsError):
            archive(self.root, "win32", "AMD64", "app-image", dest)

    @unittest.skipIf(sys.platform == "win32", "Unix permissions and symlinks")
    def test_linux_tar_preserves_launcher_and_symlink(self):
        image = self.packages / "Composer"
        (image / "lib/runtime").mkdir(parents=True)
        (image / "bin").mkdir()
        launcher = image / "bin/Composer"
        launcher.write_bytes(b"launcher")
        launcher.chmod(0o755)
        (image / "bin/alias").symlink_to("Composer")
        dest = self.root / "portable"
        output = archive(self.root, "linux", "x86_64", "app-image", dest)
        with tarfile.open(output) as t:
            self.assertEqual(t.getmember("Composer/bin/Composer").mode & 0o777, 0o755)
            self.assertEqual(t.getmember("Composer/bin/alias").linkname, "Composer")

    def test_installer_and_ambiguity(self):
        (self.packages / "test.msi").write_bytes(b"msi")
        result = archive(self.root, "win32", "AMD64", "msi", self.root / "installer")
        self.assertEqual(result.read_bytes(), b"msi")
        (self.packages / "other.msi").write_bytes(b"other")
        with self.assertRaises(ValueError):
            archive(self.root, "win32", "AMD64", "msi", self.root / "ambiguous")

    def test_reject_soundfont(self):
        image = self.packages / "Composer"
        (image / "runtime").mkdir(parents=True)
        (image / "Composer.exe").write_bytes(b"exe")
        (image / "test.sf2").write_bytes(b"private")
        with self.assertRaises(ValueError):
            archive(self.root, "win32", "AMD64", "app-image", self.root / "portable")


if __name__ == "__main__":
    unittest.main()
