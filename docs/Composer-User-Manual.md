# Composer User Manual

Composer 0.15.0 | Desktop music composition for The Lord of the Rings Online

This guide covers the composition-first application, not the legacy Maestro converter. Menu names and defaults refer to Composer 0.15.0. The native application is still a release candidate; desktop audio, hardware devices and installer integration require qualification on your system.

## 01 | Install and configure

### Choose a package

Use the package for your operating system and CPU architecture. A native package includes Java; do not install a separate Java runtime just to use Composer.

- **Windows:** install the MSI (or EXE when supplied), then launch Composer from Start. For the portable image, extract all files and run Composer.exe in its folder.
- **macOS:** open the DMG and copy Composer.app to Applications, or use the PKG installer when supplied. A portable .app must be extracted as a complete bundle.
- **Linux:** use your distribution's package manager to install the DEB or RPM. For the portable archive, extract it and run Composer/bin/Composer. The package identifier is lotro-composer, not PHP's Composer.

Do not run a package that your OS or security software blocks or flags as suspicious. Release-test builds may be unsigned or not notarized; report the exact warning to the maintainer. Do not disable security features to force an installation.

### Set up LOTRO sounds

1. If no valid bank is found, Composer offers first-launch setup. You can reopen it in Transport > Set up LOTRO SoundFont. Existing banks are detected without a download.
2. Choose Download and install (248.7 MB) when a public source is configured, or Install existing SF2 and select the official V2 bank. If the public download is not available, install the verified V2 bank from a local file. Composer verifies the exact size and SHA-256, shows progress and saves only a complete file.
3. The user folder stays intact across updates:
   - Windows: %USERPROFILE%\.maestro-studio\soundfonts
   - macOS/Linux: ~/.maestro-studio/soundfonts
4. Choose General MIDI or Cancel to continue without the bank. The setup does not nag again at startup; retry from Transport. Use custom LOTRO SoundFont for other compatible banks.

> The app checks its installation first, then the user folder, then the working directory. Existing valid banks are retained; a Git LFS pointer or truncated file is not the SF2.

### Updating safely

Back up compositions, your SoundFont and local settings. Export MIDI surface settings through Transport > Export surface configuration. Use a copy of important projects until the new version has been tested. macOS native bundle metadata uses 1.15.0 for the app version 0.15.0; Help > About Composer reports the actual app version.

## 02 | Your first composition

### Follow this five-minute exercise

1. Start Composer. Select Project > Open example composition to explore the supplied multi-track song, or Project > New composition for a blank song with a starter clip.
2. In Tracks, choose a clip and select the track you want to edit. The Piano Roll displays its notes. Use the GM / LOTRO selectors to choose an instrument independently for MIDI export and LOTRO preview.
3. Turn Draw on. Click an empty position in the piano roll to place a note. Drag the note to a different pitch/time, or drag its right edge to change duration.
4. Click the time ruler to set the playhead. Press Space (Play / pause) to listen. Use Stop to end playback. Check the footer's selected sound source if no sound is heard.
5. Select Tracks > Add LOTRO instrument, then double-click an empty lane to create a clip. Draw a second part and adjust its LEVEL and pan in the Mixer Console.
6. Choose Project > Save as and save a new .cmpsr file in a folder you control. Rename it through Project > Rename composition or edit its title in Song Info.
7. In the LOTRO sidebar, review any warnings and use Go to warning. Export a separate MIDI or LOTRO ABC file via Project; never overwrite your imported source.

### When something goes wrong

Ctrl+Z undoes a project edit; Ctrl+Y redoes it. Undo does not remove an exported file or reverse changes to the personal phrase library. Check the selected track and clip before editing. If a keyboard shortcut has been customized, use its menu command instead.

### What a project contains

A .cmpsr is Composer's editable song: tracks, instrument assignments, clips, notes, timing maps, automation, phrases, groups, mixer state and song metadata. MIDI, ABC and WAV are outputs for other tools. Save your native project even if your final aim is only to play a LOTRO ABC song.

## 03 | Find your way around

### Main workspace

<!-- diagram: workspace -->

