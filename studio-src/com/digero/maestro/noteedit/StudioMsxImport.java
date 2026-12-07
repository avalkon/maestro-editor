package com.digero.maestro.noteedit;

import com.digero.maestro.abc.*;
import com.digero.maestro.view.*;
import com.digero.maestro.util.FileResolver;
import com.digero.common.util.WarningHandler;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.prefs.Preferences;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.XMLConstants;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

/** Reviewed migration via the retained Maestro engine, not a lossy raw-MIDI
 * import that ignores part assignments and authored changes. No source writes. */
final class StudioMsxImport {
    static StudioIO.Imported open(Path original)throws Exception{
        original=original.toRealPath();if(Files.size(original)>128L*1024*1024)throw new IOException("MSX exceeds 128 MiB");
        var factory=DocumentBuilderFactory.newInstance();factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        var doc=factory.newDocumentBuilder().parse(original.toFile());var root=doc.getDocumentElement();
        if(!root.getTagName().equals("song"))throw new IOException("Not a Maestro song project");
        var sources=root.getElementsByTagName("sourceFile");if(sources.getLength()!=1)throw new IOException("MSX has no unambiguous source file");
        var element=sources.item(0);Path source=Path.of(element.getTextContent().strip());
        if(!source.isAbsolute())source=original.getParent().resolve(source);
        if(!Files.isRegularFile(source))source=original.getParent().resolve(source.getFileName());
        if(!Files.isRegularFile(source))throw new IOException("Maestro source not found. Put the original MIDI beside the .msx file and retry: "+source);
        source=source.toRealPath();String name=source.getFileName().toString().toLowerCase(Locale.ROOT);
        if(!(name.endsWith(".mid")||name.endsWith(".midi")||name.endsWith(".kar")))throw new IOException("MSX migration currently supports MIDI-backed projects. For ABC-backed projects, export the edited ABC from Maestro and import that file.");
        element.setTextContent(source.toString());var warn=new ArrayList<String>();
        Path xml=Files.createTempFile("composer-migration-",".msx"),abc=Files.createTempFile("composer-migration-",".abc");
        Preferences prefs=Preferences.userRoot().node("composer/msx-temporary-"+UUID.randomUUID());AbcSong song=null;
        try{
            // Re-serialize the securely parsed DOM so the legacy reader never sees
            // external entities, a DTD, or a changed input file.
            var transformer=TransformerFactory.newInstance();transformer.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);transformer.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");transformer.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");transformer.newTransformer().transform(new DOMSource(doc),new StreamResult(xml.toFile()));
            com.digero.common.i18n.LocaleManager.init(true);com.digero.common.i18n.UIText.init();
            var save=new SaveAndExportSettings(prefs.node("export"));var misc=new MiscSettings(null,false);
            var resolver=new FileResolver(){public File locateFile(File f,String m){return null;}public File resolveFile(File f,String m){return null;}};
            song=new AbcSong(xml.toFile(),new PartAutoNumberer(prefs.node("numbers")),new PartNameTemplate(prefs.node("names")),new ExportFilenameTemplate(prefs.node("filename")),new InstrNameSettings(prefs.node("instruments")),resolver,misc,false,save,true,(id,title,message)->{warn.add(title+": "+message);return WarningHandler.WarningAction.PROCEED;});
            song.exportAbc(abc.toFile(),"Composer");
            var result=StudioIO.importFile(abc);var p=result.project();
            p.title=song.getTitle();p.composer=song.getComposer();p.transcriber=song.getTranscriber();p.sourcePaths.clear();p.sourcePaths.add(original.toString());p.sourcePaths.add(source.toString());
            warn.addFirst("Maestro migration imports the rendered LOTRO parts (including authored ABC edits), not a lossless copy of Maestro's internal settings. Check timings, pitch range and dynamics before saving a new Composer project.");
            warn.addAll(result.warnings());for(var issue:song.getLastExportChordLimitIssues())warn.add(issue.label());p.validate();return new StudioIO.Imported(p,List.copyOf(warn));
        }finally{try{if(song!=null)song.discard();}finally{Files.deleteIfExists(xml);Files.deleteIfExists(abc);try{prefs.removeNode();}catch(Exception ignored){}}}
    }
}
