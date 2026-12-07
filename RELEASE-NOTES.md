# Composer 0.15.0 — initial public release candidate

Composer is a composition-first desktop music workstation for creating,
arranging and exporting music for LOTRO.

## Highlights

- Multi-track arrangement, piano roll, clip editing, tempo/meter and automation.
- LOTRO instrument preview and native GM playback; ABC, MIDI and WAV export.
- Saved .cmpsr projects, recovery, backups and examples.
- MIDI keyboard recording, configurable control surfaces, saved banks and mappings.
- Native Linux and Windows packages with a bundled Java runtime.
- V2 LOTRO SoundFont setup with progress, cancellation and SHA-256 verification.
- A complete 21-page user manual accessible from Help.

## Compatibility

Planned initial targets: Debian/Ubuntu x64 (DEB and portable archive) and Windows
11 x64 (MSI and portable ZIP). macOS binaries are not included in the initial
public qualification scope.

The separate optional V2 bank is staged for the same v0.15.0 release as the
application packages. Its release asset is LotroInstruments.sf2; Composer checks
its pinned length and SHA-256 before installing it.
The bank has the instrument release-envelope corrections;
General MIDI works without any external bank. If the verified public download
is not available, import an authorized existing V2 SF2 through Transport.

## Known limitations and test scope

The app is a release candidate, not a guarantee of compatibility with every
controller, Linux distribution or complicated ABC arrangement. Review export
warnings and test in-game playback. Back up your compositions and saved MIDI
surface configuration before upgrading.

Final release assets, checksums, signing status and actual qualification results
must be verified before publishing these notes as a GitHub Release.