- **Tracks:** arrangement lanes, clip thumbnails, track headers, pinned time ruler and total-polyphony graph. Select a clip to edit or a track to mix. Drag the track number to reorder the track and its mixer strip.
- **Piano Roll:** edit pitches and note lengths, draw notes, adjust velocity or track controller data. Current part / All parts chooses the editing scope. The reference clip defines the visible editing time range.
- **Mixer Console:** audio/MIDI controls per track and master; LEVEL/REL, pan, mute (M), solo (S), record arm (R), and activity meters.
- **Sidebar:** Stats, Song Info and LOTRO diagnostics. Song Info edits title, composer and transcriber; click Apply or press Enter to store a field.

### Customize the layout

Drag the adjacent pane dividers to resize. Use the section header +/- buttons to collapse or restore a pane without losing its size budget. Drag a pane header onto another pane to reorder them. Workspace > Restore all panes opens folded panes; Reset workspace layout restores default order and sizes.

Drag the sidebar tab strip to the opposite side or use Workspace > Move sidebar to other side. Toggle sidebar visibility from Workspace. Pane sizes, order, workspace views, window position and zoom are remembered locally.

## 04 | Notes and the piano roll

### Everyday editing

| Gesture (default) | Result |
| --- | --- |
| Click empty space with Draw on | Create a note at the snapped position. |
| F4 + click empty space with Draw off | Place a note without entering Draw mode. |
| Click a note; Ctrl+click more notes | Select / toggle notes. |
| Shift+drag empty area | Marquee-select notes. |
| Drag note body / right edge | Move pitch or time / resize duration. |
| Right-click a note | Remove that note. |
| Shift+click overlapping notes | Cycle through exactly coincident notes. |
| Ctrl+wheel / Shift+wheel | Pointer-centered zoom / horizontal scroll. |

The normal wheel changes piano register. Move a note near the viewport edge to autoscroll. Selected notes display pitch, time, duration and velocity. Drag velocity bars or edit the velocity value; multi-note edits apply a relative delta, clamped to 1-127.

### Edit several parts

Enable All parts and use Parts… to choose Editable, Ghost or Hidden for tracks overlapping the current clip. Ghosts are read-only; muted/solo-excluded tracks may appear as ghosts. The active part remains editable. New notes and ordinary Ctrl+V paste into the active clip.

Use Edit > Paste notes across original tracks to preserve the source track identities and relative timing of a copied multi-track selection. Missing source tracks cause the command to stop instead of guessing destinations. Edit > Fit visible note pitches frames the current visible notes.

### Playable pitch range

Workspace > Show LOTRO playable range indicates which pitches the selected instrument can play. Out-of-range notes are still editable and exported to MIDI, but skipped by LOTRO preview/export. Compose > Fit notes to LOTRO range octave-folds the selection (or current clip) into the playable range. Check the musical result before exporting.

## 05 | Arrange and organize clips

### Editing clips

A clip is a movable time container for editable notes. It has a start/end and its own notes; silence at its edges is permitted. Double-click an empty arrangement lane to create a clip.

| Action | How to do it |
| --- | --- |
| Move | Drag the clip horizontally or to a different track. |
| Copy | Ctrl+drag; source remains independent. |
| Resize without retiming | Shift+drag from the nearer left/right edge; existing notes are protected. |
| Slip | Alt+drag to shift notes within unchanged clip boundaries. |
| Split | Seek inside the clip; Clips > Split at cursor (S). |
| Merge | Clips > Merge with next clip; gaps and absolute notes are retained. |
| Stretch | Clips > Stretch clip; scales note starts and durations. |
| Duplicate | Clips > Duplicate clip. |

Splitting through a note creates two attacks. Resize differs from stretch: resize changes the container, stretch changes the rhythm. Transpose notes using Clips > Transpose clip or Tracks > Transpose track; out-of-MIDI-range shifts are rejected.

### Multi-clip selections and groups

Ctrl+click toggles clips; Shift+click selects a time-and-track rectangle from the active clip. Moving, copying and deleting maintain offsets. Ctrl+Shift+C copies, Ctrl+Shift+V pastes at the cursor. If you paste from an original source lane, Composer preserves source-lane positions; selecting another lane intentionally shifts the group.

