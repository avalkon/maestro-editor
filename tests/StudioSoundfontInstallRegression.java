package com.digero.maestro.noteedit;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Exercises the same streaming, HTTPS response validation and installation logic
 * without fetching the 249 MB private bank or accessing any user's home folder. */
public final class StudioSoundfontInstallRegression {
    private static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    @FunctionalInterface private interface Attempt{void run()throws Exception;}
    private static void fails(Attempt attempt,String reason)throws Exception{
        try{attempt.run();throw new AssertionError(reason);}catch(IOException expected){}
    }
    private static void invalid(Runnable run,String reason){
        try{run.run();throw new AssertionError(reason);}catch(IllegalArgumentException expected){}
    }
    private static byte[] bank(int size,int fill){
        byte[] b=new byte[size];Arrays.fill(b,(byte)fill);
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).put(new byte[]{'R','I','F','F'}).putInt(size-8).put(new byte[]{'s','f','b','k'});
        return b;
    }
    private static String sha(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
    private static StudioSoundfontInstaller.Distribution spec(byte[] b,URI url)throws Exception{
        return new StudioSoundfontInstaller.Distribution(b.length,sha(b),url,null);
    }
    private static final URI PUBLIC=URI.create("https://downloads.example.test/lotro.sf2");
    private static final URI CDN=URI.create("https://cdn.example.test/file?temporary=signature");
    private static final class Response extends HttpURLConnection{
        final int code;final byte[] body;final String location;final long length;boolean disconnected,closed;
        Response(URI uri,int code,byte[] body,String location,long length)throws MalformedURLException{
            super(uri.toURL());this.code=code;this.body=body;this.location=location;this.length=length;
        }
        public void connect(){}public void disconnect(){disconnected=true;}public boolean usingProxy(){return false;}
        @Override public int getResponseCode(){return code;}
        @Override public String getHeaderField(String name){return "Location".equalsIgnoreCase(name)?location:null;}
        @Override public long getContentLengthLong(){return length;}
        @Override public InputStream getInputStream(){
            return new ByteArrayInputStream(body){
                @Override public void close(){closed=true;}
            };
        }
    }
    private static void clean(Path dir)throws IOException{
        try(var files=Files.list(dir)){check(files.noneMatch(p->p.getFileName().toString().endsWith(".part")),"Unpublished temporary file leaked");}
    }
    public static void main(String[] args)throws Exception{
        var config=StudioSoundfontInstaller.distribution();
        check(config.size()==248709342L&&config.sha256().equals("6565fe4a4ac3163e847a1a883726a07ab2250c2291047490149c0a42a0a2de8c"),"Packaged metadata is the exact pinned Git LFS object");
        var good=bank(400_000,7);var wrong=bank(good.length,8);var d=spec(good,PUBLIC);var pending=spec(good,null);
        invalid(()->new StudioSoundfontInstaller.Distribution(good.length,d.sha256(),URI.create("http://downloads.example.test/file"),null),"Insecure public URL accepted");
        invalid(()->new StudioSoundfontInstaller.Distribution(good.length,d.sha256(),URI.create("https://user:secret@example.test/file"),null),"Credential-bearing URL accepted");
        invalid(()->new StudioSoundfontInstaller.Distribution(good.length,d.sha256(),URI.create("https://example.test/file?token=secret"),null),"Temporary query URL accepted");
        invalid(()->new StudioSoundfontInstaller.Distribution(good.length,d.sha256(),URI.create("https://example.test/file"),URI.create("https://example.test/private")),"Private development link accepted in public configuration");
        Path root=Files.createTempDirectory("composer-bank-test-");
        try{
            Path dir=root.resolve("user"),target=dir.resolve("LotroInstruments.sf2"),source=root.resolve("downloaded.sf2"),pointer=root.resolve("pointer.sf2");
            Files.createDirectories(dir);Files.write(source,good);Files.writeString(pointer,"version https://git-lfs.github.com/spec/v1");
            fails(()->StudioSoundfontInstaller.download(pending,target,()->false,n->{},u->{throw new AssertionError("Private/unconfigured build used the network");}),"Unconfigured automatic download succeeded");
            check(!Files.exists(target),"Unconfigured distribution did not create bank");
            fails(()->StudioSoundfontInstaller.importFile(d,pointer,target,()->false,n->{}),"LFS pointer was installed");clean(dir);
            Files.writeString(target,"old LFS pointer");
            Path sameSizeWrong=root.resolve("wrong-revision.sf2");Files.write(sameSizeWrong,wrong);
            try{
                StudioSoundfontInstaller.importFile(d,sameSizeWrong,target,()->false,n->{});
                throw new AssertionError("Same-size wrong local revision installed");
            }catch(IOException expected){
                check(expected.getMessage().contains(d.sha256())&&expected.getMessage().contains(sha(wrong)),"Checksum mismatch identifies expected and received revisions");
            }
            check(Files.readString(target).equals("old LFS pointer"),"Rejected local bank left target unchanged");clean(dir);
            byte[] previous=Files.readAllBytes(target);
            var corrupt=new Response(PUBLIC,200,wrong,null,wrong.length);
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->corrupt),"Invalid SHA accepted");
            check(Arrays.equals(previous,Files.readAllBytes(target))&&corrupt.closed&&corrupt.disconnected,"Failed verification leaves previous file intact and closes network");clean(dir);
            var shortBody=new Response(PUBLIC,200,Arrays.copyOf(good,good.length-1),null,-1);
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->shortBody),"Short body accepted");clean(dir);
            var tooLong=new Response(PUBLIC,200,Arrays.copyOf(good,good.length+1),null,-1);
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->tooLong),"Oversized body accepted");clean(dir);
            var badLength=new Response(PUBLIC,200,good,null,good.length+5);
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->badLength),"Wrong Content-Length accepted");check(badLength.disconnected,"Rejected response disconnected");
            var unauthorized=new Response(PUBLIC,404,new byte[0],null,-1);
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->unauthorized),"Private/missing source succeeded");clean(dir);
            var redirect=new Response(PUBLIC,302,new byte[0],CDN.toString(),0);
            var downgrade=new Response(PUBLIC,302,new byte[0],"http://cdn.example.test/file",0);
            var requested=new ArrayList<URI>();
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->{requested.add(u);return downgrade;}),"HTTPS downgrade accepted");
            check(requested.equals(List.of(PUBLIC))&&downgrade.disconnected,"Never connect to insecure redirected host");clean(dir);
            var loopCount=new AtomicInteger();
            fails(()->StudioSoundfontInstaller.download(d,target,()->false,n->{},u->{loopCount.incrementAndGet();return new Response(u,302,new byte[0],PUBLIC.toString(),0);}),"Redirect loop accepted");
            check(loopCount.get()==6,"Redirect chain is bounded");
            var cancelled=new AtomicBoolean();var aborted=new Response(PUBLIC,200,good,null,good.length);
            try{StudioSoundfontInstaller.download(d,target,cancelled::get,n->cancelled.set(true),u->aborted);throw new AssertionError("Cancelled transfer published");}catch(StudioSoundfontInstaller.Cancelled expected){}
            check(Arrays.equals(previous,Files.readAllBytes(target))&&aborted.closed&&aborted.disconnected,"Cancel retains original file and closes stream");clean(dir);
            try(var channel=FileChannel.open(dir.resolve(".lotro-install.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=channel.lock()){
                fails(()->StudioSoundfontInstaller.importFile(d,source,target,()->false,n->{}),"Concurrent install accepted");
            }
            requested.clear();var success=new Response(CDN,200,good,null,good.length);var progress=new ArrayList<Long>();
            Path installed=StudioSoundfontInstaller.download(d,target,()->false,progress::add,u->{requested.add(u);return u.equals(PUBLIC)?redirect:success;});
            check(requested.equals(List.of(PUBLIC,CDN))&&redirect.disconnected&&success.closed&&success.disconnected,"HTTPS release-asset redirect, body and cleanup");
            check(!success.getInstanceFollowRedirects()&&success.getConnectTimeout()>0&&success.getReadTimeout()>0,"Redirect control and timeouts");
            check(installed.equals(target.toAbsolutePath())&&Arrays.equals(good,Files.readAllBytes(target))&&progress.getLast()==good.length,"Streamed checked bytes, progress and atomic install");
            check(StudioDesktop.isSoundfontFile(target.toFile()),"Installed file passes complete SF2 header check");clean(dir);
            // No second download, and never overwrite a legitimate existing alternative.
            Files.write(target,wrong);
            StudioSoundfontInstaller.download(d,target,()->false,n->{},u->{throw new AssertionError("Already installed bank redownloaded");});
            check(Arrays.equals(wrong,Files.readAllBytes(target)),"Preserve existing different valid local bank");
            Files.write(target,Arrays.copyOf(good,12));
            check(!StudioDesktop.isSoundfontFile(target.toFile()),"Partial SF2 not treated as installed");
            StudioSoundfontInstaller.importFile(d,source,target,()->false,n->{});
            check(Arrays.equals(good,Files.readAllBytes(target))&&Arrays.equals(good,Files.readAllBytes(source)),"Import exact local bank without touching source");clean(dir);
            Path home=root.resolve("home");check(StudioDesktop.userSoundfont(home).equals(home.resolve(".maestro-studio/soundfonts/LotroInstruments.sf2")),"Install target is per-user");
        }finally{try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("PASS: pinned SoundFont distribution, HTTPS redirects, cancellation, progress, size/SHA checks, existing-bank preservation, atomic local import, lock and cleanup.");
    }
}
