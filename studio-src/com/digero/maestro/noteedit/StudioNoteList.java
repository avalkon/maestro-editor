package com.digero.maestro.noteedit;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** A normal mutable note list with a lazy, invalidated interval index. Queries
 * retain authored list order, including coincident notes, and never move or
 * quantize notes. Iterator/sublist mutations pass through the same methods. */
final class StudioNoteList extends AbstractList<EditableNote> implements RandomAccess {
    private final ArrayList<EditableNote> data=new ArrayList<>();
    private Index index;
    private int peak=-1;
    @Override public EditableNote get(int i){return data.get(i);}
    @Override public int size(){return data.size();}
    @Override public EditableNote set(int i,EditableNote n){var old=data.set(i,n);index=null;peak=-1;return old;}
    @Override public void add(int i,EditableNote n){data.add(i,n);changed();}
    @Override public boolean addAll(Collection<? extends EditableNote> c){return addAll(size(),c);}
    @Override public boolean addAll(int i,Collection<? extends EditableNote> c){boolean added=data.addAll(i,c);if(added)changed();return added;}
    @Override public EditableNote remove(int i){var old=data.remove(i);changed();return old;}
    @Override protected void removeRange(int from,int to){data.subList(from,to).clear();if(from!=to)changed();}
    @Override public boolean removeIf(Predicate<? super EditableNote> filter){boolean removed=data.removeIf(filter);if(removed)changed();return removed;}
    @Override public boolean removeAll(Collection<?> c){boolean removed=data.removeAll(c);if(removed)changed();return removed;}
    @Override public boolean retainAll(Collection<?> c){boolean removed=data.retainAll(c);if(removed)changed();return removed;}
    @Override public void replaceAll(UnaryOperator<EditableNote> f){index=null;peak=-1;try{data.replaceAll(f);}finally{index=null;peak=-1;}}
    @Override public void sort(Comparator<? super EditableNote> c){index=null;try{data.sort(c);}finally{index=null;modCount++;}}
    private void changed(){index=null;peak=-1;modCount++;}
    private Index index(){if(index==null)index=new Index(data);return index;}
    List<EditableNote> overlapping(long from,long to){return index().overlapping(from,to);}
    int lowPitch(){return index().low;}
    int highPitch(){return index().high;}
    int peakVelocity(){if(peak<0){peak=0;for(var note:data)peak=Math.max(peak,note.velocity());}return peak;}

    private record Entry(EditableNote note,int order){}
    // A balanced segment tree of maximum note ends prunes intervals that
    // cannot overlap the visible window, even with very long sustained notes.
    private static final class Index {
        final Entry[] byStart;
        final long[] maxEnd;
        final int low,high;
        Index(List<EditableNote> notes){
            byStart=new Entry[notes.size()];int lo=127,hi=0;
            for(int i=0;i<notes.size();i++){
                var n=notes.get(i);byStart[i]=new Entry(n,i);lo=Math.min(lo,n.pitch());hi=Math.max(hi,n.pitch());
            }
            low=notes.isEmpty()?48:lo;high=notes.isEmpty()?60:hi;
            Arrays.sort(byStart,Comparator.comparingLong(e->e.note.start()));
            maxEnd=new long[Math.max(1,4*byStart.length)];
            if(byStart.length>0)build(1,0,byStart.length);
        }
        private long build(int node,int a,int b){
            if(b-a==1)return maxEnd[node]=byStart[a].note.end();
            int mid=(a+b)>>>1;
            return maxEnd[node]=Math.max(build(node*2,a,mid),build(node*2+1,mid,b));
        }
        List<EditableNote> overlapping(long from,long to){
            if(to<=from||byStart.length==0)return List.of();
            var found=new ArrayList<Entry>();collect(1,0,byStart.length,from,to,found);
            found.sort(Comparator.comparingInt(Entry::order));
            var result=new ArrayList<EditableNote>(found.size());
            for(var e:found)result.add(e.note);
            return result;
        }
        private void collect(int node,int a,int b,long from,long to,List<Entry> found){
            if(maxEnd[node]<=from||byStart[a].note.start()>=to)return;
            if(b-a==1){found.add(byStart[a]);return;}
            int mid=(a+b)>>>1;
            collect(node*2,a,mid,from,to,found);collect(node*2+1,mid,b,from,to,found);
        }
    }
}
