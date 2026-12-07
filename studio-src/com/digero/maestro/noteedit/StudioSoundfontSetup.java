package com.digero.maestro.noteedit;

import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Shared, optional first-launch / Transport-menu installer. */
final class StudioSoundfontSetup {
    enum Result{INSTALLED,GENERAL_MIDI,CANCELLED}
    @FunctionalInterface private interface Transfer{
        Path run(BooleanSupplier cancelled,LongConsumer progress)throws IOException;
    }
    static Result show(Component parent,StudioSoundfontInstaller.Distribution bank,Path target){
        String download="Download and install",local="Install existing SF2…",browser="Open GitHub download page…",gm="Use General MIDI",cancel="Cancel";
        while(true){
            var text=new JTextArea(9,58);text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);text.setOpaque(false);
            String size=String.format(Locale.ROOT,"%.1f MB",bank.size()/1_000_000.0);
            text.setText("Install the official LOTRO instrument SoundFont once ("+size+"). It stays in your user folder across Composer updates. Existing valid banks are never overwritten.\n\n"
                +(bank.url()!=null?"Download from "+bank.url().getHost()+" over HTTPS, or install a file you already have.":bank.developmentPage()!=null?"The public download is not configured in this private development build. Open the GitHub file page using your own signed-in browser, then choose the downloaded SF2.":"The public download location is not configured. Install the official SF2 you already have.")
                +"\n\nGeneral MIDI preview remains available without the SoundFont.");
            var path=new JTextField(target.toString());path.setEditable(false);path.setCaretPosition(0);
            var panel=new JPanel(new BorderLayout(0,8));
            var scroll=new JScrollPane(text);scroll.setBorder(BorderFactory.createEmptyBorder());scroll.setOpaque(false);scroll.getViewport().setOpaque(false);
            panel.add(scroll,BorderLayout.CENTER);
            var destination=new JPanel(new BorderLayout(0,4));destination.add(new JLabel("Install location:"),BorderLayout.NORTH);destination.add(path,BorderLayout.CENTER);panel.add(destination,BorderLayout.SOUTH);
            var choices=new ArrayList<String>();
            if(bank.url()!=null)choices.add(download);
            else if(bank.developmentPage()!=null)choices.add(browser);
            choices.add(local);choices.add(gm);choices.add(cancel);
            int action=JOptionPane.showOptionDialog(parent,panel,"Set up LOTRO instruments",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,choices.toArray(),gm);
            if(action<0||choices.get(action).equals(cancel))return Result.CANCELLED;
            String selected=choices.get(action);
            if(selected.equals(gm))return Result.GENERAL_MIDI;
            if(selected.equals(browser)){
                try{
                    if(!Desktop.isDesktopSupported()||!Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))throw new IOException("Browser integration unavailable");
                    Desktop.getDesktop().browse(bank.developmentPage());
                }catch(Exception ex){
                    var link=new JTextField(bank.developmentPage().toString(),55);link.setEditable(false);
                    JOptionPane.showMessageDialog(parent,link,"Open this GitHub page in your browser",JOptionPane.INFORMATION_MESSAGE);
                }
                continue;
            }
            Path source=null;
            if(selected.equals(local)){
                var chooser=new JFileChooser();chooser.setDialogTitle("Select the official LotroInstruments.sf2");
                chooser.setFileFilter(new FileNameExtensionFilter("SoundFont 2 (*.sf2)","sf2"));
                if(chooser.showOpenDialog(parent)!=JFileChooser.APPROVE_OPTION)continue;
                source=chooser.getSelectedFile().toPath();
            }
            final Path chosen=source;
            Transfer work=selected.equals(download)
                ?(stopped,progress)->StudioSoundfontInstaller.download(bank,target,stopped,progress)
                :(stopped,progress)->StudioSoundfontInstaller.importFile(bank,chosen,target,stopped,progress);
            if(runTransfer(parent,bank.size(),selected.equals(download)?"Downloading LOTRO SoundFont":"Installing LOTRO SoundFont",work))return Result.INSTALLED;
        }
    }
    private static boolean runTransfer(Component parent,long size,String title,Transfer transfer){
        Window owner=SwingUtilities.getWindowAncestor(parent);
        var dialog=new JDialog(owner,title,Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        var label=new JLabel(title+"…");
        var progress=new JProgressBar(0,100);progress.setStringPainted(true);
        progress.setString("0%");progress.setPreferredSize(new Dimension(420,24));
        var cancel=new JButton("Cancel");var stopped=new AtomicBoolean();
        Runnable requestCancel=()->{stopped.set(true);cancel.setEnabled(false);label.setText("Cancelling… (waiting for the current read to stop)");};
        cancel.addActionListener(e->requestCancel.run());
        dialog.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent e){requestCancel.run();}});
        var panel=new JPanel(new BorderLayout(8,10));panel.setBorder(BorderFactory.createEmptyBorder(16,16,16,16));
        panel.add(label,BorderLayout.NORTH);panel.add(progress,BorderLayout.CENTER);panel.add(cancel,BorderLayout.SOUTH);
        dialog.setContentPane(panel);dialog.pack();dialog.setResizable(false);dialog.setLocationRelativeTo(parent);
        final boolean[] installed={false};final Throwable[] failure={null};
        var worker=new SwingWorker<Path,Void>(){
            @Override protected Path doInBackground()throws IOException{
                return transfer.run(stopped::get,bytes->setProgress((int)Math.min(100,bytes*100L/size)));
            }
            @Override protected void done(){
                try{get();installed[0]=true;}
                catch(ExecutionException ex){failure[0]=ex.getCause();}
                catch(InterruptedException ex){Thread.currentThread().interrupt();failure[0]=ex;}
                finally{dialog.dispose();}
            }
        };
        worker.addPropertyChangeListener(e->{if("progress".equals(e.getPropertyName())){
            int value=(Integer)e.getNewValue();progress.setValue(value);
            progress.setString(value==100?"Verifying / installing…":value+"%");
        }});
        worker.execute();dialog.setVisible(true);
        if(failure[0]!=null&&!(failure[0] instanceof StudioSoundfontInstaller.Cancelled)){
            String reason=failure[0].getMessage();
            // Network errors may contain short-lived redirected URLs; don't
            // display credentials or signed query strings from transport errors.
            if(reason==null||reason.contains("https://")||reason.contains("http://"))reason="The connection or installation failed. Check your network and available disk space.";
            JOptionPane.showMessageDialog(parent,reason+"\nNo incomplete SoundFont was installed. You can retry or continue with General MIDI.","SoundFont setup",JOptionPane.ERROR_MESSAGE);
        }
        return installed[0];
    }
    private StudioSoundfontSetup(){}
}