Use Clips > Group selected clips to save a named group in the project. Clicking a member selects the group; select it by name with Select clip group. Ungroup removes the membership without deleting notes. Single-clip commands still operate on the active clip.

## 06 | Time, snap and transport

### Navigate and set the grid

The arrangement and roll share a 960 PPQ musical timeline. Snap fractions divide the **current measure**, not a fixed whole note: 1/12 creates twelve subdivisions in any meter. At distant zoom levels only some lines may be visible. Draw, resize, quantize, seek and insert automation use this grid.

- Click/drag a time ruler to seek; playback pauses during scrubbing and resumes when released if it was playing.
- Enable Follow to keep the playhead in view. Ctrl+wheel zooms around the pointer; Shift+wheel scrolls horizontally.
- Ctrl+Home goes to current/previous bar start; Ctrl+End to the next bar. Ctrl+Left/Right jump five bars, and Ctrl+Shift+Left/Right ten. Marker and loop commands are also available through Transport.

### Tempo and meter maps

Set tempo or meter at the playhead using the toolbar. Transport > Tempo map and Meter map list changes, go to their positions, edit or delete later events. The initial tempo/meter is required. Mid-measure meter changes close a short measure and start a new one.

Tempo and meter changes are written to the native project and MIDI. LOTRO ABC has restrictions; see chapter 15 before exporting.

### Time ranges, loop and click

Shift+drag the arrangement ruler selects a snapped time range without moving the playhead. Transport > Set time range also accepts exact ticks; Clear time range removes it. Edit > Select notes in time range selects intersecting notes. Clips > Erase selected track time range deletes only the intersection, preserving crossing tails.

Use Transport > Toggle clip loop to practice a clip. Enable Metronome during playback and set Count-in (0-2 bars) if desired. Recording has its own count-in setting; click sounds are not exported.

## 07 | Compose and reuse musical ideas

### Chords and scales

Compose > Insert chord at cursor offers major, minor, diminished, augmented, suspended, seventh and power chord choices, with root, duration, inversions and arpeggio patterns. The root list reflects the assigned LOTRO instrument's playable range.

Compose > Insert chord progression supports editable diatonic degrees (1-7), major or natural minor, triads/sevenths, close voice leading and block/arpeggiated patterns of 1, 1/2 or 1/4 measure. It inserts one undoable clip at the next matching grid boundary.

Use Compose > Scale guide to highlight helpful pitches without changing notes. Fit pitches to scale actually rewrites chosen notes to nearby scale pitches.

### Phrases and patterns

Save clip as phrase captures the full clip including silence; Save selected notes as phrase captures selected notes from one track, trimmed to their range. Choose the project, personal library or both. Open Compose > Phrase library to search, filter, preview, insert, repeat, transpose, rename, duplicate, copy between libraries, exchange .mphrase files or remove entries.

Project phrases travel inside .cmpsr. Personal phrases persist in ~/.maestro-studio/phrases and can be backed up independently; personal-library edits are not part of project undo.

### Musical transforms

Use the selection, or active clip when no notes are selected. Scale velocities changes written velocity. Velocity ramp applies an absolute or percentage ramp by onset time. Gate note lengths adjusts durations without changing attacks. Swing grid attacks moves exact offbeat subdivisions without compounding already off-grid notes.

Humanize notes preserves simultaneous attacks by default. Independent-note timing is optional. For LOTRO, timing variation of zero is safest when adding velocity variation; check short-note and rapid-attack diagnostics after any rhythmic edit.

## 08 | Tracks, instruments and routing

### Choose the right instrument

Add a track through Tracks > Add LOTRO instrument or the arrangement toolbar; use the GM-drum option for standard percussion. Name, color, mute, solo and arm are linked between the arrangement and console. The LOTRO instrument selects the game patch/range; the GM program is independent for ordinary MIDI export. Imported unmatched GM programs receive a suggested LOTRO assignment.

