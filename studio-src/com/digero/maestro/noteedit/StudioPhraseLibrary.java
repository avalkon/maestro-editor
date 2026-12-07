package com.digero.maestro.noteedit;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** One portable .mphrase file per personal entry; never edits a song or an
 * imported source. UUID filenames allow duplicates and arbitrary display names. */
final class StudioPhraseLibrary {
    record Entry(Path file,StudioPhrase phrase){}
    record Scan(List<Entry> entries,List<String> warnings){}
    final Path directory;
    StudioPhraseLibrary(Path directory){this.directory=directory.toAbsolutePath().normalize();}
    static StudioPhraseLibrary userLibrary(){return new StudioPhraseLibrary(Path.of(System.getProperty("user.home"),".maestro-studio","phrases"));}
    Scan scan()throws IOException{
        if(!Files.exists(directory))return new Scan(List.of(),List.of());
        var entries=new ArrayList<Entry>();var warnings=new ArrayList<String>();
        try(var paths=Files.list(directory)){
            for(var path:paths.filter(p->p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mphrase")&&Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).sorted().toList()){
                try{entries.add(new Entry(path,StudioIO.openPhrase(path)));}catch(IOException|RuntimeException ex){warnings.add(path.getFileName()+": "+ex.getMessage());}
            }
        }
        entries.sort(Comparator.comparing(e->e.phrase().name(),String.CASE_INSENSITIVE_ORDER));
        return new Scan(List.copyOf(entries),List.copyOf(warnings));
    }
    Entry add(StudioProject project,StudioPhrase phrase)throws IOException{
        Files.createDirectories(directory);
        Path path;do{path=directory.resolve(UUID.randomUUID()+".mphrase");}while(Files.exists(path));
        StudioIO.savePhrase(project,phrase,path);return new Entry(path,phrase);
    }
    private Path checked(Entry entry)throws IOException{
        Path path=entry.file().toAbsolutePath().normalize();
        if(!directory.equals(path.getParent())||!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mphrase")||!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("Personal phrase file no longer exists or is outside the library");
        return path;
    }
    Entry rename(StudioProject project,Entry entry,String name)throws IOException{
        Path path=checked(entry);var old=StudioIO.openPhrase(path);var next=new StudioPhrase(name,old.length(),old.notes());
        StudioIO.savePhrase(project,next,path);return new Entry(path,next);
    }
    void remove(Entry entry)throws IOException{Files.delete(checked(entry));}
    static boolean matches(StudioPhrase p,String query){
        String text=p.name().toLowerCase(Locale.ROOT);
        for(String word:query.toLowerCase(Locale.ROOT).strip().split("\\s+"))if(!text.contains(word))return false;
        return true;
    }
}
