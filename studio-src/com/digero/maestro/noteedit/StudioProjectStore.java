package com.digero.maestro.noteedit;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.*;

/** Immutable save snapshots and durable, guarded project-file replacement.
 * Only the Swing thread captures the mutable project; workers operate on bytes. */
final class StudioProjectStore {
    static final long MAX_FILE_BYTES=128L*1024*1024;
    private StudioProjectStore(){}

    static final class Snapshot {
        final byte[] bytes;
        final List<String> sources;
        private Snapshot(byte[] bytes,List<String> sources){this.bytes=bytes;this.sources=List.copyOf(sources);}
        static Snapshot capture(StudioProject p)throws IOException{
            byte[] bytes=StudioIO.bytes(p);
            if(bytes.length>MAX_FILE_BYTES)throw new IOException("Project exceeds the supported 128 MiB file size");
            return new Snapshot(bytes,p.sourcePaths);
        }
        boolean matches(StudioProject p)throws IOException{return Arrays.equals(bytes,StudioIO.bytes(p));}
    }
    /** Detect the usual external modifications and replacements, including
     * another Composer instance saving a newer version. */
    record Stamp(boolean exists,long size,FileTime modified,Object key){
        static Stamp read(Path path)throws IOException{
            try{
                var a=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                if(!a.isRegularFile())throw new IOException("Choose a regular project file, not a link or directory: "+path);
                return new Stamp(true,a.size(),a.lastModifiedTime(),a.fileKey());
            }catch(NoSuchFileException e){return new Stamp(false,0,null,null);}
        }
        void verify(Path path)throws IOException{
            if(!equals(read(path)))throw new IOException("Project file changed outside Composer. Reopen it or use Save As: "+path);
        }
    }
    record Loaded(Path path,StudioProject project,Stamp stamp){}
    record Result(Path path,Stamp stamp,Path backup,String warning){}
    interface Checked {void run()throws IOException;}
    static Path canonical(Path path)throws IOException{
        // Resolve parent aliases, but do not silently replace a symbolic link.
        Path p=path.toAbsolutePath().normalize();
        Path parent=p.getParent();if(parent==null)throw new IOException("Choose a file, not a filesystem root");
        return parent.toRealPath().resolve(p.getFileName());
    }
    static Loaded open(Path path)throws IOException{
        Path target=canonical(path);Stamp stamp=Stamp.read(target);
        StudioProject p=StudioIO.open(target);stamp.verify(target);
        return new Loaded(target,p,stamp);
    }
    static Result save(Snapshot image,Path path,Stamp expected,int retention)throws IOException{
        return save(image,path,expected,retention,()->{});
    }
    /** Hook used by regression tests to simulate an interruption or external
     * edit immediately before committing the staged file. */
    static Result save(Snapshot image,Path path,Stamp expected,int retention,Checked beforeCommit)throws IOException{
        if(retention<0||retention>20)throw new IllegalArgumentException("Invalid backup retention");
        Path target=canonical(path);
        StudioIO.protect(image.sources,target);expected.verify(target);
        Path backup=null;
        if(expected.exists&&retention>0){
            Path dir=backupDirectory(target);
            if(Files.exists(dir,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Backup location is not a regular directory: "+dir);
            Files.createDirectories(dir);
            long time=Instant.now().toEpochMilli();var older=backups(target);
            if(!older.isEmpty())time=Math.max(time,backupTime(older.getFirst())+1);
            backup=dir.resolve("Backup-"+time+"-"+UUID.randomUUID()+".cmpsr");
            StudioIO.protect(image.sources,backup);
            Path temp=Files.createTempFile(dir,".composer-",".tmp");
            try{
                Files.copy(target,temp,StandardCopyOption.REPLACE_EXISTING);
                force(temp);expected.verify(target);move(temp,backup,false);
            }finally{Files.deleteIfExists(temp);}
        }
        writeAtomic(target,image.bytes,()->{
            beforeCommit.run();StudioIO.protect(image.sources,target);expected.verify(target);
        });
        String warning="";
        if(retention>0)try{prune(target,retention,image.sources);}catch(IOException ex){warning="Saved, but could not rotate backups: "+ex.getMessage();}
        return new Result(target,Stamp.read(target),backup,warning);
    }
    static Path backupDirectory(Path project){return project.resolveSibling(project.getFileName()+".backups");}
    static List<Path> backups(Path project)throws IOException{
        Path dir=backupDirectory(project);
        if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))return List.of();
        try(var files=Files.list(dir)){
            return files.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&p.getFileName().toString().matches("Backup-[0-9]+-[0-9a-f-]{36}\\.cmpsr"))
                .sorted(Comparator.comparingLong(StudioProjectStore::backupTime).reversed().thenComparing(Path::toString)).toList();
        }
    }
    private static long backupTime(Path p){try{return Long.parseLong(p.getFileName().toString().split("-")[1]);}catch(Exception e){return 0;}}
    private static void prune(Path project,int retention,List<String> sources)throws IOException{
        var files=backups(project);
        for(int i=retention;i<files.size();i++){StudioIO.protect(sources,files.get(i));Files.deleteIfExists(files.get(i));}
    }
    static void writeAtomic(Path target,byte[] bytes,Checked beforeCommit)throws IOException{
        Path path=target.toAbsolutePath();Path parent=path.getParent();
        Path temp=Files.createTempFile(parent,".composer-",".tmp");
        try{
            Files.write(temp,bytes);force(temp);beforeCommit.run();
            move(temp,path,Files.exists(path,LinkOption.NOFOLLOW_LINKS));
        }finally{Files.deleteIfExists(temp);}
    }
    private static void force(Path path)throws IOException{
        try(var channel=FileChannel.open(path,StandardOpenOption.WRITE)){channel.force(true);}
    }
    private static void move(Path temp,Path target,boolean replace)throws IOException{
        try{
            if(replace)Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            else Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE);
        }catch(AtomicMoveNotSupportedException ex){
            // Never risk a destructive non-atomic replacement. A new file
            // can use a non-replacing move; a failed write leaves prior data.
            if(replace)throw new IOException("This filesystem cannot safely replace the existing file atomically. Choose Save As on a supported filesystem.",ex);
            Files.move(temp,target);
        }
        // Best effort directory flush (available on typical Unix filesystems,
        // unsupported on some platforms/providers including Windows).
        try(var dir=FileChannel.open(target.getParent(),StandardOpenOption.READ)){dir.force(true);}catch(IOException|UnsupportedOperationException|SecurityException ignored){}
    }
}