The mixer and arrangement share track ordinals, not raw MIDI channels. Composer supports up to 64 independent tracks across logical MIDI ports. Each port provides 15 melodic channels plus one percussion channel; more ports use additional synthesizers. MIDI exports include port metadata, which some players ignore.

### Manage tracks

Right-click a track header for rename, duplicate, transpose, color, reordering and other track actions. Drag its number to reorder lanes and mixer strips together. Use the +/- beside track numbers to fold/expand rows. Hover or use the pinned header to distinguish tracks. Duplicate tracks have independent notes.

The Stats panel reports the song duration, counts, active track pitch and velocity ranges and diagnostic count. The optional track meter shows distinct written simultaneous pitches, not audible sample tails.

### Percussion mapping

Tracks > Percussion mapping lists used pitches in a Basic Drum track and lets you map them to playable LOTRO drum names. Apply rewrites notes as an undoable project edit. Load, save or delete named presets; only matching source pitches are substituted. GM drum pitches change in MIDI export too, so retain a project copy before remapping.

> A 64-track project is not a promise of 64 audible game voices. LOTRO timing and voice limits are separate from Composer's track count.

## 09 | Mix with confidence

### LEVEL versus REL

<!-- diagram: faders -->

- **LEVEL (gray):** conventional CC7 track level or master gain. Changes playback and export loudness without rewriting notes. Pan uses CC10. Drag the pan knob vertically; double-click to center (64).
- **REL (green):** scales actual written note velocities in proportion to the chosen peak, preserving timing, pitch and CC7. The same immutable baseline is used throughout a gesture; one gesture is one undo step. Empty tracks have nothing to scale. Master REL includes muted tracks.
- **Mute / Solo / Arm:** M excludes a track; S isolates selected solo tracks; R arms one track for recording. M/S change what plays and exports. Record arm does not alter notes by itself.

Use Tracks > Toggle selected track Level / REL or Toggle master Level / REL, or click the fader mode. Return to LEVEL to adjust gain without changing written velocities.

### Mixer buses

Tracks > Create mixer bus, Assign track to bus and Manage mixer buses make named group controls. Each track routes directly to master or through one logical bus; bus level, mute and solo combine with track/master settings in playback and exports. Buses are gain groups, not audio FX channels.

### Choose a meter mode

Transport > Audio output / meters offers Normal MIDI (velocity meters), PCM master stereo, or PCM per-track + master. MIDI meters display attacks/velocity, not audio dBFS. PCM measures post-level/pan stereo peak and RMS; isolated per-track PCM supports up to 16 tracks. Use normal MIDI or master PCM for larger songs. Edit > Options includes velocity peak-hold and sustained-attack display.

If normal playback stops but memory remains high, stop and use Transport > Release idle audio resources. Instruments reload when needed.

## 10 | Automation curves and recording

### Edit lanes by hand

The Automation toggle after the GM / LOTRO selectors shows or hides controller controls without changing existing data, write mode or surface layers. Choose a controller lane (e.g. Volume CC7, Pan CC10, Modulation CC1, Expression, pitch bend or channel pressure).

Automation is track-wide at **absolute song time**, not attached to a clip. In All parts, choose the editable target track in the controller selector; other curves are dim references. Click to add or change a snapped point, drag horizontally/vertically, and right-click a handle to remove it. Collisions are rejected. Choose Step, Linear or Smooth interpolation; the mixer baseline supplies the initial value until an explicit point/curve applies.

### Write with a control surface

Use Transport > MIDI surface layers to enable automation for specific connected devices. Stop and release faders before switching. Each automation-layer strip edits the chosen controller (CC7 if Velocity is selected), while pan/master keep their mixer assignments. The ordinary mixer remains in LEVEL/REL.

| Mode | Behavior during playback |
| --- | --- |
| Read | Follow the authored curve; no write pass. |
| Write | Overwrite the selected lane from playback start on active automation-layer faders. |
| Touch | Write after movement until release; inactivity substitutes for touch on non-touch faders. |
| Latch | Start writing after movement; hold the value until stop. |

