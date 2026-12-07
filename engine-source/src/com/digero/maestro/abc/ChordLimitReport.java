package com.digero.maestro.abc;

import com.digero.maestro.noteedit.AbcDocumentIO;
import com.digero.maestro.noteedit.EditableNote;
import com.digero.maestro.noteedit.NoteDocument;
import java.io.IOException;
import java.util.*;

/** Export-time LOTRO six-simultaneous-note diagnostics. Does not alter notes. */
public final class ChordLimitReport {
    private ChordLimitReport() {}
    public static final int LIMIT = 6;

    /** A bar is 1-based and refers to the exported ABC part. */
    public record Issue(int partNumber, String partTitle, int bar, int notes, boolean pruned) {
        public Issue {
            if (partNumber < 1 || bar < 1 || notes <= LIMIT) throw new IllegalArgumentException();
            partTitle = partTitle == null ? "" : partTitle.strip();
        }
        public String label() {
            return "Part " + partNumber + (partTitle.isEmpty() ? "" : " — " + partTitle) +
                   ", bar " + bar + ": " + notes + " simultaneous notes" +
                   (pruned ? " (legacy conversion trims notes)" : " (authored chord)");
        }
    }

    /** Collapses multiple time intervals within the same bar to their highest note count. */
    public static List<Issue> combine(Collection<Issue> issues) {
        record Key(int part, int bar) {}
        Map<Key, Issue> chosen = new LinkedHashMap<>();
        for (Issue issue : issues) {
            Key key = new Key(issue.partNumber(), issue.bar());
            Issue old = chosen.get(key);
            if (old == null || issue.notes() > old.notes() ||
                    (issue.notes() == old.notes() && issue.pruned() && !old.pruned()))
                chosen.put(key, issue);
        }
        return chosen.values().stream()
            .sorted(Comparator.comparingInt(Issue::partNumber).thenComparingInt(Issue::bar))
            .toList();
    }

    /** Check actual simultaneously sounding pitches (not just notes beginning together).
     *  Note ends are exclusive. A held seven-note chord is reported once per bar it spans. */
    public static List<Issue> find(NoteDocument document) {
        List<Issue> issues = new ArrayList<>();
        for (int layerIndex=0; layerIndex<document.layers.size(); layerIndex++) {
            NoteDocument.Layer layer = document.layers.get(layerIndex);
            long measure = document.measureTicks(layerIndex);
            if (measure <= 0) continue;
            // Track the number of active notes for each pitch to avoid counting
            // duplicate unison attacks as separate sounding voices in LOTRO.
            TreeMap<Long,List<int[]>> changes = new TreeMap<>();
            for (EditableNote note : layer.notes) {
                if (!AbcDocumentIO.isPlayableForExport(layer, note)) continue;
                changes.computeIfAbsent(note.start(), k->new ArrayList<>()).add(new int[]{note.pitch(),1});
                changes.computeIfAbsent(note.end(), k->new ArrayList<>()).add(new int[]{note.pitch(),-1});
            }
            if (changes.isEmpty()) continue;
            Map<Integer,Integer> active = new HashMap<>();
            Map<Integer,Integer> maxByBar = new TreeMap<>();
            for (var entry : changes.entrySet()) {
                long tick = entry.getKey();
                // End events first at a shared tick; another note starting there
                // does not overlap the one that just ended.
                for (int[] change : entry.getValue()) if (change[1] < 0)
                    active.computeIfPresent(change[0], (p,count)->count == 1 ? null : count-1);
                for (int[] change : entry.getValue()) if (change[1] > 0)
                    active.merge(change[0],1,Integer::sum);
                Long next = changes.higherKey(tick);
                if (next == null || next <= tick || active.size() <= LIMIT) continue;
                long firstBar=tick / measure, lastBar=(next - 1) / measure;
                for (long bar=firstBar; bar<=lastBar && bar<Integer.MAX_VALUE; bar++)
                    maxByBar.merge((int)bar+1,active.size(),Math::max);
            }
            for (var entry : maxByBar.entrySet())
                issues.add(new Issue(layer.partNumber > 0 ? layer.partNumber : layerIndex+1,
                    layer.name,entry.getKey(),entry.getValue(),false));
        }
        return combine(issues);
    }

    /** Allows the legacy converter and authored piano roll to share the same warning dialog. */
    public static List<Issue> findInAbc(String abc) throws IOException {
        return find(AbcDocumentIO.readText(abc));
    }
}
