# Build and package Composer

Composer uses Java 21, Maven and Python 3.11+. Use the full JDK, not a headless
JRE. Native packages must be built on the target operating system. End users
do not need these build tools.

## Linux (Debian/Ubuntu x64)

Install Git, Maven, Python, a full JDK 21 with jpackage, fakeroot and dpkg-dev
from trusted sources. Verify java, javac, jpackage and mvn versions. From the
repository root:

```bash
python3 -m unittest discover -s tools -p 'test_*.py'
./package-composer.sh app-image
./package-composer.sh deb
```

Archive or move the verified portable image before the second build, because
Maven clean removes target.

## Windows 11 (x64)

Install a full JDK 21, Maven, Python 3.11+ and WiX 3 (for jpackage 21 MSI
building). Ensure JAVA_HOME and PATH select these tools. From PowerShell:

```powershell
python -m unittest discover -s tools -p 'test_*.py'
.\package-composer.ps1 app-image
.\package-composer.ps1 msi
```

Archive or move the portable image before the next build. No separate Java is
required for the built application.

## Output and checks

The scripts build Maven's regression suite, stage a native image, relocate it
and verify the bundled launcher. Native outputs are under target/packages.
CI also creates portable/installer qualification archives with checksums.
Run the manual installation checks before publishing any release. Sign the
Windows installer and document its signature, and do not bypass security
warnings.

The SF2 is intentionally omitted from this source snapshot. The public
download URL and exact size/hash are in
studio-resources/soundfonts/lotro-distribution.properties. If an actual bank is
present in soundfonts, the packager verifies its bytes before building.
The retained engine JAR is used by Maven and its upstream source and notices
are included; do not replace it with an untested engine build.