Move a layer fader while stopped to add a point at the cursor. During playback disable clip loop for a write pass, then Stop, inspect the curve and return to Read. Each pass is undoable and preserves later points outside the pass. A gold indicator warns about active writing/layers even if the controls are hidden.

Extender automation motors are intentionally silent while Touch/Latch/Write playback or controller capture is active. Feedback resumes when stopped or in Read. Never force a motorized fader against resistance.

## 11 | Record from a MIDI keyboard

### Connect and make a take

1. Plug in and power on the musical keyboard. Use Transport > Connect MIDI keyboard and select the actual input port. Connect control surfaces separately; do not route a mixer as a piano.
2. Select one track, choose its LOTRO/GM sound, and arm it (R). Verify a single track is armed.
3. Position the playhead with the ruler; set Transport > Recording settings. Choose Overdub by default, optionally count in, and confirm no unintended punch range.
4. Press Record in the transport, play a short phrase including a held note, then Stop. Composer creates a new editable clip and closes held notes. Recorded onsets and durations are not quantized automatically.
5. Play the result and check timing, pitches and velocity. Use Edit > Quantize selection / clip only if wanted. Undo removes the take.

### Recording settings

- **Overdub:** retains existing notes. **Replace:** removes previous notes only within the actual recorded interval on the armed track, retaining tails outside it.
- **Punch:** select a ruler range, then Toggle punch recording. The take accepts onsets within the range; held notes end at punch-out. Count-in and latency compensation are separately configurable.
- **Latency compensation:** positive values place incoming notes earlier; use a short measured recording to calibrate rather than guessing. Playback count-in is separate from the recording count-in.
- **Record MIDI automation:** optionally capture supported controllers and learned surface movements on the armed track. Live CC64 sustain becomes extended written note durations; imported CC64 automation remains an editable controller stream.

Recording targets one armed track; the non-punch take runs at least 16 initial-meter bars or to the song end, whichever is later. Loop is disabled during recording. For missing input, use MIDI monitor and Restore saved MIDI connections; verify the actual input device.

## 12 | Connect MIDI control surfaces

### Configure safely

1. Open Transport > MIDI control surfaces. Connect each actual input, and explicitly pair its own physical output for feedback. Start with feedback disabled if uncertain.
2. Open Transport > MIDI surface profiles. Select the hardware mode, not just the product name. Supported presets: X-Touch Compact (MC), X-Touch Extender (MC), nanoKONTROL2 (DAW or factory channel-1 CC). Use Custom MIDI Learn for other modes.
3. Assign each eight-strip device a different bank position. Select unsigned pitch-bend input for ordinary systems, or signed ALSA wrap only when the device/driver actually sends that encoding.
4. Enable feedback only with a confirmed pairing. Extender labels, colors and velocity activity can be configured separately; they are not audio meters.
5. Verify one fader at a time, then the bank behavior. Stop playback and release every held fader before changing layer, mode or bank.

### Learn your own mappings

Transport > MIDI learn maps a stable port/channel/message to a target. Choose selected track, fixed track number, or Follow device bank with a strip 1-8. Learn fader/knob or button actions, transport, bar/marker navigation, Level/REL, automation layers, and automation Read/Write/Touch/Latch. Check for source collisions.

Profiles take precedence over most learned mappings unless custom override is enabled; explicitly learned automation layer/mode and Compact bank-button bindings take priority. Disabling a profile restores its learned mappings, not deletes them.

### Retain your setup

Transport > Export surface configuration writes a .cmpsurface backup of profiles and learned mappings. Import validates and replaces them after confirmation. Physical connections/output pairing are not imported. Restore saved MIDI connections retries exact endpoints; Composer never guesses changed device identities.

### Reassign or remove old device IDs

Stop playback and release faders. Open Transport > Manage saved surfaces. Select the missing or old ID and choose Reassign / reconnect. Explicitly select the current input of the same controller and its own feedback output (or None). Confirm to move the bank, profile, custom mappings and display options, including cross-surface layer commands. Existing destination settings are replaced only after an explicit warning; a failed connection leaves the saved setup intact.

Choose Forget saved surface only to permanently remove its profile, mappings (including commands targeting it), display options and remembered endpoints, freeing its bank. Export a backup first. Never guess a feedback output, especially with identical controllers.

