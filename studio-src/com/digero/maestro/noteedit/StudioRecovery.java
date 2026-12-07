package com.digero.maestro.noteedit;

import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Recovery snapshots are separate from project files and isolated per Studio instance.
 * A sidecar records the original filename; a held lock excludes active sessions. */
public final class StudioRecovery {
    private final Path directory,path;
    private FileChannel lockChannel;private FileLock lock;
    private byte[] lastDigest;private String lastOrigin;
    public StudioRecovery(Path directory){this.directory=directory.toAbsolutePath().normalize();path=this.directory.resolve("Recovery-"+UUID.randomUUID()+".cmpsr");}
    public static StudioRecovery userRecovery(){return new StudioRecovery(Path.of(System.getProperty("user.home"),".maestro-studio","recovery"));}
    public Path path(){return path;}
    static Path lockPath(Path path){return path.resolveSibling(path.getFileName()+".lock");}
    static Path originPath(Path path){return path.resolveSibling(path.getFileName()+".origin");}
    public void save(StudioProject p)throws IOException{save(StudioProjectStore.Snapshot.capture(p),null);}
    synchronized void save(StudioProjectStore.Snapshot snapshot,Path original)throws IOException{
        Files.createDirectories(directory);
        if(lock==null||!lock.isValid()){
            lockChannel=FileChannel.open(lockPath(path),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
            try{lock=lockChannel.tryLock();if(lock==null)throw new IOException("Recovery snapshot is in use");}
            catch(IOException|RuntimeException ex){lockChannel.close();lockChannel=null;throw ex;}
        }
        String origin=original==null?"":original.toAbsolutePath().normalize().toString();
        byte[] digest;
        try{digest=MessageDigest.getInstance("SHA-256").digest(snapshot.bytes);}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        StudioIO.protect(snapshot.sources,path);StudioIO.protect(snapshot.sources,originPath(path));
        if(!origin.equals(lastOrigin)||!Files.isRegularFile(originPath(path)))StudioIO.atomic(originPath(path),origin.getBytes(StandardCharsets.UTF_8));
        if(!Arrays.equals(digest,lastDigest)||!Files.isRegularFile(path))StudioIO.atomic(path,snapshot.bytes);
        lastDigest=digest;lastOrigin=origin;
    }
    public synchronized void clear()throws IOException{
        try{Files.deleteIfExists(path);Files.deleteIfExists(originPath(path));}
        finally{lastDigest=null;lastOrigin=null;release();Files.deleteIfExists(lockPath(path));}
    }
    synchronized void release()throws IOException{
        try{if(lock!=null)lock.release();}finally{lock=null;if(lockChannel!=null)lockChannel.close();lockChannel=null;}
    }
    public List<Path> candidates()throws IOException{
        if(!Files.isDirectory(directory))return List.of();
        try(var paths=Files.list(directory)){
            return paths.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&isSnapshot(p))
                .sorted(Comparator.comparingLong(StudioRecovery::modified).reversed()).toList();
        }
    }
    List<Path> recoverable()throws IOException{return candidates().stream().filter(p->!p.equals(path)&&!active(p)).toList();}
    private static boolean isSnapshot(Path p){
        String name=p.getFileName().toString();return name.startsWith("Recovery-")&&(name.endsWith(".cmpsr")||name.endsWith(".mstudio"));
    }
    static boolean active(Path p){
        Path file=lockPath(p);if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return false;
        try(var channel=FileChannel.open(file,StandardOpenOption.WRITE)){
            try(var held=channel.tryLock()){return held==null;}
        }catch(OverlappingFileLockException|IOException|SecurityException e){return true;}
    }
    static String origin(Path p){
        try{Path file=originPath(p);return Files.size(file)<=32768?Files.readString(file,StandardCharsets.UTF_8):"";}catch(IOException e){return "";}
    }
    void removeCandidate(Path candidate)throws IOException{
        Path p=candidate.toAbsolutePath().normalize();
        if(!directory.equals(p.getParent())||!isSnapshot(p)||p.equals(path)||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||active(p))
            throw new IOException("Snapshot is not an inactive recovery file");
        Files.deleteIfExists(p);Files.deleteIfExists(originPath(p));Files.deleteIfExists(lockPath(p));
    }
    static long modified(Path p){try{return Files.getLastModifiedTime(p).toMillis();}catch(IOException e){return 0;}}
}
