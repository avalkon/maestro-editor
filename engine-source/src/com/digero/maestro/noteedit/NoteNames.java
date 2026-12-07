package com.digero.maestro.noteedit;

/** Human-readable piano-roll note labels, also used in export diagnostics. */
public final class NoteNames {
    private static final String[] PITCH_NAMES =
        {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
    private NoteNames() {}

    public static String pitchName(int pitch) {
        if (pitch < 0 || pitch > 127) return "MIDI " + pitch;
        return PITCH_NAMES[pitch % 12] + (pitch / 12 - 1);
    }

    /** Use the same instrument-specific name the piano roll displays. */
    public static String displayName(NoteDocument document, NoteDocument.Layer layer, EditableNote note) {
        DrumLabels.Kit kit = DrumLabels.noteKit(document, layer, note);
        if (kit == DrumLabels.Kit.NONE) return pitchName(note.pitch());
        String drum = DrumLabels.name(kit, note.pitch(), layer.abcPitchShift);
        // Include MIDI pitch to distinguish kit aliases with the same sound name.
        return (drum != null ? drum : "Unmapped drum") + " (" + pitchName(note.pitch()) + ")";
    }
}
