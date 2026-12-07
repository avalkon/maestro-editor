<p align="center">
<img src="https://img.shields.io/github/downloads/avalkon/maestro-editor/total?label=Downloads" alt="Downloads" />
 <img src="https://img.shields.io/badge/Windows-supported-0078D6?logo=windows&logoColor=white" alt="Windows" />
  <img src="https://img.shields.io/badge/Linux-supported-FCC624?logo=linux&logoColor=white" alt="Linux" />
  <img src="https://img.shields.io/badge/macOS-supported-000000?logo=apple&logoColor=white" alt="macOS" />
</p>


# Maestro-Editor 4.7.7-B4 (Beta 4)

This fork written and maintained by Sinduriel of The Feral Housewives (Sting)

If you would prefer a more fully featured program, [Composer](https://github.com/avalkon/composer/releases/tag/v0.15.0) provides a fully featured midi/abc editor workspace!

For End Users:

See [latest releases](https://github.com/avalkon/maestro-editor/releases)  for downloads.

Fixed in beta 4:

- Fixed composed ABC export not marking natural notes after accidentals in the same bar (This issue exposed itself composing in Gm, an A^(Bb) would turn subsequent A's(A) in the same bar into A^'s(Bb), now any natural after an accidental uses = preceding it, same as normal Maestro exports.)
- Fixed that Maestro would silently change note timing on export if notes were too short or had too fast an attack.
- Oversize chords now warn when exporting a composed ABC with the location of chords over 6 notes.
- Timing issues now warn instead of silently modifying the musical sound if there's an unplayable section/note.
- Composition export format now matches normal Maestro export formatting, except that musical bar notation is retained to ensure correct musicality.
- Fixed authored exports being in their actual key instead of c-maj, which made lotro play strange stuff instead.


Beta 2.1 fixes a whole host of things you may or may not have even noticed. 

Fixed:

- Fixed missing notes in whole-song moves.
- Fixed authored track colorations.
- Fixed stats being broken for new compositions.
- Fixed tune editor pitch & volume on authored parts.
- One piano roll edit to a track now copies the entire track to an authored track and
  deselects the imported track, but both can still be selected at the same time. I didn't
  see any other way to fix some of the super-broken things I created when chasing another issue.
- Fixed an issue where, with certain files, during playback, if you seeked into a tempo change
  section with a soloed, authored-copy track, playback could make the entire rest of the song play
  at the tempo from the playhead's seeked-to position.
- Tune editor tempo and accelerando now work with authored tracks properly.

Beta 2 combines Maestro 4.7.6-derived source with an integrated piano-roll and introduces 
**File → New ABC Composition**, with project-owned notes,LotRO instrument parts, and 
preview-visible authored parts. Import-based export still omits empty tracks, as in upstream Maestro.

If you encounter any issues you can't figure out, please feel free to submit an 
issue or contact me in-game, or find me through the official LotRO or Sting discords.


## Independent imported and authored lanes (test build)

On first piano-roll edit, a full authored copy is selected and the original
imported part is initially unchecked. Both checkboxes can subsequently be
controlled independently. With both checked, their notes play together, and
note counts/polyphony include both. Imported source settings remain intact.
This state persists in MSX via `<importedSource>` elements.

Note: LOTRO ABC is monophonic for a given pitch within one part. A simultaneous
same-pitch attack from both lanes cannot be exported as two independent voices;
route the authored copy to another Song Part for completely independent voices.

## Authored playback highlighting (test build)

Authored preview rows now highlight notes whenever any routed destination's
preview track is audible, even when the currently displayed Song Part does not
contain the authored source. The effective MIDI track mute/solo state controls
highlighting. Selecting another Song Part no longer extinguishes notes that
are still playing in a different destination.

## Known beta caveats

- Strict LOTRO exported ABC should be validated in ABC Player; keep backups.


See the User Manual for feature overviews, workflows, shortcuts, and limitations.

## Upstream project history

<!-- Project -->

<p align="center">
  <a href="https://discord.gg/f7hGqmY9xF"><img src="https://img.shields.io/discord/1496644400590094540?logo=discord&logoColor=white&label=Discord&color=5865F2" alt="Discord" /></a>
  <a href="https://maestro.miraheze.org"><img src="https://img.shields.io/badge/Wiki-maestro.miraheze.org-yellow?logo=googlechrome&logoColor=white" alt="Wiki" /></a>
  <a href="https://github.com/NikolaiVChr/maestro/releases"><img src="https://img.shields.io/github/v/release/NikolaiVChr/maestro?label=Latest%20Release" alt="Latest release" /></a>
  <a href="https://github.com/NikolaiVChr/maestro/releases"><img src="https://img.shields.io/github/downloads/NikolaiVChr/maestro/total?label=Downloads" alt="Downloads" /></a>
</p>

<!-- Development -->

<p align="center">
  <img src="https://img.shields.io/badge/Windows-supported-0078D6?logo=windows&logoColor=white" alt="Windows" />
  <img src="https://img.shields.io/badge/Linux-supported-FCC624?logo=linux&logoColor=white" alt="Linux" />
  <img src="https://img.shields.io/badge/macOS-supported-000000?logo=apple&logoColor=white" alt="macOS" />
</p>


# Maestro and Abc Player

**Maestro**, **Abc Player** and **Abc Tools** are music apps for [The Lord of the Rings Online](https://www.lotro.com/).

See the [latest releases](https://github.com/NikolaiVChr/maestro/releases) for downloads.

Project documentation is available on the **[Maestro Wiki](https://maestro.miraheze.org/)**.

For questions, discussion, development feedback or contact with other users, join the **[Maestro Discord](https://discord.gg/f7hGqmY9xF)**.

## Developers

Maestro and Abc Player were originally created by **Digero of Landroval**.

They are currently maintained and further developed by **Aifel of Meriadoc** and **Elamond of Peregrin**.

**Asgloin of Meriadoc** and **Karloman** have also contributed to the codebase.

## Data Sources

Lotro instrument names and samples are from Lord of the Rings Online.  

XG, GS and GM2 instrument and drum kit names, excluding individual drum hit names, are largely based on data from **[Jazz-soft](https://github.com/jazz-soft/JZZ-midi-GM)**.