## 13 | Hardware reference and safe automation

| Surface mode | Main assignments |
| --- | --- |
| X-Touch Compact / Extender (MC) | 8 faders = Level/REL or automation target; V-Pot = pan, push = center; Select = track; Rec/Solo/Mute = arm/solo/mute. Compact includes master, transport and bank/channel controls. |
| Compact right encoders | Notes 46/47: previous/next bank by default, or backwards/forwards beat or bar jog. Notes 48/49: channel steps. Layer A/B default to previous/next bank; verify on hardware. |
| Extender | Two display rows show compact track name and track number/level. R indicates REL, A automation. Colors/lights/velocity feedback depend on paired output and supported firmware. |
| nanoKONTROL2 DAW | Bend faders, relative pan, record/solo/mute, transport and bank commands. No motor feedback. |
| nanoKONTROL2 factory CC | CC0-7 faders; CC16-23 pan; CC32-39 solo; CC48-55 mute; CC64-71 arm; CC41/42/45 play/stop/record; CC43 home; CC58/59 bank. |

Shared banking moves by the configured group width (e.g. 16 for two adjacent eight-strip devices); channel steps move by one. Disconnected configured devices reserve positions until reassigned or forgotten. Empty strips clear feedback. Nonmotor absolute faders use pickup: reach/cross the current value after a bank/layer/track/mode switch before editing.

### Test a write pass

Select Modulation CC1, put just one surface in Automation via MIDI surface layers, and move a strip while stopped. A point should appear on its track. Change to Touch, play, move slowly then release, stop and return to Read. Inspect the curve and undo if unwanted. Repeat with Volume only on a test copy.

Under Transport > MIDI monitor, the Automation fader trace can show input and outgoing feedback. Extender automation fader position output should be absent throughout an active Touch/Latch/Write pass. Sustained gaps/resistance should be reported; do not force the hardware or change firmware as part of the test.

## 14 | Prepare a LOTRO composition

### Understand the diagnostics

Open the LOTRO sidebar tab or Compose > LOTRO diagnostics. Filter issues, double-click one or use Go to warning to seek and select relevant notes. Enable the total polyphony graph under Workspace, then use Peak to jump to the busiest part.

| Warning | Meaning / what to do |
| --- | --- |
| Range | The assigned instrument cannot play that pitch. Transpose, fit to range or choose another instrument. |
| Chord limit | More than six overlapping playable pitches in one part. Thin or redistribute the chord. |
| Audible voices | The estimated total exceeds the game limit of 64. Reduce dense overlapping parts and one-shot attacks. |
| Short note / rapid attack | Note duration or spacing is below about 60 ms, allowing only tick-rounding uncertainty. Lengthen or simplify the rhythm. |

The per-track meter counts distinct written pitches, but the total graph estimates voices including natural plucked sample tails, repeated attacks and sustained release. Muted/solo-excluded and zero-level notes are excluded. This is not a live audio voice counter or a guarantee of in-game results after export adaptation.

### Hear the actual instrument

With the verified generated LOTRO SF2, harps, lutes, theorbo and other one-shot instruments ring out to their sample ends; supported sustained winds/fiddles respect written lengths. Explicit Stop, seek, mute or solo can silence ring-out. Other custom SoundFonts and General MIDI can behave differently. Do not lengthen written notes solely to simulate an existing sample tail.

Review instrument choices, dynamics, percussion mapping, tempo/meter and the warning list. Listen to the exported arrangement in ABC Player and ultimately in the game.

## 15 | Export and preview

### Save first, export a copy

| Format | Use it for |
| --- | --- |
| .cmpsr | Editable Composer project; save before export. |
| MIDI (.mid) | Exchange with other music programs; preserves supported note, tempo, meter, controller and port events. |
| LOTRO ABC (.abc) | Game-oriented annotated parts; adapts timings/pitches/dynamics in a separate export copy. |
| WAV (.wav) | Offline 44.1 kHz, 16-bit stereo audio from the current synth, including audible mix/automation; choose tail length (0-60 s). |

