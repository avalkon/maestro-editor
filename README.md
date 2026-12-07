# Composer — music composition for LOTRO

Composer is a standalone desktop music composition and sequencing application
for The Lord of the Rings Online, developed by Sinduriel of Sting. Write and
arrange multi-track songs with a piano roll, audition your arrangements,
and export compatible ABC parts for in-game performance.

![Composer arrangement and piano roll](studio-preview.png)

## Get Composer

When a release is available, see [Releases](https://github.com/avalkon/composer/releases)
for the packages, checksums and release notes matching your operating system.

| Platform | Download |
| --- | --- |
| Debian/Ubuntu Linux (x64) | DEB installer or portable tar.gz |
| Windows 11 (x64) | MSI installer or portable ZIP |
| macOS | Not yet officially supported; desktop qualification is pending |

Native packages include a Java runtime. You do not need to install Java,
Maven or Git. Download only from the official release page. Verify the published
checksum, and do not override OS security warnings.

## Features

- Arrange clips and edit notes, velocities, automation and tempo.
- Import MIDI, ABC and legacy Maestro/Studio projects; save compositions as
  `.cmpsr` files without modifying the original import.
- Audition with General MIDI or the optional LOTRO SoundFont. Export ABC,
  MIDI and WAV; review instrument/part warnings before performing in game.
- Connect MIDI keyboards and control surfaces, learn controls, save per-device
  mappings, manage banks and restore a saved surface when its device ID changes.
- Recover unsaved work, maintain rotating backups and customize the workspace.

## First run

1. Install or extract the portable application and launch Composer.
2. Use **Transport > Set up LOTRO SoundFont** to install the verified V2 bank
   when available. General MIDI preview works without the SoundFont.
3. Choose **Project > Open example composition** to explore an original example.
4. Read the [user manual (PDF)](studio-resources/docs/Composer-User-Manual.pdf)
   or the [web-readable manual](docs/Composer-User-Manual.md).

The SoundFont is a separate 248.7 MB download and is installed in your user
directory, not the application folder. Existing compatible banks are retained.

## Documentation and support

- [Installation and qualification guide](packaging/DESKTOP-TEST-GUIDE.md)
- [Building native packages](packaging/BUILD-PACKAGES.md)
- [Report a problem](https://github.com/avalkon/composer/issues): include the
  Composer version, operating system, selected sound mode and reproducible steps.
  Avoid sharing personal music projects or private logs.

## License and credits

Composer-specific code and documentation are available under the [MIT license](LICENSE).
Existing upstream and dependency licenses remain in effect. The MIT license
does not grant rights to third-party instrument recordings.

Composer uses the retained Maestro/ABC Player engine, originally created by
Ben Howell (Digero of Landroval), with further development by Aifel of Meriadoc,
Elamond of Peregrin and other contributors. See [the upstream MIT notice](LICENSE-Maestro.txt)
and [third-party notices](packaging/THIRD-PARTY-NOTICES.txt). The optional LOTRO
instrument recordings are credited to Standing Stone Games. Composer is an
independent community project, not an official LOTRO product.
