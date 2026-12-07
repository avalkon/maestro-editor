LOTRO Instruments — canonical V2

The soundbank was reconstructed from the original Maestro-Editor recordings supplied
with the project. All 23 registry presets are present plus default and percussion
aliases. V2 corrects instrument release envelopes. It is not the exact archived upstream SF2 binary. The WAV sample data is
retained at its original sample rate without resampling.

Original sound recordings: Standing Stone Games
Original Maestro project: Ben Howell (Digero) and contributors
SoundFont generator: tools/build-lotro-soundfont.py
Program registry: tools/lotro-registry.tsv

The separately distributed V2 bank is 248709342 bytes. See SHA256SUMS.txt.

Composer searches the application soundfonts directory, then the writable
user folder ~/.maestro-studio/soundfonts/LotroInstruments.sf2, then the
current working directory. An invalid bank or Git LFS pointer is skipped.
Select Transport > Use installed LOTRO SoundFont to rescan, or choose a
custom SoundFont manually.
