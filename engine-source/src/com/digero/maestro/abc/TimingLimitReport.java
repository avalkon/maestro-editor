package com.digero.maestro.abc;

import com.digero.maestro.noteedit.AbcDocumentIO;
import com.digero.maestro.noteedit.EditableNote;
import com.digero.maestro.noteedit.NoteDocument;
import com.digero.maestro.noteedit.NoteNames;
import java.util.*;

/** A pre-export diagnostic for note attacks/durations too fast for LOTRO ABC.
 * It inspects the original editable notes, not the already-adjusted ABC text.
 * A short rest/release alone is not a violation: the writer can borrow time
 * from the preceding sustain without moving a subsequent attack. */
public final class TimingLimitReport {
    private TimingLimitReport() {}
    public static final long MIN_MICROS = 60_000;

    /** One precise note or pair of note attacks affected by LOTRO's minimum. */
    public record Detail(String description) {}

    /** One-based bar of an affected authored Song Part. */
    public record Issue(int partNumber, String partTitle, int bar, int shortNotes,
                        int rapidAttacks, int shortestMillis, List<Detail> details) {
        public Issue {
            details = List.copyOf(details);
        }
        public String label() {
            StringBuilder out = new StringBuilder("Part ").append(partNumber);
            if (partTitle != null && !partTitle.isBlank()) out.append(" — ").append(partTitle);
            out.append(", bar ").append(bar).append(": ");
            if (shortNotes > 0) out.append(shortNotes).append(" note(s) shorter than 60 ms");
            if (rapidAttacks > 0) {
                if (shortNotes > 0) out.append("; ");
                out.append(rapidAttacks).append(" onset interval(s) under 60 ms");
            }
            out.append(" (minimum ").append(shortestMillis).append(" ms)");
            for (Detail detail : details) out.append("\n       - ").append(detail.description());
            return out.toString();
        }
    }

    private static final class Counts {
        int shortNotes, rapidAttacks, shortestMillis = Integer.MAX_VALUE;
        final List<Detail> details = new ArrayList<>();
        void addDuration(boolean note, int millis, String description) {
            if (note) shortNotes++; else rapidAttacks++;
            shortestMillis = Math.min(shortestMillis, millis);
            details.add(new Detail(description));
        }
    }

    private static long micros(long ticks, int bpm) {
        return Math.round(ticks * 60_000_000.0 / (AbcDocumentIO.PPQ * bpm));
    }

    /** Quarter-note beat number inside the measure (1-based); this does not
     * assume that the time signature denominator is a quarter note. */
    private static String position(long tick, long barTicks) {
        long barNumber = tick / barTicks + 1;
        double quarterBeat = 1.0 + (tick % barTicks) / (double)AbcDocumentIO.PPQ;
        return "bar " + barNumber + ", quarter-beat " + String.format(Locale.ROOT, "%.3f", quarterBeat);
    }

    private static String names(NoteDocument doc, NoteDocument.Layer part, List<EditableNote> notes) {
        TreeSet<String> names = new TreeSet<>();
        for (EditableNote note : notes) names.add(NoteNames.displayName(doc, part, note));
        return String.join(" + ", names);
    }

    public static List<Issue> find(NoteDocument document) {
        List<Issue> result = new ArrayList<>();
        for (int layerIndex = 0; layerIndex < document.layers.size(); layerIndex++) {
            NoteDocument.Layer part = document.layers.get(layerIndex);
            // Imported baselines that are not replaced/edited use the legacy
            // exporter; do not warn about them based on this editor snapshot.
            if (!part.isEdited()) continue;
            int tempo = part.abcTempo();
            long bar = document.measureTicks(layerIndex);
            if (tempo <= 0 || bar <= 0) continue;
            Map<Integer, Counts> problems = new TreeMap<>();
            NavigableMap<Long, List<EditableNote>> onsets = new TreeMap<>();
            for (EditableNote note : part.notes) {
                if (!AbcDocumentIO.isPlayableForExport(part, note)) continue;
                onsets.computeIfAbsent(note.start(), ignored -> new ArrayList<>()).add(note);
                long micro = micros(note.end() - note.start(), tempo);
                if (micro < MIN_MICROS) {
                    int b = (int)Math.min(Integer.MAX_VALUE - 1, note.start() / bar + 1);
                    int ms = (int)(micro / 1000);
                    String text = "Short: " + NoteNames.displayName(document, part, note)
                        + " at " + position(note.start(), bar) + " (" + ms + " ms)";
                    problems.computeIfAbsent(b, ignored -> new Counts()).addDuration(true, ms, text);
                }
            }
            Map.Entry<Long, List<EditableNote>> previous = null;
            for (var onset : onsets.entrySet()) {
                if (previous != null) {
                    long micro = micros(onset.getKey() - previous.getKey(), tempo);
                    if (micro < MIN_MICROS) {
                        int b = (int)Math.min(Integer.MAX_VALUE - 1, previous.getKey() / bar + 1);
                        int ms = (int)(micro / 1000);
                        String text = "Rapid: " + names(document, part, previous.getValue())
                            + " at " + position(previous.getKey(), bar)
                            + " -> " + names(document, part, onset.getValue())
                            + " at " + position(onset.getKey(), bar) + " (" + ms + " ms apart)";
                        problems.computeIfAbsent(b, ignored -> new Counts()).addDuration(false, ms, text);
                    }
                }
                previous = onset;
            }
            for (var item : problems.entrySet()) {
                Counts counts = item.getValue();
                result.add(new Issue(part.partNumber > 0 ? part.partNumber : layerIndex + 1,
                    part.name, item.getKey(), counts.shortNotes, counts.rapidAttacks,
                    counts.shortestMillis, counts.details));
            }
        }
        result.sort(Comparator.comparingInt(Issue::partNumber).thenComparingInt(Issue::bar));
        return List.copyOf(result);
    }
}