Open Project > Export MIDI, Export LOTRO ABC or Render WAV. Review warnings, confirm only if acceptable and choose a new destination. Export honors mute/solo, mixer and instrument assignments; originals are protected.

### ABC timing modes

Project > ABC timing mode: Direct authored is the default and preserves positions as closely as possible; Single-stage organic and Multi-stage 2 organic apply retained Maestro optimizers to a temporary copy. Multi-stage 2 can help dense/irregular rhythms but results vary. Organic modes require a single logical MIDI port; use Direct for multi-port songs. In all modes, inspect warning dialogs for adaptations, omitted/merged notes, percussion and expressive data.

ABC currently requires a single time signature with denominator 4. If the song has several tempos, enable Project > Convert tempo map for ABC export to convert elapsed timing to constant initial BPM in the export copy; bar positions can change. Mixed meters are still unsupported. Dynamics are discrete; volume automation is approximated at attacks and only initial pan is retained. Expressive controllers may be omitted. MIDI/project data stay unchanged.

### Preview

Project > Preview in ABC Player prepares the same adapted snapshot and warning dialog, pauses Composer and opens the player. Project > Configure ABC Player accepts an executable or JAR path; empty uses the bundled player. Verify player/device output and test the ABC in LOTRO before relying on it.

## 16 | Import existing music and migrate

### MIDI or ABC

Project > Import MIDI / ABC opens a file with warnings. Choose New project to start with the imported content or Append tracks to retain the current tempo/meter. A suggested LOTRO instrument may not match the original musical intent. Check all parts and save a separate .cmpsr.

Type 0 and Type 1 PPQ MIDI are supported, with independent channel/track lanes rescaled to 960 PPQ, port and tempo/meter maps, supported CC, pitch bend and channel-pressure data. This is not a byte-for-byte MIDI editor: SMPTE timebase, sysex, unsupported controllers/metadata, parameter streams and some program changes are rejected or warned about. More than 64 imported tracks fails rather than dropping tracks. Overlapping same-pitch notes may be affected by MIDI note-off semantics.

### Maestro MSX migration

Project > Migrate Maestro MSX imports MIDI-backed projects through the original engine, retaining rendered part assignments, instrument choices and authored ABC edits in a reviewed ABC snapshot. It is **not** a lossless conversion of internal Maestro editor settings.

Keep the original MIDI alongside the MSX if its previous path is unavailable. For ABC-backed MSX, export the edited ABC from Maestro and import that. Review warnings and compare timing/range/dynamics. Keep the legacy editor available for unsupported workflows.

### Open from the desktop

Only .cmpsr is registered by native installers. Legacy .mstudio files still open in Project > Open Composer project. Save as .cmpsr to create a new file. Drop one supported file onto an editing canvas or pass one path to the app launcher; MIDI, ABC and MSX route through import and retain warnings. No MIDI/ABC/MSX system associations are changed by installation.

## 17 | Save, protect and recover projects

### Native saves and recent files

Use Project > Save (Ctrl+S) or Save as. The current COMPOSER/7 project format reads earlier .cmpsr / .mstudio projects; old releases may not read new files. Save a copy before upgrading. A star in the title means unsaved edits.

Normal Save captures consistent bytes and writes in the background, keeping later edits dirty. Composer refuses to switch or exit during a pending manual save; wait for completion. Imported sources are protected. Concurrent external modification or an unsupported atomic replacement filesystem causes an error rather than destroying the earlier file; reopen or Save as elsewhere. Keep independent backups regardless.

### Saving & recovery settings

Edit > Options > Saving & recovery: default autosave every 60 seconds, 5 retained previous versions, recovery offered at startup. Zero disables the corresponding automatic behavior. Autosave skips recording. Native project backup folders sit beside the project, e.g. Song.cmpsr.backups. Project > Recent projects remembers up to 12 successful opens/saves.

### Recover without overwriting

