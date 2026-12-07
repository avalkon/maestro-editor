# Composer — installation and desktop qualification

Choose the archive or installer matching your OS and CPU in the official
repository's Releases page. Verify the downloaded file's SHA-256 against the
release checksum. On Linux use sha256sum; on Windows use Get-FileHash
-Algorithm SHA256 in PowerShell. If security software blocks an unsigned
candidate, stop and report it rather than disabling protections.

## Linux

Extract the portable tar.gz (preserve permissions) and run Composer/bin/Composer,
or use your normal package installer with the DEB. For a downloaded local DEB,
use sudo apt install ./filename.deb after verifying the package.

## Windows 11

Extract the portable ZIP and open Composer.exe, keeping the installation folder
intact, or install the MSI and launch Composer from the Start menu.

## Test before upgrading

Back up your compositions, SoundFont and exported MIDI surface configuration.

- Launch; verify Help > About and Help > User manual (PDF).
- Open the original example and play in General MIDI.
- From Transport > Set up LOTRO SoundFont, download the verified V2 bank if the
  public URL is available, or install an authorized local SF2. No admin access
  is needed; cancel safely or retry. Restart and confirm detection.
- Edit, save and reopen a disposable .cmpsr composition. Test a MIDI/ABC import
  and WAV, MIDI and ABC export.
- Confirm MIDI surface mappings and reconnection on any physical devices used.
- Check install/upgrade/uninstall on a disposable user profile. Test project
  file associations and verify that user compositions and SoundFont survive.
- Report failures via https://github.com/avalkon/composer/issues with the version,
  OS, expected result, actual result and exact steps.

macOS desktop qualification remains pending; the initial release targets
Linux x64 and Windows 11 x64.
