package com.digero.maestro.noteedit;

import java.io.*;
import java.net.*;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Installs the pinned LOTRO bank once, independently of the desktop package.
 * All I/O is called off the Swing event thread; never requests private credentials. */
final class StudioSoundfontInstaller {
    static final String RESOURCE="/soundfonts/lotro-distribution.properties";
    private static final int CONNECT_TIMEOUT=15_000, READ_TIMEOUT=15_000, BUFFER=128*1024;
    private static final int MAX_REDIRECTS=5;
    record Distribution(long size,String sha256,URI url,URI developmentPage){
        Distribution{
            if(size<=12||size>0xffff_ffffL+8||sha256==null||!sha256.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid SoundFont distribution size or SHA-256.");
            if(url!=null&&developmentPage!=null)throw new IllegalArgumentException("Remove the private development page from public download configurations.");
            if(url!=null)configuredUrl(url);
            if(developmentPage!=null)configuredUrl(developmentPage);
        }
    }
    static Distribution distribution()throws IOException{
        try(var stream=StudioSoundfontInstaller.class.getResourceAsStream(RESOURCE)){
            if(stream==null)throw new IOException("SoundFont download metadata is missing.");
            Properties p=new Properties();p.load(stream);
            try{return new Distribution(Long.parseLong(p.getProperty("size","").strip()),p.getProperty("sha256","").strip(),
                optionalUri(p.getProperty("url","")),optionalUri(p.getProperty("developmentPage","")));}
            catch(IllegalArgumentException e){throw new IOException("Invalid SoundFont download configuration.",e);}
        }
    }
    private static URI optionalUri(String text){return text.isBlank()?null:URI.create(text.strip());}
    private static void https(URI uri){
        if(uri==null||!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getFragment()!=null)
            throw new IllegalArgumentException("SoundFont download must use an HTTPS URL without embedded credentials.");
    }
    private static void configuredUrl(URI uri){
        https(uri);
        if(uri.getRawQuery()!=null)throw new IllegalArgumentException("Use a stable HTTPS URL without query parameters or temporary tokens.");
    }
    static final class Cancelled extends IOException{Cancelled(){super("SoundFont setup cancelled.");}}
    @FunctionalInterface interface ConnectionFactory{HttpURLConnection open(URI uri)throws IOException;}
    @FunctionalInterface private interface Source{InputStream open()throws IOException;}
    private static void checkCancelled(BooleanSupplier cancelled)throws Cancelled{
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Cancelled();
    }
    private static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static Path download(Distribution bank,Path target,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        return download(bank,target,cancelled,progress,uri->(HttpURLConnection)uri.toURL().openConnection());
    }
    // Factory seam allows offline tests to exercise the real response/redirect/streaming logic.
    static Path download(Distribution bank,Path target,BooleanSupplier cancelled,LongConsumer progress,ConnectionFactory factory)throws IOException{
        if(bank.url()==null)throw new IOException("The public SoundFont download has not been configured for this build.");
        return install(bank,target,cancelled,progress,()->openDownload(bank,cancelled,factory));
    }
    static Path importFile(Distribution bank,Path source,Path target,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        return install(bank,target,cancelled,progress,()->{
            if(!Files.isRegularFile(source)||Files.size(source)!=bank.size())
                throw new IOException("This is not the complete official LOTRO SoundFont (expected "+bank.size()+" bytes). Use the custom SoundFont option for a different bank.");
            return Files.newInputStream(source);
        });
    }
    private static InputStream openDownload(Distribution bank,BooleanSupplier cancelled,ConnectionFactory factory)throws IOException{
        URI uri=bank.url();
        for(int redirect=0;redirect<=MAX_REDIRECTS;redirect++){
            checkCancelled(cancelled);
            try{https(uri);}catch(IllegalArgumentException e){throw new IOException("Unsafe SoundFont download redirect.",e);}
            HttpURLConnection connection=factory.open(uri);
            boolean keep=false;
            try{
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(CONNECT_TIMEOUT);connection.setReadTimeout(READ_TIMEOUT);
                connection.setRequestMethod("GET");connection.setRequestProperty("Accept","application/octet-stream");
                connection.setRequestProperty("Accept-Encoding","identity");connection.setRequestProperty("User-Agent","Composer-SoundFont");
                int code=connection.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308){
                    String location=connection.getHeaderField("Location");
                    if(location==null||redirect==MAX_REDIRECTS)throw new IOException("Too many or incomplete SoundFont download redirects.");
                    try{uri=uri.resolve(location);}catch(IllegalArgumentException e){throw new IOException("Invalid SoundFont download redirect.");}
                    continue;
                }
                if(code!=200)throw new IOException("SoundFont download failed (HTTP "+code+"). Check the public URL or install an existing file.");
                long length=connection.getContentLengthLong();
                if(length>=0&&length!=bank.size())throw new IOException("SoundFont download size differs from the expected file.");
                String encoding=connection.getContentEncoding();
                if(encoding!=null&&!encoding.equalsIgnoreCase("identity"))throw new IOException("Unexpected SoundFont download encoding.");
                var stream=connection.getInputStream();keep=true;
                return new FilterInputStream(stream){
                    @Override public void close()throws IOException{try{super.close();}finally{connection.disconnect();}}
                };
            }finally{if(!keep)connection.disconnect();}
        }
        throw new IOException("Too many SoundFont download redirects.");
    }
    private static Path install(Distribution bank,Path target,BooleanSupplier cancelled,LongConsumer progress,Source source)throws IOException{
        target=target.toAbsolutePath().normalize();Path dir=target.getParent();
        if(dir==null)throw new IOException("Missing SoundFont installation directory.");
        checkCancelled(cancelled);
        Files.createDirectories(dir);
        Path lock=dir.resolve(".lotro-install.lock");
        try(var channel=FileChannel.open(lock,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
            try(var held=channel.tryLock()){
                if(held==null)throw new IOException("Another Composer instance is installing the SoundFont. Try again later.");
                // Preserve a valid user bank, including a different custom variant.
                if(StudioDesktop.isSoundfontFile(target.toFile()))return target;
                checkCancelled(cancelled);
                Path temp=Files.createTempFile(dir,".lotro-sf2-",".part");
                try{
                    MessageDigest hash=digest();long total=0;
                    try(var in=source.open();var out=Files.newOutputStream(temp,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING)){
                        byte[] bytes=new byte[BUFFER];int n;
                        while((n=in.read(bytes))!=-1){
                            checkCancelled(cancelled);
                            if(n==0)continue;
                            total+=n;
                            if(total>bank.size())throw new IOException("SoundFont download exceeds the expected size.");
                            hash.update(bytes,0,n);out.write(bytes,0,n);progress.accept(total);
                        }
                    }
                    checkCancelled(cancelled);
                    if(total!=bank.size())throw new IOException("Incomplete SoundFont: received "+total+" of "+bank.size()+" bytes.");
                    String actualHash=HexFormat.of().formatHex(hash.digest());
                    if(!actualHash.equals(bank.sha256()))
                        throw new IOException("SoundFont SHA-256 verification failed. No file was installed.\nExpected: "+bank.sha256()+"\nReceived: "+actualHash);
                    if(!StudioDesktop.isSoundfontFile(temp.toFile()))throw new IOException("Verified file is not a complete SF2 soundbank.");
                    // A valid bank installed while this operation ran still takes precedence.
                    if(StudioDesktop.isSoundfontFile(target.toFile()))return target;
                    checkCancelled(cancelled);
                    // The temporary file lives beside its destination, so normal
                    // local disk filesystems support atomic installation. Refuse a
                    // non-atomic fallback rather than risking a partial bank.
                    Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    return target;
                }finally{Files.deleteIfExists(temp);}
            }catch(OverlappingFileLockException e){throw new IOException("Another SoundFont installation is already running.",e);}
        }
    }
    private StudioSoundfontInstaller(){}
}