- Project > Recover autosave lists inactive session snapshots, with original path (when available) and a composition preview. Open a recovery as an unsaved copy, then Save as a new name. Active sessions are excluded. Discard an obsolete snapshot only when sure.
- Project > Restore project backup previews previous versions of the selected/current project. Restoring opens an unsaved copy; it does not overwrite the current file.
- A deliberate clean save, discard or exit clears this session's snapshot. Crash snapshots from other inactive sessions remain until explicitly discarded. Recovery files live under ~/.maestro-studio/recovery.

Back up .cmpsr files, adjacent .backups folders, personal phrases and your exported surface .cmpsurface file. Preferences are local, not embedded in a song. Do not delete or reset preferences to troubleshoot before retaining them.

## 18 | Shortcut reference

These are defaults; configured shortcuts take precedence. Open Edit > Options > Shortcuts to edit a binding. Capture a key combination or held keys + click/drag/wheel. Conflicts prompt before saving; some system-reserved or hardware key combinations may be unavailable.

| Shortcut | Command |
| --- | --- |
| Space | Play / pause |
| Ctrl+S | Save |
| Ctrl+Z / Ctrl+Y | Undo / redo |
| Ctrl+A | Select all notes in clip/editing scope |
| Ctrl+C / Ctrl+V | Copy/paste notes at playhead (current clip) |
| Ctrl+Shift+C / Ctrl+Shift+V | Copy/paste clip selection |
| Delete | Delete selected notes (or selected clip if no notes selected) |
| S | Split active clip at cursor |
| M | Add timeline marker |
| Ctrl+Home / Ctrl+End | Previous/current / next bar start |
| Ctrl+Left / Ctrl+Right | Back/forward five bars |
| Ctrl+Shift+Left / Ctrl+Shift+Right | Back/forward ten bars |
| F4+click (Draw off) | Place note |
| Ctrl+click / Shift+click | Toggle selection / clip range or cycle overlapping notes |
| Shift+drag | Roll marquee, clip-edge resize or ruler range (context) |
| Ctrl+drag / Alt+drag (clip) | Copy / slip clip |
| Ctrl+wheel / Shift+wheel | Zoom / horizontal scroll |

Keyboard and mouse gestures can share a combination in different contexts. Escape cancels capture. In the capture dialog, Space alone clears; type SPACE to bind that key as a command. On macOS these defaults are Ctrl-based; customize to suit your keyboard.

## 19 | Troubleshooting and help

| Symptom | What to check |
| --- | --- |
| No sound / missing SoundFont | Footer sound source; retry Transport > Set up LOTRO SoundFont or select General MIDI. Verify audio output and a simple unmuted test track. |
| Notes cut off in LOTRO | Check instrument range, six-note chords, estimated 64 voices and 60 ms warnings; preview exported ABC. |
| Large project slow / memory high | Use Normal MIDI or master PCM, avoid isolated PCM above 16 tracks, stop playback, then select Transport > Release idle audio resources. |
| MIDI device missing | Check OS device connection, restore saved MIDI connections or explicitly reconnect the correct port. |
| Fader jumps or wrong strip controls | Stop, release all faders, verify port pairing, hardware mode, bank position, encoding, pickup, layer and learned overrides. Do not force motors. |
| Save refused | Read error, retain original, reopen if externally changed or Save as on a suitable local filesystem. |
| Pane missing / layout awkward | Workspace > Restore all panes, then Reset workspace layout if needed. |
| Cannot open manual from Help | Open the PDF in your normal viewer; the bundled copy can also be downloaded from the repository. |

### Report a problem effectively

Include Help > About Composer version, operating system and architecture, selected audio mode, SoundFont status, device models/modes, exact steps, expected vs actual result, and any dialog text. Attach a small non-private test project, screenshot or relevant MIDI-monitor trace if you can. Avoid sharing personal projects or entire logs that might contain private file names.

### Credits and status

Composer is developed by Sinduriel of Sting using the retained Maestro/ABC Player engine, originally by Digero of Landroval, with further development by Aifel of Meriadoc and Elamond of Peregrin, and contributions from Asgloin of Meriadoc and Karloman. Original LOTRO sound recordings are credited to Standing Stone Games. Distribution must respect applicable licenses and SoundFont rights.

Public project and issue tracker (once released): https://github.com/avalkon/composer

