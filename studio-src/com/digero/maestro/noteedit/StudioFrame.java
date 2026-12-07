package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import com.digero.common.midi.MidiInstrument;
import com.formdev.flatlaf.FlatDarkLaf;
import javax.sound.midi.ShortMessage;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ChangeListener;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/** Independent, composition-first studio entry point; legacy Maestro is unchanged. */
public final class StudioFrame extends JPanel {
    JFrame window;
    final StudioOptions options;
    final StudioWorkspaceLayout layoutState;
    final Map<JMenuItem,String> menuBindings=new LinkedHashMap<>();
    JCheckBoxMenuItem sideMenu;
    boolean restoringLayout;
    final Map<String,String> shortcutDefaults=new LinkedHashMap<>(),shortcutLabels=new LinkedHashMap<>();
    boolean placementHeld; // compatibility for the old F-key action
    final Set<Integer> heldKeys=new HashSet<>();
    final Map<String,StudioShortcut> chords=new LinkedHashMap<>();
    final Map<String,String> gestureKinds=new LinkedHashMap<>(),gestureScopes=new HashMap<>();
    final KeyEventDispatcher placementDispatcher=e->{
        if(e.getID()==KeyEvent.KEY_RELEASED){heldKeys.remove(e.getKeyCode());return false;}
        if(e.getID()!=KeyEvent.KEY_PRESSED||!(e.getSource() instanceof Component c)||!SwingUtilities.isDescendingFrom(c,this)||c instanceof javax.swing.text.JTextComponent)return false;
        boolean first=heldKeys.add(e.getKeyCode());var keys=StudioShortcut.withModifiers(heldKeys,e.getModifiersEx());
        // Mouse chords take precedence over bare command shortcuts while held.
        boolean reserved=chords.entrySet().stream().anyMatch(x->!x.getValue().trigger().equals(StudioShortcut.KEY)&&x.getValue().keys().contains(e.getKeyCode())&&x.getValue().keys().containsAll(keys));
        if(first)for(var entry:chords.entrySet()){
            if(gestureKinds.containsKey(entry.getKey()))continue;
            var chord=entry.getValue();
            if(chord.stroke()==null&&chord.matches(heldKeys,e.getModifiersEx(),StudioShortcut.KEY)){
                var action=getActionMap().get(entry.getKey());if(action!=null)action.actionPerformed(new ActionEvent(this,0,entry.getKey()));return true;
            }
        }
        return reserved&&StudioShortcut.modifier(e.getKeyCode())==0;
    };
    @Override public void addNotify(){super.addNotify();KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(placementDispatcher);}
    @Override public void removeNotify(){KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(placementDispatcher);placementHeld=false;heldKeys.clear();super.removeNotify();}
    boolean runMouseCommand(MouseEvent e){
        if(!SwingUtilities.isLeftMouseButton(e))return false;
        for(var entry:chords.entrySet())if(!gestureKinds.containsKey(entry.getKey())&&entry.getValue().matches(heldKeys,e.getModifiersEx(),StudioShortcut.CLICK)){
            var action=getActionMap().get(entry.getKey());if(action==null)return false;action.actionPerformed(new ActionEvent(this,0,entry.getKey()));e.consume();return true;
        }return false;
    }
    private boolean gesture(String id,MouseEvent e){var g=chords.get(id);return g!=null&&g.matches(heldKeys,e.getModifiersEx(),gestureKinds.get(id));}
    private void gestureBind(String id,String label,String def,String kind,String scope){
        gestureKinds.put(id,kind);gestureScopes.put(id,scope);shortcutDefaults.put(id,def);shortcutLabels.put(id,label);
        options.shortcut(id,def);
    }
    private String conflict(String a,StudioShortcut ca,String b,StudioShortcut cb){
        if(ca==null||cb==null)return null;
        if(ca.trigger().equals(StudioShortcut.KEY)&&cb.trigger().equals(StudioShortcut.KEY)&&!ca.equals(cb)&&ca.modifiers().equals(cb.modifiers())&&(ca.keys().containsAll(cb.keys())||cb.keys().containsAll(ca.keys())))return "one key chord is contained in another";
        if(Objects.equals(gestureScopes.get(a),gestureScopes.get(b))&&ca.keys().equals(cb.keys())&&Set.of(StudioShortcut.CLICK,StudioShortcut.DRAG).contains(ca.trigger())&&Set.of(StudioShortcut.CLICK,StudioShortcut.DRAG).contains(cb.trigger()))return "click/drag starts with the same held keys";
        if((!gestureKinds.containsKey(a)||!gestureKinds.containsKey(b))&&ca.keys().equals(cb.keys())&&Set.of(StudioShortcut.CLICK,StudioShortcut.DRAG).contains(ca.trigger())&&Set.of(StudioShortcut.CLICK,StudioShortcut.DRAG).contains(cb.trigger()))return "the click shortcut would intercept the drag";
        if(ca.equals(cb)&&(!gestureKinds.containsKey(a)||!gestureKinds.containsKey(b)||Objects.equals(gestureScopes.get(a),gestureScopes.get(b))))return "identical combination";
        // A standalone key command must not also be used as a held mouse modifier.
        if(ca.trigger().equals(StudioShortcut.KEY)&&!cb.trigger().equals(StudioShortcut.KEY)&&cb.keys().containsAll(ca.keys())||cb.trigger().equals(StudioShortcut.KEY)&&!ca.trigger().equals(StudioShortcut.KEY)&&ca.keys().containsAll(cb.keys()))return "keyboard command overlaps a held mouse combination";
        return null;
    }
    private Map<String,StudioShortcut> parsedShortcuts(Map<String,String> keys){
        Map<String,StudioShortcut> parsed=new LinkedHashMap<>();
        for(var e:keys.entrySet()){
            var chord=StudioShortcut.parse(e.getValue());if(chord==null)continue;
            String kind=gestureKinds.get(e.getKey());
            if(kind!=null&&!chord.trigger().equals(kind))throw new IllegalArgumentException(shortcutLabels.get(e.getKey())+" requires "+kind);
            if(kind==null&&chord.trigger().equals(StudioShortcut.KEY)&&chord.keys().equals(chord.modifiers()))throw new IllegalArgumentException("A keyboard command needs at least one non-modifier key.");
            if(kind==null&&!chord.trigger().equals(StudioShortcut.KEY)&&(!chord.trigger().equals(StudioShortcut.CLICK)||chord.keys().isEmpty()))throw new IllegalArgumentException("Commands require a keyboard chord or held keys + Click.");
            parsed.put(e.getKey(),chord);
        }return parsed;
    }
    final Map<String,JCheckBoxMenuItem> workspaceChecks=new HashMap<>();
    final Map<StudioOrganic.Mode,JRadioButtonMenuItem> timingMenus=new EnumMap<>(StudioOrganic.Mode.class);
    final Set<UUID> relativeTracks=new HashSet<>();
    boolean relativeMaster;
    final Map<UUID,MixFader> trackFaders=new HashMap<>();
    MixFader masterFader;
    final TotalPolyphonyGraph totalGraph=new TotalPolyphonyGraph();
    StudioStats.Polyphony totalPolyphony=new StudioStats.Polyphony(new TreeMap<>(),0);
    static final Color BG=new Color(0x141b25), PANEL=new Color(0x202b38), LINE=new Color(0x334456), TEXT=new Color(0xe5edf5),
        DIM=new Color(0x9bacc0), ACCENT=new Color(0x68d9c1), GOLD=new Color(0xffcc76);
    static final Color[] COLORS={new Color(0x61c6bf),new Color(0x8ba9ec),new Color(0xe1a0b7),new Color(0xf0bd6a),
        new Color(0xb3a3e9),new Color(0x85c48b),new Color(0xe18c73),new Color(0x88c8df)};
    static final Color ACTIVE_RED=new Color(0xbf354c),ACTIVE_BLUE=new Color(0x276ab9);
    static Color trackColor(StudioProject.Track t){return t.customColor<0?COLORS[t.color]:new Color(t.customColor);}
    static Color contrast(Color c){return c.getRed()*.299+c.getGreen()*.587+c.getBlue()*.114>145?BG:Color.WHITE;}
    static Color activeMixColor(int index){return index==1?ACTIVE_BLUE:ACTIVE_RED;}
    StudioProject project=StudioProject.blank();
    final StudioAudio audio;
    java.util.function.Consumer<StudioAudition.Request> auditionSink=this::playAudition;
    javax.swing.Timer auditionTimer;
    private void audition(StudioProject.Track t,int pitch,int vel,long tick){
        if(t!=null&&options.audition&&!playing&&!recording&&!recordArming)auditionSink.accept(new StudioAudition.Request(t,pitch,vel,tick,StudioAudition.duration(project,tick)));
    }
    private void playAudition(StudioAudition.Request request){
        if(GraphicsEnvironment.isHeadless())return;
        if(auditionTimer!=null)auditionTimer.stop();
        try{var release=audio.preview(project,request);auditionTimer=new javax.swing.Timer(request.milliseconds(),e->release.run());auditionTimer.setRepeats(false);auditionTimer.start();}
        catch(Exception ex){message("Note preview unavailable: "+ex.getMessage());}
    }

    final javax.swing.Timer uiTimer=new javax.swing.Timer(40,e->tick());
    final StudioRecovery recovery;
    final StudioRecentProjects recentProjects;
    final ExecutorService fileJobs=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Composer file writer");t.setDaemon(true);return t;});
    SwingWorker<StudioProjectStore.Result,Void> projectSave;
    JDialog savingDialog;
    boolean lastSaveSucceeded,autosaving;
    long documentGeneration;
    StudioProjectStore.Stamp projectStamp;
    final javax.swing.Timer autosaveTimer=new javax.swing.Timer(60_000,e->autosave());
    javax.swing.Timer countInTimer;
    boolean metronome,showDiagnostics=true,showTrackVelocities=false,showTrackPolyphony=false;
    final Map<UUID,StudioStats.Polyphony> polyphony=new HashMap<>();
    int countInBars,laneMode;
    List<StudioDiagnostics.Issue> issues=List.of();
    final JComboBox<String> lane=new JComboBox<>(StudioAutomation.laneNames());
    final JToggleButton automationToggle=new JToggleButton("Automation");
    final JPanel automationTools=new JPanel(new FlowLayout(FlowLayout.LEFT,7,0));
    StudioPhraseLibrary personalPhrases=StudioPhraseLibrary.userLibrary();
    final Deque<byte[]> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    final LinkedHashSet<UUID> selectedNotes=new LinkedHashSet<>(),selectedClips=new LinkedHashSet<>();
    record ClipRef(StudioProject.Track track,StudioProject.Clip clip){}
    List<ClipRef> selectedClipRefs(){return project.tracks.stream().flatMap(t->t.clips.stream().filter(c->selectedClips.contains(c.id)).map(c->new ClipRef(t,c))).toList();}
    void chooseClips(Collection<UUID> ids){selectedClips.clear();selectedClips.addAll(project.expandGroups(ids));timeline.repaint();}
    StudioProject.Track track;
    StudioProject.Clip clip;
    boolean dirty,updating,recording,loop,draw=true,exporting,recordArming,punchEnabled;
    volatile boolean playing;
    volatile long playhead;
    volatile StudioRecording recordingSession;
    final StudioMidiLearn midiLearn;final StudioMidiDisplay midiDisplay;final StudioMidiProfiles midiProfiles;final StudioMidiConnections midiConnections;final StudioMidiFeedback midiFeedback=new StudioMidiFeedback();
    final StudioMidiMonitor midiMonitor=new StudioMidiMonitor();StudioMidiCapture midiCapture;long lastLearnEdit;
    StudioMidiLearn.Source lastLearnSource;
    StudioVelocity midiVelocityGesture;StudioProject.Track midiVelocityTrack;
    final Set<StudioMidiLearn.Source> midiPickup=new HashSet<>();
    final Map<StudioMidiLearn.Source,Integer> midiAbsolutePositions=new HashMap<>();
    record FaderAddress(UUID track,boolean relative,int automationLane){}
    final Map<StudioMidiLearn.Source,FaderAddress> midiFaderAddresses=new HashMap<>();
    final Set<String> automationLayers=new HashSet<>();
    JToggleButton loopButton;
    StudioAutomationWrite.Mode automationWriteMode=StudioAutomationWrite.Mode.READ;
    final JComboBox<StudioAutomationWrite.Mode> automationMode=new JComboBox<>(StudioAutomationWrite.Mode.values());
    final JButton surfaceLayersButton=new JButton("Layers: 0");
    record ActiveAutomation(StudioAutomationWrite.Stroke stroke,StudioMidiLearn.Source source,long lastInput){}
    final Map<StudioAutomationWrite.Key,ActiveAutomation> automationWrites=new LinkedHashMap<>();
    record TouchRelease(long tick,long at){}
    static final long TOUCH_RELEASE_GRACE=80_000_000L;
    final Map<StudioMidiLearn.Source,TouchRelease> pendingTouchReleases=new HashMap<>();
    boolean automationPassCheckpoint;
    boolean midiDiagnosticsPending;
    StudioRecording.Range timeRange;
    final StudioRecording.Sustain inputSustain=new StudioRecording.Sustain();
    final StudioRollScope rollScope=new StudioRollScope();
    record RollPart(UUID id,String label){public String toString(){return label;}}
    final JComboBox<RollPart> controllerTrack=new JComboBox<>();
    final JButton rollPartsButton=new JButton("Parts…");
    final JComboBox<StudioAutomation.Curve> automationCurve=new JComboBox<>(StudioAutomation.Curve.values());
    int snapDiv=16,defaultVelocity=90;
    double timelineBarWidth=110,rollBeatWidth=84;
    Path projectFile;
    final JLabel projectName=new JLabel("Untitled composition");
    boolean soundfontSetupActive;
    final JLabel status=new JLabel("Ready"), soundInfo=new JLabel(),position=new JLabel("001 : 01 : 000"),time=new JLabel("00:00.000"),
        noteInfo=new JLabel("No note selected"),clipInfo=new JLabel("Select a clip"),inputInfo=new JLabel("MIDI input: disconnected");
    final JLabel pcmInfo=new JLabel();
    final StereoMeter stereoMeter=new StereoMeter();
    final JButton play=new JButton("Play"),record=new JButton("● Record"),stop=new JButton("Stop");
    final JSpinner velocity=new JSpinner(new SpinnerNumberModel(90,1,127,1)),bpm=new JSpinner(new SpinnerNumberModel(120,10,600,1));
    final JComboBox<Integer> snap=new JComboBox<>(new Integer[]{1,2,3,4,6,8,12,16,24,32,48,64});
    final JComboBox<MidiInstrument> gm=new JComboBox<>(MidiInstrument.values());
    final JComboBox<LotroInstrument> lotro=new JComboBox<>(LotroInstrument.values());
    final JLabel meterLabel=new JLabel("4/4");
    final Timeline timeline=new Timeline();
    final TrackHeaders headers=new TrackHeaders();
    final PianoCanvas piano=new PianoCanvas();
    final JPanel mixer=new MixerPanel();
    final JScrollPane timelineScroll=new JScrollPane(timeline),pianoScroll=new JScrollPane(piano),mixerScroll=new JScrollPane(mixer);
    final JPanel editorBody=new JPanel(new BorderLayout()),arrBody=new JPanel(new BorderLayout()),mixBody=new JPanel(new BorderLayout());
    final Section arrangement, editor, console;
    final StudioPaneStack workspace;
    final JSplitPane inspectorSplit;
    final JTabbedPane inspector=new JTabbedPane();
    final JTextArea statsText=new JTextArea();
    final DefaultListModel<StudioDiagnostics.Issue> diagnosticModel=new DefaultListModel<>();
    final JList<StudioDiagnostics.Issue> diagnosticList=new JList<>(diagnosticModel);
    final JComboBox<String> diagnosticFilter=new JComboBox<>(new String[]{"All warnings","Range","Chord limit","Total voices","Short notes","Rapid attacks"});
    final JTextField songTitle=new JTextField(),songComposer=new JTextField(),songTranscriber=new JTextField();
    final JToggleButton allNotesToggle=new JToggleButton("Current part"),followToggle=new JToggleButton("Follow");
    final JCheckBoxMenuItem multiRollMenu=new StudioMenuItems.Check("Edit overlapping tracks in piano roll",false);
    StudioProject.Track statsTrack;
    StudioProject infoProject;
    String infoTitle,infoComposer,infoTranscriber;
    long totalBars;
    String totalTime="00:00.000";
    boolean rulerDragging,rulerResume;
    final Map<UUID,VelocityMeter> meters=new HashMap<>();
    final Map<UUID,StereoMeter> trackPcmMeters=new HashMap<>();
    final Map<UUID,JToggleButton[]> mixButtons=new HashMap<>();
    List<EditableNote> noteClipboard=List.of();
    record CopiedRollNote(UUID track,EditableNote note){}
    List<CopiedRollNote> multiNoteClipboard=List.of();
    record CopiedClip(String name,long start,long end,List<EditableNote> notes){}
    CopiedClip clipClipboard;
    record CopiedLane(UUID source,int row,CopiedClip clip){}
    List<CopiedLane> clipGroupClipboard=List.of();
    boolean showRange=true,showGhosts=false,multiTrackRoll=false,ghostMutedTracks=true;
    int scaleRoot=0,scaleType=0;
    static final String[] PITCH_CLASSES={"C","C♯","D","E♭","E","F","F♯","G","A♭","A","B♭","B"};
    static final int[][] SCALES={{},{0,2,4,5,7,9,11},{0,2,3,5,7,8,10},{0,2,4,7,9},{0,3,5,7,10}};
    static final String[] SCALE_NAMES={"Off","Major","Natural minor","Major pentatonic","Minor pentatonic"};

    public StudioFrame(){this(new StudioOptions());}
    /** Explicit preferences allow the same UI to be tested without reading or changing a desktop profile. */
    StudioFrame(StudioOptions options){this(options,new StudioAudio());}
    StudioFrame(StudioOptions options,StudioAudio audio){this(options,audio,StudioRecovery.userRecovery());}
    StudioFrame(StudioOptions options,StudioAudio audio,StudioRecovery recovery){
        super(new BorderLayout(0,0));
        this.audio=Objects.requireNonNull(audio);
        this.recovery=Objects.requireNonNull(recovery);this.recentProjects=new StudioRecentProjects(options.prefs);
        this.options=Objects.requireNonNull(options);midiLearn=new StudioMidiLearn(options.prefs);midiDisplay=new StudioMidiDisplay(options.prefs,midiMonitor);midiProfiles=new StudioMidiProfiles(options.prefs);midiConnections=new StudioMidiConnections(options.prefs);audio.usePcm(options.pcmMonitor,options.perTrackPcm);
        this.layoutState=new StudioWorkspaceLayout(options.prefs.node("layout"));
        installFileDrop();
        showRange=options.range;showGhosts=options.ghosts;ghostMutedTracks=options.mutedGhosts;multiTrackRoll=options.multi;
        showTrackVelocities=options.trackVel;showTrackPolyphony=options.trackPoly;showDiagnostics=options.diagnostics;
        followToggle.setSelected(options.follow);
        setMinimumSize(new Dimension(940,640));setPreferredSize(new Dimension(1480,950));
        JPanel north=new JPanel(new BorderLayout());north.add(makeMenu(),BorderLayout.NORTH);north.add(makeTop());add(north,BorderLayout.NORTH);
        timelineScroll.setRowHeaderView(headers);
        timelineScroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        timelineScroll.getRowHeader().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        timelineScroll.getViewport().addChangeListener(e->{timeline.repaint();headers.repaint();});
        pianoScroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);pianoScroll.getViewport().addChangeListener(e->piano.repaint());timelineScroll.getVerticalScrollBar().setUnitIncrement(30);
        timelineScroll.getHorizontalScrollBar().setUnitIncrement(48);
        timelineScroll.setWheelScrollingEnabled(false);
        MouseWheelListener timelineWheel=e->{
            if(gesture("zoom",e)){
                Point pt=SwingUtilities.convertPoint(e.getComponent(),e.getPoint(),timeline);
                zoomTimeline(wheelFactor(e),pt.x);
            }else if(gesture("horizontalScroll",e))scrollHorizontal(timelineScroll,e);
            else scrollWheel(timelineScroll.getVerticalScrollBar(),e,30);
            e.consume();
        };
        timeline.addMouseWheelListener(timelineWheel);headers.addMouseWheelListener(timelineWheel);
        timelineScroll.addMouseWheelListener(timelineWheel);
        timelineScroll.getViewport().setBackground(BG);timelineScroll.getRowHeader().setBackground(PANEL);
        JPanel arrangementTop=new JPanel(new BorderLayout());arrangementTop.add(scrollTools(makeArrangeTools()),BorderLayout.NORTH);
        arrangementTop.add(totalGraph,BorderLayout.CENTER);totalGraph.setVisible(options.totalPolyphony);
        arrBody.add(arrangementTop,BorderLayout.NORTH);arrBody.add(timelineScroll);
        pianoScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS);
        pianoScroll.setWheelScrollingEnabled(false);
        pianoScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
        editorBody.add(scrollTools(makeEditTools()),BorderLayout.NORTH);editorBody.add(pianoScroll);
        mixer.setLayout(new BoxLayout(mixer,BoxLayout.X_AXIS));mixer.setBackground(BG);
        mixerScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
        mixerScroll.getHorizontalScrollBar().setUnitIncrement(60);
        mixBody.add(mixerScroll);
        arrangement=new Section("tracks","Tracks",arrBody);
        editor=new Section("roll","Piano Roll",editorBody);
        console=new Section("mixer","Mixer Console",mixBody);
        workspace=new StudioPaneStack(layoutState,this::saveLayout);
        applyWorkspaceOrder();
        inspectorSplit=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,makeInspector(),workspace);
        inspectorSplit.setContinuousLayout(true);inspectorSplit.setDividerSize(6);inspectorSplit.setResizeWeight(0);
        inspectorSplit.setDividerLocation(215);add(inspectorSplit,BorderLayout.CENTER);
        JPanel footer=new JPanel(new BorderLayout());footer.setBorder(new EmptyBorder(5,12,5,12));footer.setBackground(PANEL);
        status.setForeground(DIM);inputInfo.setForeground(DIM);footer.add(status);JPanel indicators=new JPanel(new FlowLayout(FlowLayout.RIGHT,14,0));indicators.setOpaque(false);soundInfo.setForeground(ACCENT);
        pcmInfo.setForeground(ACCENT);indicators.add(pcmInfo);indicators.add(soundInfo);indicators.add(inputInfo);footer.add(indicators,BorderLayout.EAST);add(footer,BorderLayout.SOUTH);
        snap.setSelectedItem(Arrays.asList(1,2,3,4,6,8,12,16,24,32,48,64).contains(layoutState.snap)?layoutState.snap:16);snapDiv=(Integer)snap.getSelectedItem();timelineBarWidth=layoutState.trackZoom;rollBeatWidth=layoutState.rollZoom;piano.NOTE_H=layoutState.noteHeight;snap.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> list,Object v,int i,boolean s,boolean f){
            return super.getListCellRendererComponent(list,"1/"+v,i,s,f);}});
        snap.setToolTipText("Snap divides the current measure: 1/12 = 12 equal sections per bar in any meter.");
        snap.addActionListener(e->{snapDiv=(Integer)snap.getSelectedItem();piano.repaint();timeline.repaint();});
        velocity.addChangeListener(e->changeVelocity((Integer)velocity.getValue()));
        gm.addActionListener(e->{if(!updating&&track!=null)edit(()->track.program=((MidiInstrument)gm.getSelectedItem()).id(),"MIDI instrument changed");});
        lotro.addActionListener(e->{if(!updating&&track!=null)edit(()->track.lotro=((LotroInstrument)lotro.getSelectedItem()).name(),"LOTRO assignment changed");});
        bpm.addChangeListener(e->{if(!updating)edit(()->project.tempo(0,(Integer)bpm.getValue()),"Initial tempo changed");});
        bind("SPACE","transport",this::togglePlayback);
        bind("control Z","undo",this::undo);bind("control Y","redo",this::redo);bind("control S","save",()->save(false));
        bind("DELETE","delete",this::deleteNotesOrClip);bind("control C","copy",this::copyNotes);bind("control V","paste",this::pasteNotes);
        bind("control A","allNotes",this::selectAllNotes);bind("control shift C","copyClip",this::copyClip);bind("control shift V","pasteClip",this::pasteClip);bind("S","split",this::splitClip);bind("M","marker",this::addMarker);
        bind("","jumpPeak",this::jumpToPeak);bind("","addClip",this::addClip);bind("","addDrums",()->addTrack(true));bind("","markerList",this::markerDialog);bind("","tempoAtCursor",this::addTempo);bind("","projectMeter",this::changeMeter);bind("","stop",this::stopTransport);bind("","home",()->seek(0));bind("","quantize",this::quantize);
        bind("","chord",this::insertChord);bind("","transpose",this::transposeNotes);bind("","addTrack",()->addTrack(false));
        bind("","duplicateTrack",this::duplicateTrack);bind("","merge",this::mergeClip);bind("","duplicateClip",this::duplicateClip);
        bind("","exportMidi",()->export(false));bind("","exportAbc",()->export(true));bind("","open",this::openProject);
        bind("","saveAs",()->save(true));bind("","options",this::optionsDialog);
        gestureBind("placeNote","Roll — place note (Draw off)",StudioShortcut.name(options.placementKey)+"+Click",StudioShortcut.CLICK,"emptyRoll");
        gestureBind("marquee","Roll — drag-select (Draw on)","Shift+Drag",StudioShortcut.DRAG,"emptyRoll");
        gestureBind("marqueeAdd","Roll — add drag-selection","Ctrl+Shift+Drag",StudioShortcut.DRAG,"emptyRoll");
        gestureBind("selectNote","Roll — toggle note selection","Ctrl+Click",StudioShortcut.CLICK,"hitNote");
        boolean existingCycle=options.shortcuts.containsKey("cycleNote")||options.prefs.get("shortcut.cycleNote",null)!=null;
        gestureBind("cycleNote","Roll — cycle overlapping notes","Shift+Click",StudioShortcut.CLICK,"hitNote");
        gestureBind("selectClip","Arrangement — toggle clip selection","Ctrl+Click",StudioShortcut.CLICK,"clipSelect");
        gestureBind("rangeClip","Arrangement — select clip range","Shift+Click",StudioShortcut.CLICK,"clipSelect");
        gestureBind("copyDrag","Arrangement — copy clip while dragging","Ctrl+Drag",StudioShortcut.DRAG,"clip");
        gestureBind("timeRange","Arrangement ruler — select time range","Shift+Drag",StudioShortcut.DRAG,"ruler");
        gestureBind("slipDrag","Arrangement — slip notes within clip","Alt+Drag",StudioShortcut.DRAG,"clip");
        gestureBind("resizeDrag","Arrangement — resize nearer clip edge","Shift+Drag",StudioShortcut.DRAG,"clip");
        gestureBind("zoom","Timeline / roll — zoom","Ctrl+Wheel",StudioShortcut.WHEEL,"wheel");
        gestureBind("horizontalScroll","Timeline / roll — horizontal scroll","Shift+Wheel",StudioShortcut.WHEEL,"wheel");
        bindNavigation("Ctrl+Home","barStart","Previous / current bar start",0);
        bindNavigation("Ctrl+End","nextBar","Next bar start",1);
        bindNavigation("Ctrl+Left","back5Bars","Back 5 bars",-5);
        bindNavigation("Ctrl+Right","forward5Bars","Forward 5 bars",5);
        bindNavigation("Ctrl+Shift+Left","back10Bars","Back 10 bars",-10);
        bindNavigation("Ctrl+Shift+Right","forward10Bars","Forward 10 bars",10);
        // New default must never take precedence over a saved custom chord.
        if(!existingCycle){
            var proposed=StudioShortcut.parse(options.shortcuts.get("cycleNote"));
            for(var e:options.shortcuts.entrySet())if(!e.getKey().equals("cycleNote"))try{
                if(conflict("cycleNote",proposed,e.getKey(),StudioShortcut.parse(e.getValue()))!=null){options.shortcuts.put("cycleNote","");break;}
            }catch(IllegalArgumentException ignored){}
        }
        try{installShortcuts();}catch(IllegalArgumentException e){options.shortcuts.clear();options.shortcuts.putAll(shortcutDefaults);installShortcuts();}selectFirst();refreshAll();
        if(!GraphicsEnvironment.isHeadless()){uiTimer.start();configureAutosave();if(midiConnections.auto()&&!midiConnections.empty())SwingUtilities.invokeLater(this::restoreMidiConnections);}
        SwingUtilities.invokeLater(()->{applySidebar();layoutPanes();piano.fitPitch();piano.repaint();});
    }
    static void mainOnEdt(){mainOnEdt(new String[0]);}
    static void mainOnEdt(String[] args){
        com.digero.common.i18n.LocaleManager.init(true); com.digero.common.i18n.UIText.init();
        FlatDarkLaf.setup();
        UIManager.put("Panel.background",BG);UIManager.put("Component.arc",8);UIManager.put("Button.arc",8);
        UIManager.put("Component.focusColor",ACCENT);UIManager.put("ScrollBar.thumb",LINE);
        UIManager.put("SplitPane.background",LINE);
        StudioFrame studio=new StudioFrame();studio.initializeSoundfontPreview();JFrame frame=new JFrame("Composer");studio.window=frame;
        try{frame.setIconImages(StudioDesktop.icons());}catch(IOException ex){System.err.println("Composer icons: "+ex.getMessage());}
        frame.addWindowFocusListener(new WindowAdapter(){public void windowLostFocus(WindowEvent e){studio.placementHeld=false;studio.heldKeys.clear();}});
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);frame.setContentPane(studio);frame.setMinimumSize(new Dimension(940,640));
        frame.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent e){studio.closeStudio();}});
        frame.pack();Rectangle usable=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();frame.setSize(Math.min(frame.getWidth(),usable.width),Math.min(frame.getHeight(),usable.height));frame.setLocationRelativeTo(null);
        var saved=studio.layoutState.bounds;if(saved!=null){boolean fits=false;for(var device:GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()){Rectangle screen=device.getDefaultConfiguration().getBounds();Rectangle common=screen.intersection(saved);if(common.width>=160&&common.height>=100){fits=true;break;}}if(fits)frame.setBounds(saved);}
        if(studio.layoutState.maximized)frame.setExtendedState(Frame.MAXIMIZED_BOTH);
        frame.addComponentListener(new ComponentAdapter(){void remember(){if((frame.getExtendedState()&(Frame.MAXIMIZED_BOTH|Frame.ICONIFIED))==0)studio.layoutState.bounds=frame.getBounds();}
            public void componentMoved(ComponentEvent e){remember();}public void componentResized(ComponentEvent e){remember();}});
        studio.title();frame.setVisible(true);
        var pendingDesktopFiles=new ArrayDeque<Path>();boolean[] starting={true};
        // On macOS Finder and Dock may deliver documents through Desktop rather
        // than argv, including after the application has already started.
        try{
            if(Desktop.isDesktopSupported()&&Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE))
                Desktop.getDesktop().setOpenFileHandler(event->SwingUtilities.invokeLater(()->{
                    if(!frame.isDisplayable())return;
                    if(event.getFiles().size()!=1){studio.message("Open one project or music file at a time.");return;}
                    Path path=event.getFiles().getFirst().toPath().toAbsolutePath().normalize();
                    if(starting[0])pendingDesktopFiles.add(path);else studio.openExternalPath(path);
                }));
        }catch(UnsupportedOperationException|SecurityException ex){System.err.println("Desktop open handler unavailable: "+ex.getMessage());}
        SwingUtilities.invokeLater(()->{
            if(studio.options.recoveryOnStartup)studio.offerRecovery();
            try{
                Path path=StudioDesktop.launchPath(args);
                // Finder may also deliver the same initial path as an open event.
                // Keep initial launch one-document-at-a-time, after recovery.
                if(path==null)path=pendingDesktopFiles.pollFirst();
                if(path!=null){
                    Path initial=path;pendingDesktopFiles.removeIf(initial::equals);
                    studio.openExternalPath(path);
                }
                if(!pendingDesktopFiles.isEmpty())studio.message("Open one project or music file at a time.");
            }catch(Exception ex){studio.error(ex);}
            finally{pendingDesktopFiles.clear();starting[0]=false;}
            if(frame.isDisplayable())studio.offerSoundfontSetup();
        });
    }
    public static void main(String[] args){
        if(args.length==3&&args[0].equals("--package-check")){
            System.setProperty("java.awt.headless","true");
            try{StudioPackageProbe.run(Path.of(args[1]),Path.of(args[2]));}
            catch(Exception ex){ex.printStackTrace();System.exit(1);}
            return;
        }
        SwingUtilities.invokeLater(()->mainOnEdt(args));
    }
    private JButton btn(String label,Runnable action){
        JButton b=new JButton(label);b.setFocusable(false);b.addActionListener(e->action.run());return b;
    }
    private JToggleButton toggle(String label,boolean selected,java.util.function.Consumer<Boolean> action){
        JToggleButton b=new JToggleButton(label,selected);b.setFocusable(false);b.addActionListener(e->action.accept(b.isSelected()));return b;
    }
    private JScrollPane scrollTools(JPanel panel){
        JScrollPane pane=new JScrollPane(panel,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        pane.setBorder(null);pane.getHorizontalScrollBar().setUnitIncrement(36);
        // Always reserve room for a horizontal scrollbar on narrower windows.
        pane.setPreferredSize(new Dimension(200,panel.getPreferredSize().height+pane.getHorizontalScrollBar().getPreferredSize().height));
        return pane;
    }
    private JComponent makeInspector(){
        inspector.setMinimumSize(new Dimension(150,50));inspector.setPreferredSize(new Dimension(215,400));
        statsText.setEditable(false);statsText.setFocusable(false);statsText.setBackground(PANEL);statsText.setForeground(TEXT);
        statsText.setFont(statsText.getFont().deriveFont(12f));statsText.setBorder(new EmptyBorder(10,10,10,8));statsText.setLineWrap(true);statsText.setWrapStyleWord(true);
        inspector.addTab("Stats",new JScrollPane(statsText));
        JPanel fields=new JPanel();fields.setLayout(new BoxLayout(fields,BoxLayout.Y_AXIS));fields.setBorder(new EmptyBorder(12,10,12,10));
        for(var label:List.of("Title (T:)","Composer (C:)","Transcriber (Z:)")){
            JLabel l=new JLabel(label);l.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(l);
            JTextField f=label.startsWith("Title")?songTitle:label.startsWith("Composer")?songComposer:songTranscriber;
            f.setAlignmentX(Component.LEFT_ALIGNMENT);f.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));fields.add(f);fields.add(Box.createVerticalStrut(10));
            f.addActionListener(e->applySongInfo());
        }
        JButton apply=btn("Apply song info",this::applySongInfo);apply.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(apply);
        fields.add(Box.createVerticalStrut(10));JLabel hint=new JLabel("<html>Saved in Composer projects and written into exported ABC headers.</html>");hint.setForeground(DIM);hint.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(hint);fields.add(Box.createVerticalGlue());
        inspector.addTab("Song Info",fields);
        JPanel diag=new JPanel(new BorderLayout(3,3));diag.add(diagnosticFilter,BorderLayout.NORTH);diagnosticFilter.addActionListener(e->refreshDiagnosticList());
        diagnosticList.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){var issue=(StudioDiagnostics.Issue)v;var cell=(JLabel)super.getListCellRendererComponent(l,barBeat(issue.tick())+" — "+issue.description(),i,selected,focus);cell.setToolTipText(issue.description());return cell;}});
        diagnosticList.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)jumpIssue(diagnosticList.getSelectedValue());}});
        diag.add(new JScrollPane(diagnosticList));diag.add(btn("Go to warning",()->jumpIssue(diagnosticList.getSelectedValue())),BorderLayout.SOUTH);inspector.addTab("LOTRO",diag);
        MouseAdapter move=new MouseAdapter(){Point start;public void mousePressed(MouseEvent e){if(inspector.indexAtLocation(e.getX(),e.getY())>=0)start=e.getLocationOnScreen();}
            public void mouseReleased(MouseEvent e){if(start!=null&&start.distance(e.getLocationOnScreen())>20){Point p=SwingUtilities.convertPoint(inspector,e.getPoint(),StudioFrame.this);moveSidebar(p.x>getWidth()/2);}start=null;}};
        inspector.addMouseListener(move);return inspector;
    }
    private void applySongInfo(){
        String title=songTitle.getText().strip(),composer=songComposer.getText().strip(),transcriber=songTranscriber.getText().strip();
        if(title.isBlank()){message("Enter a song title.");return;}
        if(!title.equals(project.title)||!composer.equals(project.composer)||!transcriber.equals(project.transcriber))
            edit(()->{project.title=title;project.composer=composer;project.transcriber=transcriber;},"Song info updated.");
    }
    private void refreshPolyphony(){
        polyphony.clear();for(var t:project.tracks)polyphony.put(t.id,StudioStats.polyphony(t));
        refreshTotalPolyphony();
    }
    private void refreshTotalPolyphony(){
        totalPolyphony=StudioStats.audible(project);
        totalGraph.repaint();
    }
    private void refreshStats(){
        statsTrack=track;
        long notes=0,clips=0;int audible=0;
        for(var t:project.tracks){clips+=t.clips.size();if(project.audible(t))audible++;for(var c:t.clips)notes+=c.notes.size();}
        StringBuilder b=new StringBuilder("SONG\n\n").append(project.tracks.size()).append(" tracks (").append(audible).append(" audible)\n")
            .append(clips).append(" clips\n").append(notes).append(" notes\n").append(StudioStats.bars(project)).append(" bars\n")
            .append(StudioStats.time(project.secondsAt(project.songEnd()))).append(" duration\n").append(project.numerator).append('/').append(project.denominator).append(project.meterChanges.isEmpty()?" meter\n":" initial meter (+"+project.meterChanges.size()+" changes)\n");
        if(track!=null){var data=polyphony.get(track.id);var st=data==null?StudioStats.part(track):StudioStats.part(track,data.peak());b.append("\nSELECTED TRACK\n\n").append(project.trackNumber(track)).append(". ").append(track.name)
            .append("\n").append(track.instrument().friendlyName).append("\nMIDI port ").append(project.port(track)+1).append(", ch ").append(project.channel(track)+1)
            .append("\n").append(st.notes()).append(" notes • ").append(track.clips.size()).append(" clips\n");
            if(st.notes()>0)b.append("Range: ").append(pitchName(st.low())).append(" — ").append(pitchName(st.high()))
                .append("\nVelocity: ").append(st.minVelocity()).append("–").append(st.maxVelocity()).append(" (avg ").append(st.meanVelocity()).append(")")
                .append("\nPeak polyphony: ").append(st.polyphony()).append(" / 6\n");
            if(showDiagnostics)b.append("LOTRO flags: ").append(issues.stream().filter(i->track.id.equals(i.trackId())).count()).append("\n");
        }
        b.append("\nTOTAL POLYPHONY\n").append(totalPolyphony.peak()).append(" peak audible voices / 64").append("\n");
        statsText.setText(b.toString());statsText.setCaretPosition(0);
    }
    private JPanel tools(){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,7,5));p.setBackground(PANEL);return p;}
    private void menu(JMenu m,String text,Runnable action){
        JMenuItem i=new StudioMenuItems.Item(text);i.addActionListener(e->action.run());m.add(i);
        String id=switch(text){
            case "Open Composer project…"->"open";case "Save"->"save";case "Save as…"->"saveAs";case "Export MIDI…"->"exportMidi";case "Export LOTRO ABC…"->"exportAbc";
            case "Undo"->"undo";case "Redo"->"redo";case "Copy selected notes"->"copy";case "Paste notes at playhead"->"paste";case "Select all notes in clip"->"allNotes";case "Quantize selection / clip"->"quantize";
            case "Insert chord at cursor…"->"chord";case "Transpose notes…"->"transpose";case "Copy clip"->"copyClip";case "Paste clip at cursor"->"pasteClip";case "Merge with next clip"->"merge";case "Duplicate clip"->"duplicateClip";
            case "Split at cursor"->"split";case "Add LOTRO instrument…"->"addTrack";case "Duplicate selected track"->"duplicateTrack";case "Delete selected notes / clip"->"delete";case "Play / pause"->"transport";case "Stop"->"stop";case "Options…","Keyboard shortcuts"->"options";
            case "Previous / current bar start"->"barStart";case "Next bar start"->"nextBar";case "Back 5 bars"->"back5Bars";case "Forward 5 bars"->"forward5Bars";case "Back 10 bars"->"back10Bars";case "Forward 10 bars"->"forward10Bars";
            default->null;
        };
        if(id==null){id="menu."+m.getText()+"."+text.replaceAll("[^a-zA-Z0-9]","");bind("",id,action);shortcutLabels.put(id,m.getText()+" — "+text);}
        menuBindings.put(i,id);
        if(text.equals("Humanize notes…"))i.setToolTipText("Keep simultaneous attacks together by default. Independent timing can break chords; any timing changes can still create LOTRO timing warnings.");
    }
    private JMenuBar makeMenu(){
        JMenuBar bar=new JMenuBar();JMenu file=new JMenu("Project"),edit=new JMenu("Edit"),view=new JMenu("Workspace"),transport=new JMenu("Transport"),help=new JMenu("Help");
        menu(file,"New composition",()->newProject(false));menu(file,"Open Composer project…",this::openProject);file.add(recentProjectsMenu());menu(file,"Open example composition",()->newProject(true));
        file.addSeparator();menu(file,"Import MIDI / ABC…",this::importFile);menu(file,"Migrate Maestro MSX…",this::importMsx);menu(file,"Rename composition…",this::renameProject);
        file.addSeparator();menu(file,"Save",()->save(false));menu(file,"Save as…",()->save(true));menu(file,"Recover autosave…",this::recoverProject);menu(file,"Restore project backup…",this::restoreBackup);
        file.addSeparator();menu(file,"Export MIDI…",()->export(false));menu(file,"Export LOTRO ABC…",()->export(true));menu(file,"Render WAV…",this::renderWav);menu(file,"Preview in ABC Player",()->export(true,true));menu(file,"Configure ABC Player…",this::configureAbcPlayer);
        JMenu timing=new JMenu("ABC timing mode");ButtonGroup modes=new ButtonGroup();
        for(var mode:StudioOrganic.Mode.values()){JRadioButtonMenuItem item=new StudioMenuItems.Radio(mode.label,options.timing==mode);modes.add(item);timing.add(item);timingMenus.put(mode,item);menuBindings.put(item,"timing."+mode.name());bind("","timing."+mode.name(),item::doClick);shortcutLabels.put("timing."+mode.name(),"ABC timing — "+mode.label);item.addActionListener(e->{options.timing=mode;options.save();message("ABC timing: "+mode.label);});}
        file.add(timing);var flatten=new StudioMenuItems.Check("Convert tempo map for ABC export",options.flattenTempo);flatten.setToolTipText("Convert elapsed times to constant initial BPM in export snapshot; original tempo map stays unchanged");flatten.addActionListener(e->{options.flattenTempo=flatten.isSelected();options.save();});file.add(flatten);bind("","flattenTempo",flatten::doClick);menuBindings.put(flatten,"flattenTempo");shortcutLabels.put("flattenTempo","Project — Convert tempo map for ABC export");menu(file,"Exit",this::closeStudio);
        menu(edit,"Undo",this::undo);menu(edit,"Redo",this::redo);edit.addSeparator();menu(edit,"Copy selected notes",this::copyNotes);menu(edit,"Paste notes at playhead",this::pasteNotes);
        menu(edit,"Paste notes across original tracks",this::pasteNotesAcrossTracks);
        menu(edit,"Select all notes in clip",this::selectAllNotes);menu(edit,"Select current part notes",this::selectCurrentPartNotes);menu(edit,"Fit visible note pitches",()->{piano.fitVisiblePitches();piano.repaint();});menu(edit,"Select notes in time range",this::selectRangeNotes);
        menu(edit,"Quantize selection / clip",this::quantize);
        JMenu compose=new JMenu("Compose");
        menu(compose,"Insert chord at cursor…",this::insertChord);menu(compose,"Insert chord progression…",this::chordProgression);
        menu(compose,"Transpose notes…",this::transposeNotes);
        menu(compose,"Scale velocities…",this::scaleVelocities);menu(compose,"Velocity ramp…",this::velocityRamp);
        menu(compose,"Gate note lengths…",this::gateNotes);menu(compose,"Swing grid attacks…",this::swingNotes);
        menu(compose,"Humanize notes…",this::humanizeNotes);
        menu(compose,"Fit notes to LOTRO range",this::fitNotes);
        compose.addSeparator();menu(compose,"Scale guide…",this::scaleGuide);menu(compose,"Fit pitches to scale…",this::fitScale);
        menu(compose,"Save clip as phrase…",this::capturePhrase);menu(compose,"Save selected notes as phrase…",this::captureSelectedPhrase);menu(compose,"Phrase library…",this::phraseLibrary);
        menu(compose,"Import phrase…",this::importPhrase);menu(compose,"Repeat phrase at cursor…",this::repeatPhrase);menu(compose,"LOTRO diagnostics…",this::diagnosticDialog);
        JMenu clips=new JMenu("Clips");menu(clips,"Copy clip",this::copyClip);menu(clips,"Paste clip at cursor",this::pasteClip);
        menu(clips,"Merge with next clip",this::mergeClip);menu(clips,"Stretch clip…",this::stretchClip);menu(clips,"Duplicate clip",this::duplicateClip);menu(clips,"Split at cursor",this::splitClip);
        menu(clips,"Transpose clip…",()->{if(clip!=null)transposeDialog(List.of(clip),"clip");});menu(clips,"Slip clip…",this::slipClip);menu(clips,"Erase selected track time range…",this::eraseRange);
        clips.addSeparator();menu(clips,"Group selected clips…",this::groupClips);menu(clips,"Ungroup selected clips",this::ungroupClips);menu(clips,"Select clip group…",this::selectGroup);
        JMenu tracks=new JMenu("Tracks");menu(tracks,"Add LOTRO instrument…",()->addTrack(false));menu(tracks,"Duplicate selected track",this::duplicateTrack);menu(tracks,"Move track up",()->reorderTrack(-1));menu(tracks,"Move track down",()->reorderTrack(1));tracks.addSeparator();
        menu(tracks,"Transpose track…",()->{if(track!=null)transposeDialog(track.clips,"track");});menu(tracks,"Percussion mapping…",this::percussionMapping);tracks.addSeparator();menu(tracks,"Create mixer bus…",this::createBus);menu(tracks,"Assign track to bus…",()->{if(track!=null)assignBus(track);});menu(tracks,"Manage mixer buses…",this::manageBuses);tracks.addSeparator();menu(tracks,"Toggle selected track Level / REL",()->{if(track!=null)setRelativeMode(track,!relativeMode(track));});menu(tracks,"Toggle master Level / REL",()->setRelativeMode(null,!relativeMaster));menu(edit,"Delete selected notes / clip",this::deleteNotesOrClip);edit.addSeparator();menu(edit,"Options…",this::optionsDialog);
        menu(view,"Toggle arrangement",()->toggleSection(arrangement));menu(view,"Toggle piano roll",()->toggleSection(editor));menu(view,"Toggle mixer",()->toggleSection(console));
        menu(view,"Restore all panes",this::restorePanes);menu(view,"Move sidebar to other side",()->moveSidebar(!layoutState.right));
        JCheckBoxMenuItem side=new StudioMenuItems.Check("Show Stats / Song Info sidebar",layoutState.visible);sideMenu=side;
        side.addActionListener(e->{rememberLayout();layoutState.visible=side.isSelected();applySidebar();saveLayout();});view.add(side);
        menu(view,"Reset workspace layout",this::resetWorkspace);view.addSeparator();
        multiRollMenu.addActionListener(e->{setMultiTrackRoll(multiRollMenu.isSelected());saveViewOptions();});view.add(multiRollMenu);
        JCheckBoxMenuItem mutedGhosts=new StudioMenuItems.Check("Ghost muted / solo-excluded tracks in multi-view",ghostMutedTracks);
        mutedGhosts.addActionListener(e->{ghostMutedTracks=mutedGhosts.isSelected();refreshSelection();saveViewOptions();});view.add(mutedGhosts);
        JCheckBoxMenuItem range=new StudioMenuItems.Check("Show LOTRO playable range",showRange);range.addActionListener(e->{showRange=range.isSelected();piano.repaint();saveViewOptions();});view.add(range);
        JCheckBoxMenuItem ghosts=new StudioMenuItems.Check("Show other tracks as ghost notes",showGhosts);ghosts.addActionListener(e->{showGhosts=ghosts.isSelected();piano.repaint();saveViewOptions();});view.add(ghosts);
        var auditionToggle=new StudioMenuItems.Check("Audition individual notes while editing",options.audition);auditionToggle.addActionListener(e->{options.audition=auditionToggle.isSelected();if(!options.audition)audio.endPreview();options.save();});view.add(auditionToggle);
        bind("","auditionNotes",auditionToggle::doClick);menuBindings.put(auditionToggle,"auditionNotes");shortcutLabels.put("auditionNotes","Workspace — Audition individual notes");
        view.addSeparator();JCheckBoxMenuItem trackVel=new StudioMenuItems.Check("Show velocities in arrangement clips",showTrackVelocities);
        trackVel.setToolTipText("Switch all clip previews from mini-notes to note-on velocity bars");
        trackVel.addActionListener(e->{showTrackVelocities=trackVel.isSelected();timeline.repaint();saveViewOptions();});view.add(trackVel);
        JCheckBoxMenuItem trackPoly=new StudioMenuItems.Check("Show polyphony meters in track list",showTrackPolyphony);
        trackPoly.setToolTipText("Distinct written pitches sounding at the playhead; excludes sample ring-out");
        trackPoly.addActionListener(e->{showTrackPolyphony=trackPoly.isSelected();if(showTrackPolyphony)refreshPolyphony();headers.repaint();saveViewOptions();});view.add(trackPoly);
        JCheckBoxMenuItem warnings=new StudioMenuItems.Check("Show LOTRO timing / range diagnostics",showDiagnostics);
        warnings.addActionListener(e->{showDiagnostics=warnings.isSelected();refreshDiagnostics();refreshStats();timeline.repaint();saveViewOptions();});view.add(warnings);
        JCheckBoxMenuItem graph=new StudioMenuItems.Check("Show total polyphony graph",options.totalPolyphony);
        graph.addActionListener(e->{options.totalPolyphony=graph.isSelected();totalGraph.setVisible(options.totalPolyphony);arrBody.revalidate();options.save();});view.add(graph);workspaceChecks.put("graph",graph);
        for(var item:List.of(multiRollMenu,mutedGhosts,side,range,ghosts,trackVel,trackPoly,warnings,graph)){
            String id="view."+item.getText().replaceAll("[^a-zA-Z0-9]","");bind("",id,item::doClick);menuBindings.put(item,id);shortcutLabels.put(id,"Workspace — "+item.getText());
        }
        menu(transport,"Play / pause",this::togglePlayback);menu(transport,"Stop",this::stopTransport);menu(transport,"Go to start",()->seek(0));
        transport.addSeparator();menu(transport,"Previous / current bar start",()->navigateBars(0));menu(transport,"Next bar start",()->navigateBars(1));menu(transport,"Back 5 bars",()->navigateBars(-5));menu(transport,"Forward 5 bars",()->navigateBars(5));menu(transport,"Back 10 bars",()->navigateBars(-10));menu(transport,"Forward 10 bars",()->navigateBars(10));menu(transport,"Previous marker",()->navigateMarker(-1));menu(transport,"Next marker",()->navigateMarker(1));transport.addSeparator();menu(transport,"Toggle clip loop",()->setLoop(!loop));menu(transport,"Toggle punch recording",()->setPunch(!punchEnabled));
        JMenu writeModes=new JMenu("Automation mode");for(var mode:StudioAutomationWrite.Mode.values())menu(writeModes,mode.label,()->setAutomationMode(mode));transport.add(writeModes);menu(transport,"MIDI surface layers…",this::surfaceLayersDialog);
        JCheckBoxMenuItem click=new StudioMenuItems.Check("Metronome during playback",metronome);
        click.addActionListener(e->{metronome=click.isSelected();if(playing&&!recording){pauseTransport();playTransport();}});transport.add(click);bind("","metronome",click::doClick);menuBindings.put(click,"metronome");

        menu(transport,"Count-in (0–2 bars)…",()->{Integer n=integerPrompt("Count-in","Bars before playback (0 = off).",countInBars,0,2);if(n!=null){cancelCountIn();countInBars=n;}});transport.addSeparator();menu(transport,"Tempo map…",this::tempoMapDialog);menu(transport,"Meter map…",this::meterMapDialog);menu(transport,"Set time range…",this::rangeDialog);menu(transport,"Clear time range",()->{timeRange=null;punchEnabled=false;timeline.repaint();piano.repaint();syncMidiFeedback();message("Time range cleared.");});
        transport.addSeparator();menu(transport,"Recording settings…",this::recordingSettings);menu(transport,"Connect MIDI keyboard…",this::connectInput);menu(transport,"MIDI control surfaces…",this::surfaceDialog);menu(transport,"Manage saved surfaces…",this::savedSurfacesDialog);menu(transport,"MIDI surface profiles…",this::midiProfilesDialog);menu(transport,"MIDI learn…",this::midiLearnDialog);menu(transport,"Export surface configuration…",()->surfaceConfig(false));menu(transport,"Import surface configuration…",()->surfaceConfig(true));
        menu(transport,"Previous surface bank",()->stepSurfaceBank(-1,true));menu(transport,"Next surface bank",()->stepSurfaceBank(1,true));
        menu(transport,"Restore saved MIDI connections",this::restoreMidiConnections);
        var autoMidi=new StudioMenuItems.Check("Restore MIDI connections at startup",midiConnections.auto());autoMidi.addActionListener(e->midiConnections.auto(autoMidi.isSelected()));transport.add(autoMidi);menu(transport,"MIDI display labels…",this::midiDisplayDialog);menu(transport,"MIDI monitor…",this::midiMonitorDialog);menu(transport,"Disconnect all MIDI inputs",this::disconnectMidi);
        transport.addSeparator();menu(transport,"Use installed LOTRO SoundFont",this::selectInstalledSoundfont);
        menu(transport,"Set up LOTRO SoundFont…",()->setupSoundfont(false));
        var pcmModes=new JMenu("Audio output / meters");var pcmGroup=new ButtonGroup();
        String[] audioModes={"Normal MIDI (velocity meters)","PCM master stereo meters","PCM per-track + master meters"};
        for(int i=0;i<audioModes.length;i++){final int mode=i;var item=new StudioMenuItems.Radio(audioModes[i],i==(!options.pcmMonitor?0:options.perTrackPcm?2:1));pcmGroup.add(item);pcmModes.add(item);
            item.addActionListener(e->{stopTransport();options.pcmMonitor=mode>0;options.perTrackPcm=mode==2;audio.usePcm(options.pcmMonitor,options.perTrackPcm);options.save();rebuildMixer();});
            String id="pcmMode"+i;bind("",id,item::doClick);menuBindings.put(item,id);shortcutLabels.put(id,"Transport — "+audioModes[i]);}
        transport.add(pcmModes);
        menu(transport,"Release idle audio resources",()->{
            if(playing||recording||recordArming||countInTimer!=null){message("Stop playback and recording before releasing audio resources.");return;}
            audio.releasePlayback();message("Audio resources released. SoundFont samples will reload when needed.");
        });
        menu(transport,"Use custom LOTRO SoundFont…",this::chooseSoundfont);menu(transport,"Use default GM synth",()->selectGeneralMidi(true));
        menu(help,"User manual (PDF)",this::openManual);help.addSeparator();menu(help,"About Composer",this::aboutComposer);
        for(JMenu m:List.of(file,edit,compose,clips,tracks,view,transport,help))bar.add(m);return bar;
    }
    void openManual(){
        try(var in=StudioFrame.class.getResourceAsStream("/docs/Composer-User-Manual.pdf")){
            if(in==null)throw new java.io.IOException("User manual missing from this build.");
            Path temp=Files.createTempFile("Composer-User-Manual-",".pdf");temp.toFile().deleteOnExit();Files.copy(in,temp,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            if(!Desktop.isDesktopSupported()||!Desktop.getDesktop().isSupported(Desktop.Action.OPEN)){message("User manual: "+temp);JOptionPane.showMessageDialog(this,"Open this PDF in your viewer:\n"+temp);return;}
            Desktop.getDesktop().open(temp.toFile());
        }catch(Exception ex){error(ex);}
    }
    void aboutComposer(){
        String version=StudioFrame.class.getPackage().getImplementationVersion();if(version==null)version="0.15.0 (development)";
        JPanel panel=new JPanel(new BorderLayout(12,10));JLabel heading=new JLabel("COMPOSER  •  "+version);heading.setForeground(ACCENT);heading.setFont(heading.getFont().deriveFont(Font.BOLD,20f));panel.add(heading,BorderLayout.NORTH);
        var info=new JTextArea("Composition-first MIDI / LOTRO ABC workstation\n\nProject author: Sinduriel of Sting\n\nMaestro and ABC Player: Digero of Landroval\nMaintained and developed by Aifel of Meriadoc and Elamond of Peregrin\nAdditional contributors: Asgloin of Meriadoc and Karloman\n\nMaestro engine: MIT License (Ben Howell, 2013)\nLOTRO instrument names and samples: Standing Stone Games\nJava "+System.getProperty("java.version"));info.setEditable(false);info.setOpaque(false);info.setFont(heading.getFont().deriveFont(Font.PLAIN,12f));panel.add(info);
        String url="https://github.com/avalkon/composer";var link=new JButton(url);link.setToolTipText("Open public production repository");link.addActionListener(e->{try{if(!Desktop.isDesktopSupported()||!Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))throw new java.io.IOException("Browser unavailable");Desktop.getDesktop().browse(java.net.URI.create(url));}catch(Exception ex){JOptionPane.showMessageDialog(panel,url);}});panel.add(link,BorderLayout.SOUTH);JOptionPane.showMessageDialog(this,panel,"About Composer",JOptionPane.PLAIN_MESSAGE);
    }
    private JComponent makeTop(){
        JPanel root=new JPanel(new BorderLayout());root.setBackground(BG);
        JPanel brand=new JPanel(new BorderLayout());brand.setBackground(BG);brand.setBorder(new EmptyBorder(9,14,9,12));
        JLabel name=new JLabel("COMPOSER");name.setFont(name.getFont().deriveFont(Font.BOLD,20));name.setForeground(ACCENT);brand.add(name,BorderLayout.NORTH);
        projectName.setForeground(DIM);projectName.setFont(projectName.getFont().deriveFont(11f));brand.add(projectName,BorderLayout.SOUTH);root.add(brand,BorderLayout.WEST);
        JPanel actions=tools();actions.setBackground(BG);
        actions.add(btn("Home",()->seek(0)));play.setPreferredSize(new Dimension(82,28));play.setFocusable(false);play.addActionListener(e->togglePlayback());actions.add(play);
        stop.setFocusable(false);stop.addActionListener(e->stopTransport());actions.add(stop);
        record.setPreferredSize(new Dimension(105,28));record.setForeground(new Color(0xf08494));record.setFocusable(false);record.addActionListener(e->{if(recording||recordArming)stopTransport();else startRecording();});actions.add(record);
        followToggle.setFocusable(false);followToggle.setToolTipText("Follow playhead during playback");followToggle.addActionListener(e->saveViewOptions());actions.add(followToggle);bind("","follow",followToggle::doClick);
        loopButton=toggle("Loop clip",false,this::setLoop);actions.add(loopButton);
        position.setFont(new Font(Font.MONOSPACED,Font.BOLD,19));position.setForeground(ACCENT);time.setForeground(DIM);
        JPanel pos=new JPanel(new GridLayout(2,1));pos.setBackground(BG);pos.add(position);pos.add(time);pos.setBorder(new EmptyBorder(0,12,0,12));actions.add(pos);
        actions.add(new JLabel("BPM"));bpm.setPreferredSize(new Dimension(68,29));actions.add(bpm);
        actions.add(btn("Tempo @ cursor",this::addTempo));actions.add(btn("Meter",this::changeMeter));actions.add(meterLabel);
        actions.add(btn("MIDI in",this::connectInput));root.add(scrollTools(actions),BorderLayout.CENTER);
        return root;
    }
    private JPanel makeArrangeTools(){
        JPanel p=tools();p.add(btn("+ Track",()->addTrack(false)));p.add(btn("+ Drums",()->addTrack(true)));p.add(btn("+ Clip",this::addClip));
        p.add(btn("Split",this::splitClip));p.add(btn("Duplicate",this::duplicateClip));p.add(btn("Merge",this::mergeClip));p.add(btn("+ Marker",this::addMarker));p.add(btn("Markers…",this::markerDialog));
        p.add(new JLabel("Snap"));p.add(snap);p.add(btn("−",()->zoomTimeline(.8)));p.add(btn("+",()->zoomTimeline(1.25)));return p;
    }
    private JPanel makeEditTools(){
        JPanel p=tools();((FlowLayout)p.getLayout()).setHgap(5);allNotesToggle.setPreferredSize(new Dimension(108,28));allNotesToggle.setFocusable(false);allNotesToggle.setToolTipText("Switch between current clip/part and overlapping tracks");
        allNotesToggle.addActionListener(e->{setMultiTrackRoll(allNotesToggle.isSelected());saveViewOptions();});p.add(allNotesToggle);rollPartsButton.setToolTipText("Choose editable, ghost or hidden overlapping tracks");rollPartsButton.setFocusable(false);rollPartsButton.addActionListener(e->rollPartsDialog());p.add(rollPartsButton);JToggleButton drawButton=toggle("Draw",true,v->draw=v);p.add(drawButton);bind("","draw",drawButton::doClick);p.add(btn("Quantize",this::quantize));p.add(btn("Chord…",this::insertChord));
        velocity.setToolTipText("Selected note velocity (1–127)");velocity.setPreferredSize(new Dimension(69,28));p.add(velocity);noteInfo.setPreferredSize(new Dimension(112,28));p.add(noteInfo);
        p.add(btn("Zoom −",()->zoomPiano(.8)));p.add(btn("Zoom +",()->zoomPiano(1.25)));
        p.add(new JLabel("GM"));gm.setPreferredSize(new Dimension(132,27));p.add(gm);
        p.add(new JLabel("LOTRO"));lotro.setPreferredSize(new Dimension(142,27));p.add(lotro);
        automationToggle.setFocusable(false);automationToggle.setPreferredSize(new Dimension(108,28));automationToggle.setSelected(options.automationControls);
        automationToggle.addActionListener(e->setAutomationControls(automationToggle.isSelected()));
        p.add(automationToggle);bind("","automationControls",automationToggle::doClick);
        automationTools.setOpaque(false);p.add(automationTools);
        automationTools.add(lane);lane.setToolTipText("Velocity or controller lane: click to add a point, drag to change time/value, right-click to remove");lane.addActionListener(e->{if((playing&&automationWriteMode!=StudioAutomationWrite.Mode.READ||midiFeedback.anyTouched()&&!automationLayers.isEmpty())&&lane.getSelectedIndex()!=laneMode){lane.setSelectedIndex(laneMode);return;}piano.cancelAutomationDrag();laneMode=lane.getSelectedIndex();if(laneMode>0&&!automationToggle.isSelected())setAutomationControls(true);refreshSelection();syncMidiFeedback();updateMidiStatus();});
        controllerTrack.setPreferredSize(new Dimension(145,28));
        controllerTrack.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
            var label=(JLabel)super.getListCellRendererComponent(list,value,index,selected,focus);
            if(value instanceof RollPart part)project.tracks.stream().filter(t->t.id.equals(part.id())).findFirst().ifPresent(t->label.setForeground(trackColor(t)));
            return label;
        }});
        controllerTrack.setToolTipText("Automation edit target (other curves are references). Does not change arrangement selection or MIDI surface banks.");
        controllerTrack.addActionListener(e->{if(!updating&&controllerTrack.getSelectedItem() instanceof RollPart part){piano.cancelAutomationDrag();rollScope.controllerTarget=part.id();refreshSelection();}});
        automationTools.add(controllerTrack);automationCurve.setPreferredSize(new Dimension(105,28));automationCurve.setToolTipText("Interpolation of the selected automation target");automationCurve.addActionListener(e->{var t=controllerTarget();if(!updating&&t!=null&&laneMode>0){int cc=piano.automationCC();var mode=(StudioAutomation.Curve)automationCurve.getSelectedItem();if(t.curve(cc)!=mode)edit(()->t.curve(cc,mode),"Automation interpolation changed.");}});automationTools.add(automationCurve);
        automationMode.setToolTipText("Surface automation during playback: Read = follow, Write = overwrite mapped lanes, Touch = until release, Latch = until stop. Curve-following motors pause during writes; Extender motors remain silent until stop. Stop playback to change mode.");
        automationMode.addActionListener(e->setAutomationMode((StudioAutomationWrite.Mode)automationMode.getSelectedItem()));
        automationTools.add(new JLabel("Auto"));automationTools.add(automationMode);surfaceLayersButton.setPreferredSize(new Dimension(105,28));surfaceLayersButton.setFocusable(false);surfaceLayersButton.addActionListener(e->surfaceLayersDialog());automationTools.add(surfaceLayersButton);
        automationTools.setVisible(automationToggle.isSelected());refreshSurfaceLayerIndicator();return p;
    }
    void setAutomationControls(boolean show){
        automationToggle.setSelected(show);automationTools.setVisible(show);options.automationControls=show;
        piano.cancelAutomationDrag();automationTools.getParent().revalidate();automationTools.getParent().repaint();piano.repaint();refreshSurfaceLayerIndicator();
        if(!GraphicsEnvironment.isHeadless()){
            options.save();
            // A narrower workspace may scroll horizontally. Reveal the newly
            // expanded group together with its toggle, rather than hiding the
            // controls beyond the right edge after the user clicks.
            if(show)SwingUtilities.invokeLater(()->{
                if(!automationToggle.isSelected())return;
                var toolbar=(JComponent)automationTools.getParent();
                toolbar.scrollRectToVisible(automationToggle.getBounds().union(automationTools.getBounds()));
            });
        }
    }
    int displayLaneMode(){return automationToggle.isSelected()?laneMode:0;}
    final class Section extends JPanel{
        final String id;final JPanel body,head;final JButton collapse;boolean minimized;
        Section(String id,String title,JPanel body){
            super(new BorderLayout());this.id=id;this.body=body;setBackground(BG);setMinimumSize(new Dimension(60,34));
            head=new JPanel(new BorderLayout(12,0));head.setBackground(new Color(0x263746));head.setBorder(new EmptyBorder(3,11,3,5));
            JLabel name=new JLabel(title);name.setForeground(TEXT);name.setFont(name.getFont().deriveFont(Font.BOLD,12));head.add(name,BorderLayout.WEST);
            if(id.equals("roll")){clipInfo.setForeground(DIM);head.add(clipInfo,BorderLayout.CENTER);}
            collapse=btn("−",()->toggleSection(this));collapse.setPreferredSize(new Dimension(35,25));head.add(collapse,BorderLayout.EAST);add(head,BorderLayout.NORTH);add(body);
            MouseAdapter handle=new MouseAdapter(){
                Point start;
                public void mousePressed(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e))start=e.getLocationOnScreen();}
                public void mouseDragged(MouseEvent e){if(start!=null&&start.distance(e.getLocationOnScreen())>8)head.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));}
                public void mouseReleased(MouseEvent e){
                    if(start!=null&&start.distance(e.getLocationOnScreen())>8){Point p=SwingUtilities.convertPoint(e.getComponent(),e.getPoint(),workspace);for(var section:orderedSections()){if(section==Section.this)continue;Rectangle r=SwingUtilities.convertRectangle(section.getParent(),section.getBounds(),workspace);if(r.contains(p)){reorderPane(id,section.id);break;}}}
                    start=null;head.setCursor(Cursor.getDefaultCursor());
                }
            };for(var c:id.equals("roll")?List.of(head,name,clipInfo):List.of(head,name)){c.addMouseListener(handle);c.addMouseMotionListener(handle);c.setToolTipText("Drag pane header to reorder");}
        }
        void collapse(boolean value){minimized=value;body.setVisible(!value);collapse.setText(value?"+":"−");revalidate();}
    }
    Section section(String id){return switch(id){case "tracks"->arrangement;case "roll"->editor;default->console;};}
    List<Section> orderedSections(){return layoutState.order.stream().map(this::section).toList();}
    void rememberLayout(){
        if(restoringLayout)return;
        if(inspector.isVisible()&&inspector.getWidth()>=150)layoutState.sidebarWidth=inspector.getWidth();
        layoutState.tab=inspector.getSelectedIndex();layoutState.snap=snapDiv;layoutState.trackZoom=timelineBarWidth;layoutState.rollZoom=rollBeatWidth;layoutState.noteHeight=piano.NOTE_H;
    }
    void saveLayout(){
        if(GraphicsEnvironment.isHeadless()||restoringLayout)return;
        layoutState.folded.clear();for(var s:orderedSections())if(s.minimized)layoutState.folded.add(s.id);
        if(window!=null){layoutState.maximized=(window.getExtendedState()&Frame.MAXIMIZED_BOTH)==Frame.MAXIMIZED_BOTH;if(!layoutState.maximized&&(window.getExtendedState()&Frame.ICONIFIED)==0)layoutState.bounds=window.getBounds();}
        layoutState.save();
    }
    void applyWorkspaceOrder(){
        restoringLayout=true;try{
            var sections=orderedSections();
            for(var section:sections)section.collapse(layoutState.folded.contains(section.id));
            workspace.arrange(sections);
        }finally{restoringLayout=false;}
    }
    void reorderPane(String from,String to){rememberLayout();layoutState.folded.clear();for(var s:orderedSections())if(s.minimized)layoutState.folded.add(s.id);layoutState.move(from,to);applyWorkspaceOrder();layoutPanes();saveLayout();}
    void applySidebar(){
        restoringLayout=true;try{
            inspectorSplit.setLeftComponent(null);inspectorSplit.setRightComponent(null);
            if(layoutState.right){inspectorSplit.setLeftComponent(workspace);inspectorSplit.setRightComponent(inspector);inspectorSplit.setResizeWeight(1);}
            else{inspectorSplit.setLeftComponent(inspector);inspectorSplit.setRightComponent(workspace);inspectorSplit.setResizeWeight(0);}
            inspector.setVisible(layoutState.visible);inspectorSplit.setDividerSize(layoutState.visible?6:0);
            if(sideMenu!=null)sideMenu.setSelected(layoutState.visible);
            if(inspector.getTabCount()>layoutState.tab)inspector.setSelectedIndex(layoutState.tab);
            int total=inspectorSplit.getWidth();inspectorSplit.setDividerLocation(layoutState.right?Math.max(0,total-(layoutState.visible?layoutState.sidebarWidth+6:0)):(layoutState.visible?layoutState.sidebarWidth:0));
        }finally{restoringLayout=false;}
    }
    void moveSidebar(boolean right){rememberLayout();layoutState.right=right;applySidebar();saveLayout();}
    private void toggleSection(Section s){rememberLayout();s.collapse(!s.minimized);layoutPanes();saveLayout();}
    private void restorePanes(){rememberLayout();for(Section s:orderedSections())s.collapse(false);layoutPanes();saveLayout();}
    private void resetWorkspace(){
        layoutState.order.clear();layoutState.order.addAll(List.of("tracks","roll","mixer"));layoutState.folded.clear();layoutState.weights.putAll(Map.of("tracks",.36,"roll",.3264,"mixer",.3136));layoutState.right=false;layoutState.visible=true;layoutState.sidebarWidth=215;applyWorkspaceOrder();applySidebar();layoutPanes();saveLayout();
    }
    void layoutPanes(){
        workspace.revalidate();workspace.doLayout();workspace.repaint();revalidate();
    }
    private void bindNavigation(String key,String id,String label,int bars){
        // Do not steal an existing customized combination on upgrade.
        if(options.prefs.get("shortcut."+id,null)==null){
            var chord=StudioShortcut.parse(key);boolean occupied=false;
            for(var e:options.shortcuts.entrySet())try{
                if(conflict(id,chord,e.getKey(),StudioShortcut.parse(e.getValue()))!=null){occupied=true;break;}
            }catch(IllegalArgumentException ignored){}
            if(occupied)options.shortcuts.put(id,"");
        }
        bind(key,id,()->navigateBars(bars));shortcutLabels.put(id,"Transport — "+label);
    }
    private void bind(String key,String name,Runnable fn){
        shortcutDefaults.put(name,key);shortcutLabels.put(name,switch(name){
            case "transport"->"Play / pause";case "allNotes"->"Select all notes";case "copyClip"->"Copy clip";case "pasteClip"->"Paste clip";
            case "split"->"Split clip";case "marker"->"Add marker";default->Character.toUpperCase(name.charAt(0))+name.substring(1);});
        String configured=options.shortcut(name,key);KeyStroke stroke=StudioOptions.stroke(configured);
        if(stroke!=null)getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke,name);
        getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){if(!(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof javax.swing.text.JTextComponent))fn.run();}});
    }
    private void bindPlacement(){
        var map=getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        getActionMap().put("placePressed",new AbstractAction(){public void actionPerformed(ActionEvent e){placementHeld=true;}});
        getActionMap().put("placeReleased",new AbstractAction(){public void actionPerformed(ActionEvent e){placementHeld=false;}});
    }
    private void installShortcuts(){
        var parsed=parsedShortcuts(options.shortcuts);
        var map=getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);map.clear();chords.clear();chords.putAll(parsed);
        for(var e:chords.entrySet()){KeyStroke k=e.getValue().stroke();if(k!=null)map.put(k,e.getKey());}
        placementHeld=false;heldKeys.clear();bindPlacement();
        for(var entry:menuBindings.entrySet()){var chord=chords.get(entry.getValue());String full=chord==null?"":chord.text();entry.getKey().putClientProperty(StudioMenuItems.SHORTCUT,abbreviateShortcut(full));entry.getKey().revalidate();entry.getKey().repaint();}
    }
    static String abbreviateShortcut(String text){return text.length()>24?text.substring(0,21)+"…":text;}
    private void saveViewOptions(){
        options.range=showRange;options.ghosts=showGhosts;options.mutedGhosts=ghostMutedTracks;options.multi=multiTrackRoll;
        options.follow=followToggle.isSelected();options.trackVel=showTrackVelocities;options.trackPoly=showTrackPolyphony;options.diagnostics=showDiagnostics;if(!GraphicsEnvironment.isHeadless())options.save();
    }
    static void setShortcutButton(JButton button,String value){String text=value==null?"":value.strip();try{var chord=StudioShortcut.parse(text);if(chord!=null)text=chord.text();}catch(IllegalArgumentException ignored){}button.setText(text.isBlank()?"Unassigned":abbreviateShortcut(text));button.setToolTipText(text.isBlank()?"Click to assign":text+" — click to edit");}
    static final class ShortcutRows extends JPanel implements Scrollable{
        public Dimension getPreferredScrollableViewportSize(){return new Dimension(690,420);}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 32;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(32,r.height-32);}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
    }
    private void optionsDialog(){
        JTabbedPane tabs=new JTabbedPane();JPanel general=new JPanel(new GridLayout(0,1,5,6));general.setBorder(new EmptyBorder(10,10,10,10));
        JSpinner peak=new JSpinner(new SpinnerNumberModel(options.peakMillis,0,10000,100));
        JPanel peakRow=new JPanel(new FlowLayout(FlowLayout.LEFT));peakRow.add(new JLabel("Velocity peak hold (ms, 0 = off)"));peakRow.add(peak);general.add(peakRow);
        JCheckBox held=new JCheckBox("Hold last attack velocity while at least one note is sustained",options.holdSustain);general.add(held);
        JCheckBox edges=new JCheckBox("Auto-scroll during note, selection and clip drags",options.edgeScroll);general.add(edges);
        JCheckBox showGraph=new JCheckBox("Show total polyphony graph",options.totalPolyphony);general.add(showGraph);
        JComboBox<StudioOrganic.Mode> timing=new JComboBox<>(StudioOrganic.Mode.values());timing.setSelectedItem(options.timing);
        JPanel timingRow=new JPanel(new FlowLayout(FlowLayout.LEFT));timingRow.add(new JLabel("Default ABC timing"));timingRow.add(timing);general.add(timingRow);
        tabs.addTab("Editing & meters",general);
        var autosaveInterval=new JSpinner(new SpinnerNumberModel(options.autosaveSeconds,0,3600,15));var backups=new JSpinner(new SpinnerNumberModel(options.backupCount,0,20,1));var startupRecovery=new JCheckBox("Offer unsaved recovery snapshots at startup",options.recoveryOnStartup);
        JPanel saving=new JPanel();saving.setLayout(new BoxLayout(saving,BoxLayout.Y_AXIS));saving.setBorder(new EmptyBorder(12,12,12,12));
        JPanel intervalRow=new JPanel(new FlowLayout(FlowLayout.LEFT));intervalRow.add(new JLabel("Autosave interval (seconds; 0 = off)"));intervalRow.add(autosaveInterval);intervalRow.setAlignmentX(Component.LEFT_ALIGNMENT);saving.add(intervalRow);
        JPanel backupsRow=new JPanel(new FlowLayout(FlowLayout.LEFT));backupsRow.add(new JLabel("Previous project versions to keep (0 = off)"));backupsRow.add(backups);backupsRow.setAlignmentX(Component.LEFT_ALIGNMENT);saving.add(backupsRow);
        startupRecovery.setAlignmentX(Component.LEFT_ALIGNMENT);saving.add(startupRecovery);saving.add(Box.createVerticalStrut(12));
        JLabel instructions=new JLabel("<html>Autosaves are separate recovery snapshots, not overwrites of your project.<br>Backups are stored next to the project in a .cmpsr.backups folder.<br>Recover autosave and Restore project backup both open an unsaved copy.</html>");instructions.setAlignmentX(Component.LEFT_ALIGNMENT);saving.add(instructions);saving.add(Box.createVerticalGlue());tabs.addTab("Saving & recovery",saving);
        JPanel shortcutPanel=new JPanel(new BorderLayout());ShortcutRows rows=new ShortcutRows();rows.setLayout(new GridBagLayout());rows.setBorder(new EmptyBorder(8,8,8,8));
        Map<String,String> values=new LinkedHashMap<>();Map<String,JButton> buttons=new LinkedHashMap<>();int row=0;
        for(var e:shortcutDefaults.entrySet()){
            String id=e.getKey();String value=options.shortcuts.getOrDefault(id,e.getValue());values.put(id,value);
            JLabel label=new JLabel(shortcutLabels.get(id));label.setToolTipText(shortcutLabels.get(id));GridBagConstraints lc=new GridBagConstraints();lc.gridx=0;lc.gridy=row;lc.weightx=1;lc.fill=GridBagConstraints.HORIZONTAL;lc.anchor=GridBagConstraints.WEST;lc.insets=new Insets(2,4,2,8);rows.add(label,lc);
            JButton capture=btn("",()->{});for(var l:capture.getActionListeners())capture.removeActionListener(l);
            capture.setPreferredSize(new Dimension(175,28));capture.setMaximumSize(new Dimension(175,28));buttons.put(id,capture);setShortcutButton(capture,value);
            capture.addActionListener(a->{String updated=StudioShortcutCapture.capture(capture,values.get(id),gestureKinds.get(id));values.put(id,updated);setShortcutButton(capture,updated);});
            GridBagConstraints bc=new GridBagConstraints();bc.gridx=1;bc.gridy=row++;bc.insets=new Insets(2,0,2,4);bc.anchor=GridBagConstraints.EAST;rows.add(capture,bc);
        }
        GridBagConstraints spacer=new GridBagConstraints();spacer.gridy=row;spacer.weighty=1;rows.add(Box.createVerticalGlue(),spacer);
        shortcutPanel.add(new JLabel("Click a shortcut to capture or type a new combination."),BorderLayout.NORTH);
        JScrollPane scroll=new JScrollPane(rows,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);scroll.getVerticalScrollBar().setUnitIncrement(32);scroll.getVerticalScrollBar().setBlockIncrement(224);shortcutPanel.add(scroll);
        shortcutPanel.add(btn("Restore default shortcuts",()->{values.clear();values.putAll(shortcutDefaults);buttons.forEach((k,b)->setShortcutButton(b,values.get(k)));}),BorderLayout.SOUTH);tabs.addTab("Shortcuts",shortcutPanel);
        tabs.setPreferredSize(new Dimension(740,510));
        while(JOptionPane.showConfirmDialog(this,tabs,"Composer options",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION){
            LinkedHashMap<String,String> keys=new LinkedHashMap<>(values);
            try{
                var parsed=parsedShortcuts(keys);var ids=new ArrayList<>(parsed.keySet());boolean canceled=false;
                outer:for(int i=0;i<ids.size();i++)for(int j=i+1;j<ids.size();j++){
                    String a=ids.get(i),b=ids.get(j);if(keys.get(a).isBlank()||keys.get(b).isBlank())continue;
                    String why=conflict(a,parsed.get(a),b,parsed.get(b));if(why==null)continue;
                    Object[] choices={"Keep "+shortcutLabels.get(a),"Keep "+shortcutLabels.get(b),"Cancel / edit"};
                    int keep=JOptionPane.showOptionDialog(this,why+": "+parsed.get(a).text()+" / "+parsed.get(b).text(),"Shortcut conflict",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,choices,choices[2]);
                    if(keep<0||keep==2){canceled=true;break outer;}String remove=keep==0?b:a;keys.put(remove,"");values.put(remove,"");setShortcutButton(buttons.get(remove),"");
                }
                if(canceled)continue;
            }catch(IllegalArgumentException ex){JOptionPane.showMessageDialog(this,ex.getMessage(),"Invalid shortcut",JOptionPane.WARNING_MESSAGE);continue;}
            try{autosaveInterval.commitEdit();backups.commitEdit();}catch(java.text.ParseException ex){JOptionPane.showMessageDialog(this,"Invalid save or backup setting.");continue;}
            options.autosaveSeconds=(Integer)autosaveInterval.getValue();options.backupCount=(Integer)backups.getValue();options.recoveryOnStartup=startupRecovery.isSelected();configureAutosave();
            options.shortcuts.clear();options.shortcuts.putAll(keys);options.peakMillis=(Integer)peak.getValue();
            options.holdSustain=held.isSelected();options.edgeScroll=edges.isSelected();options.totalPolyphony=showGraph.isSelected();options.timing=(StudioOrganic.Mode)timing.getSelectedItem();timingMenus.get(options.timing).setSelected(true);
            installShortcuts();options.save();totalGraph.setVisible(options.totalPolyphony);workspaceChecks.get("graph").setSelected(options.totalPolyphony);refreshPolyphony();refreshStats();arrBody.revalidate();message("Options saved.");return;
        }
    }
    private void message(String s){status.setText(s);}
    private void error(Throwable e){JOptionPane.showMessageDialog(this,e.getMessage()==null?e.toString():e.getMessage(),"Composer",JOptionPane.ERROR_MESSAGE);message("Operation failed.");}
    private void resetMidiGesture(){lastLearnEdit=0;lastLearnSource=null;midiVelocityGesture=null;midiVelocityTrack=null;}
    private void clearMidiInputState(String port){
        midiFaderAddresses.keySet().removeIf(s->s.port().equals(port));pendingTouchReleases.keySet().removeIf(s->s.port().equals(port));automationLayers.remove(port);midiLearn.clearState(port);midiPickup.removeIf(s->s.port().equals(port));midiAbsolutePositions.keySet().removeIf(s->s.port().equals(port));resetMidiGesture();
    }
    private void resetMidiMapping(StudioMidiLearn.Source source){
        midiFaderAddresses.remove(source);pendingTouchReleases.remove(source);midiFeedback.reset(source);midiPickup.remove(source);midiAbsolutePositions.remove(source);resetMidiGesture();
    }
    private void checkpoint(){
        resetMidiGesture();
        try{undo.push(StudioIO.bytes(project));redo.clear();StudioHistory.trim(undo,redo);dirty=true;title();}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    private void edit(Runnable r,String msg){
        resetMidiGesture();
        if(recording){message("Stop recording before editing.");return;}
        cancelCountIn();if(playing)pauseTransport();else audio.stop();
        try{checkpoint();r.run();project.pruneGroups();project.validate();message(msg);refreshAll();}
        catch(Exception e){try{if(!undo.isEmpty())project=StudioIO.decode(undo.pop());}catch(Exception ignored){}selectFirst();refreshAll();error(e);}
    }
    private void undo(){restoreHistory(undo,redo);}
    private void redo(){restoreHistory(redo,undo);}
    private void restoreHistory(Deque<byte[]> from,Deque<byte[]> to){
        if(from.isEmpty()||recording)return;pauseTransport();
        try{UUID tid=track==null?null:track.id,cid=clip==null?null:clip.id;to.push(StudioIO.bytes(project));project=StudioIO.decode(from.pop());StudioHistory.trim(to,from);
            track=project.tracks.stream().filter(t->t.id.equals(tid)).findFirst().orElse(project.tracks.isEmpty()?null:project.tracks.getFirst());
            clip=track==null?null:track.clips.stream().filter(c->c.id.equals(cid)).findFirst().orElse(track.clips.isEmpty()?null:track.clips.getFirst());
            selectedNotes.clear();chooseClips(clip==null?List.of():List.of(clip.id));dirty=true;refreshAll();message("History restored.");
        }catch(Exception e){error(e);}
    }
    private void title(){String name=(dirty?"* ":"")+project.title;projectName.setText(name.length()>32?name.substring(0,29)+"…":name);projectName.setToolTipText(name);if(window!=null)window.setTitle(name+" — Composer");}
    private void closeStudio(){if(confirmDiscard()){
        rememberLayout();saveLayout();stopTransport();uiTimer.stop();autosaveTimer.stop();if(piano.edge!=null)piano.edge.stop();if(timeline.edge!=null)timeline.edge.stop();
        // Wait for the serialized recovery cleanup on intentional exit; a
        // pending save is never abandoned or allowed to resurrect a snapshot.
        try{fileJobs.submit(()->{recovery.clear();return null;}).get();}catch(Exception ex){message("Could not clear recovery snapshot: "+ex.getMessage());}
        fileJobs.shutdown();audio.close();if(window!=null)window.dispose();
    }}
    private void selectFirst(){piano.cancelAutomationDrag();rollScope.controllerTarget=null;track=project.tracks.isEmpty()?null:project.tracks.getFirst();clip=track==null||track.clips.isEmpty()?null:track.clips.getFirst();selectedNotes.clear();chooseClips(clip==null?List.of():List.of(clip.id));piano.fitPitch();}
    void select(StudioProject.Track t,StudioProject.Clip c){
        if(recording)return;
        if(t!=track&&midiFeedback.anyTouched()&&midiBindings().values().stream().anyMatch(b->b.target().track()&&b.slot()==0&&midiFeedback.touched(b.source()))){
            message("Release the selected-track fader before changing selection.");return;
        }
        if(track!=t||clip!=c){resetMidiGesture();piano.cancelAutomationDrag();rollScope.controllerTarget=null;track=t;clip=c;selectedNotes.clear();piano.fitPitch();pianoScroll.getHorizontalScrollBar().setValue(0);}
        chooseClips(c==null?List.of():List.of(c.id));refreshSelection();
        if(!midiFeedback.anyTouched()&&automationWrites.isEmpty()&&(!midiProfiles.configuredPorts().isEmpty()||midiLearn.bindings.values().stream().anyMatch(StudioMidiLearn.Binding::banked))&&midiProfiles.follow(project.tracks.indexOf(t),project.tracks.size()))surfaceBankChanged();else syncMidiFeedback();
    }
    private void setMultiTrackRoll(boolean all){piano.cancelAutomationDrag();multiTrackRoll=all;if(!all)rollScope.controllerTarget=null;refreshSelection();}
    StudioRollScope.Visibility rollVisibility(StudioProject.Track t){return rollScope.effective(project,track,t,multiTrackRoll,showGhosts,ghostMutedTracks);}
    private boolean ghostTrack(StudioProject.Track t){return rollVisibility(t)==StudioRollScope.Visibility.GHOST;}
    List<StudioProject.Track> controllerTracks(){
        if(clip==null||track==null)return List.of();
        if(!multiTrackRoll)return List.of(track);
        return project.tracks.stream().filter(t->rollVisibility(t)==StudioRollScope.Visibility.EDITABLE&&(t==track||StudioRollScope.overlaps(t,clip))).toList();
    }
    StudioProject.Track controllerTarget(){
        var id=rollScope.controllerTarget;
        return controllerTracks().stream().filter(t->t.id.equals(id)).findFirst().orElse(clip==null?null:track);
    }
    List<StudioProject.Track> controllerOverlays(){
        if(!multiTrackRoll||clip==null)return List.of();
        var target=controllerTarget();
        return project.tracks.stream().filter(t->t!=target&&rollVisibility(t)!=StudioRollScope.Visibility.HIDDEN&&StudioRollScope.overlaps(t,clip)).toList();
    }
    private void refreshControllerTargets(){
        rollScope.prune(project);
        var targets=controllerTracks();var target=controllerTarget();
        if(piano.automationOwner!=null&&piano.automationOwner!=target)piano.cancelAutomationDrag();
        if(target==null||!Objects.equals(rollScope.controllerTarget,target.id))rollScope.controllerTarget=target==null?null:target.id;
        var items=targets.stream().map(t->new RollPart(t.id,project.trackNumber(t)+". "+t.name)).toList();
        boolean same=items.size()==controllerTrack.getItemCount();for(int i=0;same&&i<items.size();i++)same=items.get(i).equals(controllerTrack.getItemAt(i));
        if(!same)controllerTrack.setModel(new DefaultComboBoxModel<>(items.toArray(RollPart[]::new)));
        if(target!=null)for(var item:items)if(item.id().equals(target.id)){controllerTrack.setSelectedItem(item);break;}
        controllerTrack.setEnabled(laneMode>0&&multiTrackRoll&&items.size()>1);
        // Keep a fixed-width selector in the toolbar so adjacent controls never jump.
        automationCurve.setEnabled(target!=null&&laneMode>0);if(target!=null&&laneMode>0)automationCurve.setSelectedItem(target.curve(piano.automationCC()));
        rollPartsButton.setEnabled(multiTrackRoll&&clip!=null);
    }
    void setRollVisibility(StudioProject.Track t,StudioRollScope.Visibility state){
        if(t==track)return;rollScope.set(t,state);piano.cancelAutomationDrag();refreshSelection();
    }
    private void rollPartsDialog(){
        if(!multiTrackRoll||clip==null)return;
        var rows=new JPanel(new GridLayout(0,2,8,4));var choices=new LinkedHashMap<StudioProject.Track,JComboBox<StudioRollScope.Visibility>>();
        for(var t:project.tracks)if(t==track||StudioRollScope.overlaps(t,clip)){
            var label=new JLabel(project.trackNumber(t)+". "+t.name+(t==track?" (current part)":""));label.setForeground(trackColor(t));rows.add(label);
            var choice=new JComboBox<>(StudioRollScope.Visibility.values());choice.setSelectedItem(t==track?StudioRollScope.Visibility.EDITABLE:rollScope.requested(t));choice.setEnabled(t!=track);rows.add(choice);choices.put(t,choice);
        }
        var reset=new JButton("Show all as editable");reset.addActionListener(e->choices.values().forEach(c->c.setSelectedItem(StudioRollScope.Visibility.EDITABLE)));
        var scroll=new JScrollPane(rows);scroll.getVerticalScrollBar().setUnitIncrement(28);scroll.setPreferredSize(new Dimension(480,Math.min(350,Math.max(55,rows.getPreferredSize().height+8))));
        var body=new JPanel(new BorderLayout(5,5));body.add(new JLabel("<html>Only overlapping parts are listed. Current part stays editable.<br>Muted / solo-excluded ghosting still applies. Changes are view-only.</html>"),BorderLayout.NORTH);body.add(scroll);body.add(reset,BorderLayout.SOUTH);
        if(JOptionPane.showConfirmDialog(this,body,"Piano roll parts",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
            choices.forEach((t,c)->{if(t!=track)rollScope.set(t,(StudioRollScope.Visibility)c.getSelectedItem());});piano.cancelAutomationDrag();refreshSelection();
        }
    }
    private void refreshSelection(){
        updating=true;
        try{
            refreshControllerTargets();
            allNotesToggle.setSelected(multiTrackRoll);allNotesToggle.setText(multiTrackRoll?"All parts":"Current part");multiRollMenu.setSelected(multiTrackRoll);
            clipInfo.setText(clip==null?"Select a clip":clip.name+" · "+(track==null?"":track.name)+(multiTrackRoll?" · MULTI":""));
            gm.setEnabled(track!=null&&!track.drums);lotro.setEnabled(track!=null&&!track.drums);
            if(track!=null){gm.setSelectedItem(MidiInstrument.fromId(track.program));lotro.setSelectedItem(track.instrument());}
            var refs=selectedRefs();
            if(refs.size()!=selectedNotes.size())selectedNotes.retainAll(refs.stream().map(r->r.note().id()).collect(java.util.stream.Collectors.toSet()));
            boolean outside=refs.stream().anyMatch(r->!StudioIO.playable(r.track(),r.note().pitch()));
            var infoTrack=refs.size()==1?refs.getFirst().track():track;
            if(refs.isEmpty()){noteInfo.setText("New note velocity");velocity.setValue(defaultVelocity);}
            else {var n=refs.getFirst().note();velocity.setValue(n.velocity());noteInfo.setText(refs.size()==1?piano.keyLabel(infoTrack,n.pitch())+" · "+(n.end()-n.start())+"t":refs.size()+" notes");
                if(outside)noteInfo.setText(noteInfo.getText()+" · out of range");
            }
            noteInfo.setForeground(outside?GOLD:DIM);
            noteInfo.setToolTipText(infoTrack==null?null:refs.size()>1?refs.size()+" selected notes across "+refs.stream().map(r->r.track().id).distinct().count()+" track(s). Orange notes are outside LOTRO range."
                :infoTrack.name+" · LOTRO sounds "+pitchName(36+infoTrack.instrument().octaveDelta*12)+" to "+pitchName(72+infoTrack.instrument().octaveDelta*12)+". Orange notes are not playable.");
        }finally{updating=false;}
        piano.revalidate();piano.repaint();timeline.repaint();headers.repaint();updateMixButtons();if(statsTrack!=track)refreshStats();
    }
    private void refreshAll(){
        resetMidiGesture();
        selectedClips.retainAll(project.tracks.stream().flatMap(t->t.clips.stream()).map(c->c.id).collect(java.util.stream.Collectors.toSet()));
        if(selectedClips.isEmpty()&&clip!=null)selectedClips.add(clip.id);
        title();soundInfo.setText(audio.mode());updating=true;try{bpm.setValue(Math.clamp(project.bpm(0),10,600));meterLabel.setText(project.numerator+"/"+project.denominator);}finally{updating=false;}
        rebuildMixer();refreshPolyphony();refreshSelection();refreshDiagnosticsFromTotal();refreshStats();
        if(infoProject!=project||!project.title.equals(infoTitle)||!project.composer.equals(infoComposer)||!project.transcriber.equals(infoTranscriber)){
            infoProject=project;infoTitle=project.title;infoComposer=project.composer;infoTranscriber=project.transcriber;
            songTitle.setText(infoTitle);songComposer.setText(infoComposer);songTranscriber.setText(infoTranscriber);
        }
        totalBars=StudioStats.bars(project);totalTime=StudioStats.time(project.secondsAt(project.songEnd()));
        timeline.revalidate();headers.revalidate();timeline.repaint();headers.repaint();
        audio.syncMix(project);updatePosition();
    }
    private boolean confirmDiscard(){
        if(projectSave!=null){message("A project save is in progress. Wait for it to finish before switching projects or exiting.");return false;}
        if(recording||recordArming)stopTransport();if(playing&&automationPassCheckpoint)pauseTransport();if(!dirty)return true;
        int answer=JOptionPane.showConfirmDialog(this,"Save changes to "+project.title+"?","Unsaved project",JOptionPane.YES_NO_CANCEL_OPTION);
        if(answer==JOptionPane.CANCEL_OPTION||answer==JOptionPane.CLOSED_OPTION)return false;
        return answer==JOptionPane.NO_OPTION||saveBeforeDiscard();
    }
    private void load(StudioProject p,Path file){load(p,file,null);}
    private void load(StudioProject p,Path file,StudioProjectStore.Stamp stamp){
        stopTransport();audio.releasePlayback();documentGeneration++;clearRecovery();project=p;rollScope.reset();timeRange=null;punchEnabled=false;relativeMaster=false;relativeTracks.clear();automationWriteMode=StudioAutomationWrite.Mode.READ;automationMode.setSelectedItem(automationWriteMode);collapsedTracks.clear();projectFile=file;projectStamp=stamp;undo.clear();redo.clear();dirty=false;playhead=0;selectFirst();refreshAll();message("Project loaded.");
    }
    void configureAutosave(){
        autosaveTimer.stop();if(options.autosaveSeconds>0){int delay=options.autosaveSeconds*1000;autosaveTimer.setDelay(delay);autosaveTimer.setInitialDelay(delay);if(!GraphicsEnvironment.isHeadless())autosaveTimer.start();}
    }
    private void autosave(){
        if(options.autosaveSeconds==0||!dirty||recording||autosaving||projectSave!=null)return;
        try{
            var snapshot=StudioProjectStore.Snapshot.capture(project);Path source=projectFile;long generation=documentGeneration;autosaving=true;
            var worker=new SwingWorker<Void,Void>(){
                protected Void doInBackground()throws Exception{recovery.save(snapshot,source);return null;}
                protected void done(){autosaving=false;try{get();}catch(Exception e){if(generation==documentGeneration)message("Autosave failed: "+cause(e).getMessage());}}
            };fileJobs.execute(worker);
        }catch(Exception e){autosaving=false;message("Autosave failed: "+e.getMessage());}
    }
    private static Throwable cause(Throwable e){return e.getCause()==null?e:e.getCause();}
    private void clearRecovery(){
        long generation=documentGeneration;
        fileJobs.execute(()->{try{recovery.clear();}catch(IOException e){SwingUtilities.invokeLater(()->{if(generation==documentGeneration)message("Could not clear recovery snapshot: "+e.getMessage());});}});
    }
    private void offerRecovery(){
        if(window==null||!window.isDisplayable())return;
        try{var paths=recovery.recoverable();if(!paths.isEmpty()&&JOptionPane.showConfirmDialog(this,"Found "+paths.size()+" unsaved recovery snapshot(s). View them now?","Composer recovery",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)browseRecovery(paths);}
        catch(Exception e){message("Could not inspect recovery folder: "+e.getMessage());}
    }
    private void recoverProject(){
        if(recording||projectSave!=null)return;
        try{var files=recovery.recoverable();if(files.isEmpty()){message("No inactive recovery snapshots found.");return;}browseRecovery(files);}catch(Exception e){error(e);}
    }
    private void browseRecovery(List<Path> paths){
        var chosen=StudioProjectBrowser.showDialog(this,paths,recovery);
        if(chosen!=null&&confirmDiscard()){load(chosen.project(),null);markDirty();message("Recovered copy — use Save As. The recovery snapshot remains available until discarded.");}
    }
    private void restoreBackup(){
        if(recording||projectSave!=null)return;
        Path target=projectFile;
        if(target==null){var f=chooser("Composer project","cmpsr","mstudio");if(f.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;target=f.getSelectedFile().toPath();}
        try{
            var paths=StudioProjectStore.backups(target);if(paths.isEmpty()){message("No backups found for "+target.getFileName());return;}
            var selected=StudioProjectBrowser.showDialog(this,paths,null);
            if(selected!=null&&confirmDiscard()){load(selected.project(),null);markDirty();message("Opened backup as an unsaved copy. Save As to keep it.");}
        }catch(Exception ex){error(ex);}
    }
    private void markDirty(){if(!dirty){dirty=true;title();}}
    private void capturePhrase(){
        if(clip==null||recording)return;
        var source=clip;capturePhraseDialog(source.name,name->StudioPhrase.capture(name,source));
    }
    private void captureSelectedPhrase(){
        if(recording)return;
        var refs=selectedRefs();
        if(refs.isEmpty()){message("Select notes in the piano roll first.");return;}
        if(refs.stream().map(r->r.track().id).distinct().count()>1){message("A phrase uses one instrument. Select notes on one track, or save clips separately.");return;}
        var notes=refs.stream().map(RollNote::note).toList();
        capturePhraseDialog(refs.getFirst().owner().name+" selection",name->StudioPhrase.captureSelection(name,notes));
    }
    private void capturePhraseDialog(String suggested,java.util.function.Function<String,StudioPhrase> capture){
        var name=new JTextField(suggested,28);
        var destination=new JComboBox<>(new String[]{"Current project","Personal library (all projects)","Both libraries"});
        var panel=new JPanel(new GridLayout(0,2,5,5));panel.add(new JLabel("Phrase name"));panel.add(name);panel.add(new JLabel("Save to"));panel.add(destination);
        if(JOptionPane.showConfirmDialog(this,panel,"Save reusable phrase",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        try{
            var phrase=capture.apply(name.getText());int where=destination.getSelectedIndex();
            if(where!=0)personalPhrases.add(project,phrase);
            if(where!=1)edit(()->project.phrases.add(phrase),"Phrase saved to project library.");
            if(where!=0)message("Phrase saved to "+(where==2?"both libraries.":"personal library."));
        }catch(Exception ex){error(ex);}
    }
    private void importPhrase(){
        if(recording)return;var f=chooser("Composer phrase","mphrase");
        if(f.showOpenDialog(this)==JFileChooser.APPROVE_OPTION)try{
            var phrase=StudioIO.openPhrase(f.getSelectedFile().toPath());
            Object[] choices={"Current project","Personal library","Both","Cancel"};
            int target=JOptionPane.showOptionDialog(this,"Import "+phrase.name()+" into:","Import phrase",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
            if(target<0||target==3)return;
            if(target!=0)personalPhrases.add(project,phrase);
            if(target!=1)edit(()->project.phrases.add(phrase),"Phrase imported into project.");
            if(target!=0)message("Phrase imported into "+(target==2?"both libraries.":"personal library."));
        }catch(Exception e){error(e);}
    }
    private void phraseLibrary(){
        if(recording)return;
        String query="";int scope=0;
        while(true){
            StudioPhraseLibrary.Scan scan;String warning="";
            try{scan=personalPhrases.scan();if(!scan.warnings().isEmpty())warning=scan.warnings().size()+" unreadable personal phrase file(s) skipped.";}
            catch(Exception e){scan=new StudioPhraseLibrary.Scan(List.of(),List.of());warning="Personal library unavailable: "+e.getMessage();}
            var browser=new StudioPhraseBrowser(project.phrases,scan.entries(),warning);
            browser.search.setText(query);browser.scope.setSelectedIndex(scope);
            Object[] actions={"Insert at cursor…","Manage…","Import…","Close"};
            int action=JOptionPane.showOptionDialog(this,browser,"Phrase library",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,actions,actions[0]);
            if(action<0||action==3)return;
            query=browser.search.getText();scope=browser.scope.getSelectedIndex();
            if(action==2){importPhrase();continue;}
            var row=browser.selected();if(row==null){message("Select a phrase first.");continue;}
            if(action==0){if(insertLibraryPhrase(row.phrase()))return;}
            else if(action==1)managePhrase(row);
        }
    }
    private boolean insertLibraryPhrase(StudioPhrase phrase){
        if(track==null){message("Select a destination track first.");return false;}
        var target=track;
        var copies=new JSpinner(new SpinnerNumberModel(1,1,128,1));var trans=new JSpinner(new SpinnerNumberModel(0,-24,24,1));
        var panel=new JPanel(new GridLayout(0,2,5,5));panel.add(new JLabel("Destination track"));panel.add(new JLabel(target.name));panel.add(new JLabel("Repeats"));panel.add(copies);panel.add(new JLabel("Semitones per repeat"));panel.add(trans);
        if(JOptionPane.showConfirmDialog(this,panel,"Insert "+phrase.name(),JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return false;
        try{
            copies.commitEdit();trans.commitEdit();int n=(Integer)copies.getValue();var pattern=n==1?phrase:StudioPatterns.repeat(phrase,n,(Integer)trans.getValue());
            long start=snapped(playhead);
            if(start>StudioProject.MAX_TICK-pattern.length())throw new IllegalArgumentException("Phrase does not fit after the playhead.");
            edit(()->select(target,pattern.insert(project,target,start)),"Phrase inserted.");return true;
        }catch(Exception ex){error(ex);return false;}
    }
    private void managePhrase(StudioPhraseBrowser.Row row){
        var phrase=row.phrase();String copy=row.isPersonal()?"Copy to project":"Copy to personal";
        Object[] actions={copy,"Rename…","Duplicate","Export…","Remove","Cancel"};
        int action=JOptionPane.showOptionDialog(this,phrase.toString()+" ("+(row.isPersonal()?"personal":"project")+")","Manage phrase",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,actions,actions[0]);
        try{
            switch(action){
                case 0->{if(row.isPersonal())edit(()->project.phrases.add(phrase),"Phrase copied to project.");else{personalPhrases.add(project,phrase);message("Phrase copied to personal library.");}}
                case 1->{String name=JOptionPane.showInputDialog(this,"Phrase name:",phrase.name());if(name!=null&&!name.isBlank()){
                    var renamed=new StudioPhrase(name,phrase.length(),phrase.notes());
                    if(row.isPersonal()){personalPhrases.rename(project,row.personal(),name);message("Personal phrase renamed.");}
                    else edit(()->project.phrases.set(row.projectIndex(),renamed),"Phrase renamed.");
                }}
                case 2->{String name=phrase.name().substring(0,Math.min(193,phrase.name().length()))+" (copy)";var duplicate=new StudioPhrase(name,phrase.length(),phrase.notes());
                    if(row.isPersonal()){personalPhrases.add(project,duplicate);message("Personal phrase duplicated.");}
                    else edit(()->project.phrases.add(duplicate),"Phrase duplicated.");
                }
                case 3->{Path path=saveTarget("mphrase",phrase.name().replaceAll("[^a-zA-Z0-9 _-]","_")+".mphrase");if(path!=null){StudioIO.savePhrase(project,phrase,path);message("Phrase exported.");}}
                case 4->{if(JOptionPane.showConfirmDialog(this,"Remove "+phrase.name()+" from the "+(row.isPersonal()?"personal library? This is not part of project undo.":"project library?"),"Remove phrase",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
                    if(row.isPersonal()){personalPhrases.remove(row.personal());message("Personal phrase removed.");}else edit(()->project.phrases.remove(row.projectIndex()),"Phrase removed.");
                }
                default->{}
            }
        }catch(Exception e){error(e);}
    }
    List<StudioDiagnostics.Issue> allIssues=List.of();
    private void refreshDiagnosticList(){
        diagnosticModel.clear();int filter=diagnosticFilter.getSelectedIndex();
        diagnosticModel.addAll(filter==0?allIssues:allIssues.stream().filter(i->i.kind().ordinal()==filter-1).toList());
    }
    private void refreshDiagnostics(){refreshTotalPolyphony();refreshDiagnosticsFromTotal();}
    private void refreshDiagnosticsFromTotal(){allIssues=StudioDiagnostics.scan(project,totalPolyphony);issues=showDiagnostics?allIssues:List.of();refreshDiagnosticList();}
    private void jumpIssue(StudioDiagnostics.Issue issue){
        if(issue==null)return;if(issue.trackId()==null){seek(issue.tick());followViewport(timelineScroll,timeline.x(playhead),0);return;}
        for(var t:project.tracks)if(t.id.equals(issue.trackId())){
            var c=t.clips.stream().filter(k->k.start<=issue.tick()&&k.end>issue.tick()).findFirst().orElse(t.clips.isEmpty()?null:t.clips.getFirst());
            select(t,c);seek(issue.tick());timeline.scrollRectToVisible(new Rectangle(timeline.x(issue.tick()),rowTop(project.tracks.indexOf(t)),80,rowHeight(t)));
            if(c!=null){selectedNotes.clear();c.notes.stream().filter(n->n.start()<issue.end()&&n.end()>issue.tick()).forEach(n->selectedNotes.add(n.id()));piano.fitPitch();refreshSelection();followViewport(pianoScroll,piano.x(playhead),piano.KEY);}
            break;
        }
    }
    private void diagnosticDialog(){
        var found=StudioDiagnostics.scan(project);
        if(found.isEmpty()){JOptionPane.showMessageDialog(this,"No LOTRO range, chord, total voice or 60 ms timing warnings found.");return;}
        JList<StudioDiagnostics.Issue> list=new JList<>(found.toArray(StudioDiagnostics.Issue[]::new));
        list.setVisibleRowCount(12);list.setSelectedIndex(0);
        list.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){
            var issue=(StudioDiagnostics.Issue)v;return super.getListCellRendererComponent(l,barBeat(issue.tick())+" — "+issue.description(),i,selected,focus);
        }});
        if(JOptionPane.showConfirmDialog(this,new JScrollPane(list),"LOTRO diagnostics — "+found.size()+" warnings (OK to jump)",JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE)==JOptionPane.OK_OPTION){
            jumpIssue(list.getSelectedValue());
        }
    }
    private void newProject(boolean example){if(confirmDiscard())load(example?StudioProject.demo():StudioProject.blank(),null);}
    private JFileChooser chooser(String description,String... extensions){
        JFileChooser f=new JFileChooser(projectFile==null?null:projectFile.toFile().getParentFile());
        f.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(description,extensions));return f;
    }
    private JMenu recentProjectsMenu(){
        JMenu menu=new JMenu("Recent projects");
        menu.addMenuListener(new javax.swing.event.MenuListener(){
            public void menuSelected(javax.swing.event.MenuEvent e){
                menu.removeAll();var files=recentProjects.paths();
                if(files.isEmpty()){var none=new JMenuItem("No recent projects");none.setEnabled(false);menu.add(none);}
                for(Path path:files){
                    boolean exists=Files.isRegularFile(path);var item=new JMenuItem(path.getFileName()+(exists?"":" (missing)"));item.setToolTipText(path.toString());
                    item.addActionListener(a->{if(exists)openPath(path);else if(JOptionPane.showConfirmDialog(StudioFrame.this,"Remove missing project from recent projects?","Recent projects",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)recentProjects.remove(path);});menu.add(item);
                }
                if(!files.isEmpty()){menu.addSeparator();var clear=new JMenuItem("Clear recent projects");clear.addActionListener(a->recentProjects.clear());menu.add(clear);}
            }
            public void menuDeselected(javax.swing.event.MenuEvent e){}
            public void menuCanceled(javax.swing.event.MenuEvent e){}
        });return menu;
    }
    private void openProject(){
        if(projectSave!=null){message("Wait for the project save to finish.");return;}
        var f=chooser("Composer project","cmpsr","mstudio");if(f.showOpenDialog(this)==JFileChooser.APPROVE_OPTION)openPath(f.getSelectedFile().toPath());
    }
    private void openPath(Path file){
        if(!confirmDiscard())return;
        try{var loaded=StudioProjectStore.open(file);load(loaded.project(),loaded.path(),loaded.stamp());rememberRecent(loaded.path());}catch(Exception e){error(e);}
    }
    private void rememberRecent(Path path){try{recentProjects.remember(path);}catch(RuntimeException ex){message("Could not remember recent project: "+ex.getMessage());}}
    private Path saveTarget(String extension,String defaultName){
        var f=chooser(extension.toUpperCase(Locale.ROOT)+" file",extension);f.setSelectedFile(new File(defaultName));
        if(f.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return null;
        Path p=f.getSelectedFile().toPath();if(!p.toString().toLowerCase(Locale.ROOT).endsWith("."+extension))p=Path.of(p+"."+extension);
        if(Files.exists(p)&&JOptionPane.showConfirmDialog(this,"Replace "+p.getFileName()+"?","Confirm replacement",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return null;
        return p;
    }
    private boolean save(boolean as){return requestSave(as,false);}
    private boolean saveBeforeDiscard(){return requestSave(false,true);}
    private boolean requestSave(boolean as,boolean wait){
        if(projectSave!=null){message("A project save is already in progress.");return false;}
        if(recording||recordArming)stopTransport();
        try{
            Path target=projectFile;boolean choose=as||target==null||!target.toString().toLowerCase(Locale.ROOT).endsWith(".cmpsr");
            if(choose)target=saveTarget("cmpsr",fileStem()+".cmpsr");if(target==null)return false;
            target=StudioProjectStore.canonical(target);
            boolean same=target.equals(projectFile);
            var expected=same&&projectStamp!=null?projectStamp:StudioProjectStore.Stamp.read(target);
            if(wait){
                savingDialog=new JDialog(SwingUtilities.getWindowAncestor(this),"Saving project",Dialog.ModalityType.APPLICATION_MODAL);
                var progress=new JProgressBar();progress.setIndeterminate(true);var panel=new JPanel(new BorderLayout(8,8));panel.setBorder(new EmptyBorder(15,18,15,18));panel.add(new JLabel("Saving "+target.getFileName()+" safely…"),BorderLayout.NORTH);panel.add(progress);savingDialog.add(panel);savingDialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);savingDialog.pack();savingDialog.setLocationRelativeTo(this);
            }
            startProjectSave(target,expected);
            if(wait){var dialog=savingDialog;if(dialog!=null)dialog.setVisible(true);return lastSaveSucceeded&&!dirty;}
            return true;
        }catch(Exception e){if(savingDialog!=null){savingDialog.dispose();savingDialog=null;}error(e);return false;}
    }
    /** Called on the EDT. Capturing and comparing exact bytes keeps dirty
     * state correct even during continuous surface gestures and undo/redo. */
    SwingWorker<StudioProjectStore.Result,Void> startProjectSave(Path target,StudioProjectStore.Stamp expected)throws IOException{
        if(projectSave!=null)throw new IOException("A project save is already in progress");
        var snapshot=StudioProjectStore.Snapshot.capture(project);StudioIO.protect(snapshot.sources,target);
        long generation=documentGeneration;int retention=options.backupCount;lastSaveSucceeded=false;message("Saving "+target.getFileName()+" in background…");
        var worker=new SwingWorker<StudioProjectStore.Result,Void>(){
            protected StudioProjectStore.Result doInBackground()throws Exception{return StudioProjectStore.save(snapshot,target,expected,retention);}
            protected void done(){
                try{
                    var result=get();lastSaveSucceeded=true;
                    if(generation==documentGeneration){
                        projectFile=result.path();projectStamp=result.stamp();rememberRecent(result.path());
                        try{dirty=!snapshot.matches(project);}catch(Exception ex){dirty=true;}
                        title();
                        if(!dirty)clearRecovery();
                        String status=dirty?"Saved snapshot of "+result.path().getFileName()+"; newer edits remain unsaved.":"Saved "+result.path().getFileName();
                        message(result.warning().isBlank()?status:status+" — "+result.warning());
                    }
                }catch(Exception ex){lastSaveSucceeded=false;String info=cause(ex).getMessage();message("Save failed: "+info);if(!GraphicsEnvironment.isHeadless())JOptionPane.showMessageDialog(StudioFrame.this,info,"Save failed",JOptionPane.ERROR_MESSAGE);}
                finally{
                    projectSave=null;
                    if(savingDialog!=null){savingDialog.dispose();savingDialog=null;}
                    if(lastSaveSucceeded&&dirty&&generation==documentGeneration)autosave();
                }
            }
        };
        projectSave=worker;fileJobs.execute(worker);return worker;
    }
    private String fileStem(){return project.title.replaceAll("[^a-zA-Z0-9 _-]","_");}
    private boolean warnings(String title,List<String> warnings,String ending){
        if(warnings.isEmpty())return true;
        JTextArea area=new JTextArea(String.join("\n\n",warnings)+"\n\n"+ending,14,72);area.setEditable(false);area.setLineWrap(true);area.setWrapStyleWord(true);area.setCaretPosition(0);
        return JOptionPane.showConfirmDialog(this,new JScrollPane(area),title,JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE)==JOptionPane.OK_OPTION;
    }
    static boolean projectPath(Path path){return StudioDesktop.projectPath(path);}
    static boolean musicPath(Path path){return StudioDesktop.musicPath(path);}
    void openExternalPath(Path path){
        if(recording||recordArming||projectSave!=null){message("Finish recording or saving before opening another file.");return;}
        if(projectPath(path))openPath(path);
        else if(musicPath(path))importPath(path);
        else message("Unsupported file type: "+path);
    }
    private void installFileDrop(){
        TransferHandler handler=new TransferHandler(){
            public boolean canImport(TransferSupport e){return !recording&&e.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport e){
                if(!canImport(e))return false;
                try{
                    var files=(List<?>)e.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    if(files.size()!=1){message("Drop one project or music file at a time.");return false;}
                    if(!(files.getFirst() instanceof File f)||!f.isFile())return false;
                    var path=f.toPath();if(!projectPath(path)&&!musicPath(path)){message("Unsupported file type.");return false;}
                    SwingUtilities.invokeLater(()->openExternalPath(path));
                    return true;
                }catch(Exception ex){error(ex);return false;}
            }
        };
        // Canvases handle drops without altering ordinary Swing text-field drag/drop.
        setTransferHandler(handler);timeline.setTransferHandler(handler);headers.setTransferHandler(handler);piano.setTransferHandler(handler);mixer.setTransferHandler(handler);totalGraph.setTransferHandler(handler);
    }
    private void importMsx(){if(recording)return;var f=chooser("Maestro song project (.msx)","msx");if(f.showOpenDialog(this)==JFileChooser.APPROVE_OPTION)importPath(f.getSelectedFile().toPath());}
    private void importFile(){
        if(recording)return;
        var f=chooser("Music files (MIDI / ABC)","mid","midi","kar","abc");if(f.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        Path path=f.getSelectedFile().toPath();importPath(path);
    }
    private void importPath(Path path){
        if(recording)return;
        pauseTransport();message("Importing "+path.getFileName()+"…");
        new SwingWorker<StudioIO.Imported,Void>(){
            protected StudioIO.Imported doInBackground()throws Exception{return StudioIO.importFile(path);}
            protected void done(){try{
                var result=get();
                if(!warnings("Import details",result.warnings(),"Continue importing? Original file stays unchanged."))return;
                Object[] choices={"New project","Append tracks","Cancel"};
                int mode=JOptionPane.showOptionDialog(StudioFrame.this,"Import "+result.project().tracks.size()+" track(s) as a new project or append to this project?\nAppending uses the current tempo map and meter.","Import",JOptionPane.DEFAULT_OPTION,JOptionPane.QUESTION_MESSAGE,null,choices,choices[0]);
                if(mode==0){if(confirmDiscard()){load(result.project(),null);dirty=true;title();}}
                else if(mode==1){edit(()->append(result.project()),"Imported tracks appended.");}
            }catch(Exception e){error(e.getCause()==null?e:e.getCause());}}
        }.execute();
    }
    private void append(StudioProject imported){
        Map<UUID,UUID> busMap=new HashMap<>();for(var b:imported.buses){String name=b.name;int n=2;var used=project.buses.stream().map(x->x.name.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());while(used.contains(name.toLowerCase(Locale.ROOT)))name=b.name+" "+n++;var added=project.addBus(name);added.level=b.level;added.mute=b.mute;added.solo=b.solo;busMap.put(b.id,added.id);}
        for(var t:imported.tracks){
            var next=project.addTrack(t.name,t.drums);next.busId=busMap.get(t.busId);next.program=t.program;next.pan=t.pan;next.level=t.level;next.lotro=t.lotro;next.customColor=t.customColor;next.copyAutomation(t);
            for(var c:t.clips){var n=project.addClip(next,c.name,c.start,c.end);for(var note:c.notes)n.notes.add(EditableNote.create(note.pitch(),note.velocity(),note.channel(),note.start(),note.end()));}
        }
        project.sourcePaths.addAll(imported.sourcePaths);project.phrases.addAll(imported.phrases);if(!project.tracks.isEmpty())select(project.tracks.getLast(),project.tracks.getLast().clips.getFirst());
    }
    private void configureAbcPlayer(){
        String value=JOptionPane.showInputDialog(this,"Optional executable or JAR path. Blank uses the bundled ABC Player.",options.abcPlayer);
        if(value!=null){options.abcPlayer=value.strip();options.save();}
    }
    private void renderWav(){
        if(exporting){message("An export is already being prepared.");return;}if(recording)stopTransport();
        try{
            var target=saveTarget("wav",fileStem()+".wav");if(target==null)return;
            StudioIO.protect(project,target);var tail=integerPrompt("WAV render","Seconds of extra ring-out after the composition (0–60).",3,0,60);if(tail==null)return;
            var snapshot=StudioIO.decode(StudioIO.bytes(project));var bank=audio.soundbankFile();boolean lotro=audio.isLotro();exporting=true;message("Rendering stereo WAV…");
            new SwingWorker<Void,Integer>(){
                protected Void doInBackground()throws Exception{StudioPcm.render(snapshot,target,bank,lotro,tail,this::publish);return null;}
                protected void process(List<Integer> progress){message("Rendering WAV… "+progress.getLast()+"%");}
                protected void done(){try{get();message("Rendered "+target.getFileName());}catch(Exception e){error(e.getCause()==null?e:e.getCause());}finally{exporting=false;}}
            }.execute();
        }catch(Exception e){exporting=false;error(e);}
    }
    private void export(boolean abc){export(abc,false);}
    private void export(boolean abc,boolean preview){
        if(exporting){message("An ABC export is already being prepared.");return;}
        if(recording)stopTransport();
        try{
            if(abc){
                StudioProject snapshot=StudioIO.decode(StudioIO.bytes(project));
                StudioOrganic.Mode timing=options.timing;boolean flatten=options.flattenTempo;String name=fileStem()+".abc";exporting=true;
                message("Preparing ABC — "+timing.label+"…");
                new SwingWorker<StudioIO.AbcExport,Void>(){
                    protected StudioIO.AbcExport doInBackground()throws Exception{return StudioIO.prepareAbc(snapshot,timing,flatten);}
                    protected void done(){
                        try{
                            if(window!=null&&!window.isDisplayable())return;
                            var a=get();
                            if(!warnings("LOTRO ABC — "+timing.label,a.warnings(),"Export this adapted snapshot? Project notes remain unchanged.")){message("Export cancelled.");return;}
                            if(preview){pauseTransport();StudioPlayerPreview.launch(options.abcPlayer,a.text());message("ABC Player preview launched.");return;}
                            Path path=saveTarget("abc",name);if(path==null){message("Export cancelled.");return;}
                            StudioIO.protect(snapshot,path);StudioIO.protect(project,path);StudioIO.atomic(path,a.text().getBytes(java.nio.charset.StandardCharsets.UTF_8));message("Exported "+path.getFileName());
                        }catch(Exception e){error(e.getCause()==null?e:e.getCause());}finally{exporting=false;}
                    }
                }.execute();
            }else{
                Path path=saveTarget("mid",fileStem()+".mid");if(path==null)return;
                StudioIO.exportMidi(project,path);message("Exported audible tracks to "+path.getFileName());
            }
        }catch(Exception e){exporting=false;error(e);}
    }
    private void percussionMapping(){
        if(track==null||track.instrument()!=LotroInstrument.BASIC_DRUM){message("Select a Basic Drum track first.");return;}
        var target=track;Integer[] used=target.notes().stream().map(EditableNote::pitch).distinct().sorted().toArray(Integer[]::new);
        if(used.length==0){message("The drum track has no notes.");return;}
        Integer[] allowed=java.util.stream.IntStream.rangeClosed(0,127).filter(p->StudioIO.playable(target,p)).boxed().toArray(Integer[]::new);
        if(allowed.length==0){message("No playable drum pitches available.");return;}
        JPanel rows=new JPanel(new GridLayout(0,2,8,4));Map<Integer,JComboBox<Integer>> mappings=new LinkedHashMap<>();
        for(int source:used){
            String midi=DrumLabels.name(DrumLabels.Kit.MIDI,source,0),lotroName=DrumLabels.name(DrumLabels.Kit.LOTRO,source,target.instrument().octaveDelta*12);
            rows.add(new JLabel(source+" — "+(target.drums?midi:lotroName)));
            JComboBox<Integer> dest=new JComboBox<>(allowed);dest.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){return super.getListCellRendererComponent(l,v==null?"Choose a drum…":v+" — "+DrumLabels.name(DrumLabels.Kit.LOTRO,(Integer)v,target.instrument().octaveDelta*12),i,selected,focus);}});
            dest.setSelectedItem(Arrays.asList(allowed).contains(source)?source:null);mappings.put(source,dest);rows.add(dest);
        }
        JPanel panel=new JPanel(new BorderLayout(6,6));panel.add(new JLabel("Remap written drum pitches for LOTRO. All clips on this track are updated."),BorderLayout.NORTH);JScrollPane scroll=new JScrollPane(rows);scroll.setPreferredSize(new Dimension(530,Math.min(420,used.length*33+8)));panel.add(scroll);scroll.getVerticalScrollBar().setUnitIncrement(26);
        var presets=new StudioPercussionPresets(options.prefs);var actions=tools();
        actions.add(btn("Load preset…",()->{var names=presets.names();if(names.isEmpty()){message("No saved percussion presets.");return;}String name=(String)JOptionPane.showInputDialog(panel,"Choose mapping","Load preset",JOptionPane.PLAIN_MESSAGE,null,names.toArray(),names.getFirst());if(name!=null){var saved=presets.load(name);mappings.forEach((src,box)->{Integer dest=saved.get(src);if(dest!=null&&Arrays.asList(allowed).contains(dest))box.setSelectedItem(dest);});}}));
        actions.add(btn("Save preset…",()->{if(mappings.values().stream().anyMatch(box->box.getSelectedItem()==null)){JOptionPane.showMessageDialog(panel,"Assign every pitch first.");return;}String name=JOptionPane.showInputDialog(panel,"Preset name");if(name!=null)try{if(presets.names().contains(name.strip())&&JOptionPane.showConfirmDialog(panel,"Replace existing preset?","Save preset",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;Map<Integer,Integer> map=new TreeMap<>();mappings.forEach((src,box)->map.put(src,(Integer)box.getSelectedItem()));presets.save(name,map);}catch(Exception ex){error(ex);}}));
        actions.add(btn("Delete preset…",()->{var names=presets.names();if(names.isEmpty())return;String name=(String)JOptionPane.showInputDialog(panel,"Choose mapping to delete","Delete preset",JOptionPane.PLAIN_MESSAGE,null,names.toArray(),names.getFirst());if(name!=null&&JOptionPane.showConfirmDialog(panel,"Delete "+name+"?","Delete preset",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)presets.delete(name);}));
        panel.add(actions,BorderLayout.SOUTH);
        if(JOptionPane.showConfirmDialog(this,panel,"Percussion mapping",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
            if(mappings.values().stream().anyMatch(box->box.getSelectedItem()==null)){message("Assign each unmapped pitch before applying the percussion map.");return;}
            Map<Integer,Integer> mapping=new HashMap<>();mappings.forEach((source,dest)->mapping.put(source,(Integer)dest.getSelectedItem()));
            edit(()->remapPercussion(target,mapping),"Percussion pitches remapped.");
        }
    }
    static void remapPercussion(StudioProject.Track track,Map<Integer,Integer> map){
        if(track.instrument()!=LotroInstrument.BASIC_DRUM)throw new IllegalArgumentException("Choose a drum track");
        for(int pitch:map.values())if(!StudioIO.playable(track,pitch))throw new IllegalArgumentException("Unplayable drum pitch: "+pitch);
        for(var c:track.clips)c.notes.replaceAll(n->new EditableNote(n.id(),map.getOrDefault(n.pitch(),n.pitch()),n.velocity(),n.channel(),n.start(),n.end()));
    }
    private void addTrack(boolean drums){
        LotroInstrument instrument=drums?LotroInstrument.BASIC_DRUM:(LotroInstrument)JOptionPane.showInputDialog(this,"Choose a LOTRO instrument","New instrument track",JOptionPane.PLAIN_MESSAGE,null,LotroInstrument.values(),LotroInstrument.DEFAULT_INSTRUMENT);
        if(instrument==null)return;
        edit(()->{var t=project.addTrack(instrument.friendlyName,drums);t.lotro=instrument.name();t.program=instrument.midi.id();
            select(t,project.addClip(t,"New phrase",0,project.bar()*4));},"Track created.");
    }
    private void copyClip(){
        if(clip==null)return;var group=selectedClipRefs();
        if(group.isEmpty())group=List.of(new ClipRef(track,clip));
        int first=group.stream().mapToInt(r->project.tracks.indexOf(r.track)).min().orElse(0);
        clipGroupClipboard=group.stream().map(r->new CopiedLane(r.track.id,project.tracks.indexOf(r.track)-first,new CopiedClip(r.clip.name,r.clip.start,r.clip.end,List.copyOf(r.clip.notes)))).toList();
        clipClipboard=new CopiedClip(clip.name,clip.start,clip.end,List.copyOf(clip.notes));message("Copied "+group.size()+" clip(s).");
    }
    private void pasteClip(){
        if(track==null||clipClipboard==null)return;
        var group=clipGroupClipboard.isEmpty()?List.of(new CopiedLane(track.id,0,clipClipboard)):clipGroupClipboard;
        long begin=group.stream().mapToLong(r->r.clip.start).min().orElse(0),end=group.stream().mapToLong(r->r.clip.end).max().orElse(begin);
        // Any member of the original selection may be the active track, not just its topmost lane.
        // Resolve original lanes by stable ID (also after track reordering or undo), and only
        // use relative row offsets when pasting to a different destination track.
        List<StudioProject.Track> destinations=new ArrayList<>();
        boolean originalLanes=group.stream().anyMatch(r->r.source.equals(track.id));
        if(originalLanes){
            Map<UUID,StudioProject.Track> tracksById=new HashMap<>();
            for(var t:project.tracks)tracksById.put(t.id,t);
            for(var r:group){
                var dest=tracksById.get(r.source);
                if(dest==null){message("One or more original tracks no longer exist. Select another destination track to paste.");return;}
                destinations.add(dest);
            }
        }else{
            int row=project.tracks.indexOf(track),span=group.stream().mapToInt(CopiedLane::row).max().orElse(0);
            if(row<0||row+span>=project.tracks.size()){message("Not enough destination tracks for the copied clips.");return;}
            for(var r:group)destinations.add(project.tracks.get(row+r.row));
        }
        long at=snapGrid().nearestInRange(playhead,0,StudioProject.MAX_TICK-(end-begin));
        edit(()->{List<UUID> ids=new ArrayList<>();StudioProject.Clip first=null;
            for(int i=0;i<group.size();i++){var c=group.get(i).clip;var pasted=project.pasteClip(destinations.get(i),c.name+" copy",c.start,c.end,c.notes,at+c.start-begin);if(first==null)first=pasted;ids.add(pasted.id);}
            select(destinations.getFirst(),first);chooseClips(ids);
        },"Pasted clip selection at cursor.");
    }
    private void mergeClip(){
        if(clip!=null)edit(()->{project.mergeNext(track,clip);piano.fitPitch();},"Merged with next clip, preserving note positions.");
    }
    private void stretchClip(){
        if(clip==null)return;
        String value=JOptionPane.showInputDialog(this,"New length as percentage (e.g. 50, 200)","200");
        if(value==null)return;try{double factor=Double.parseDouble(value)/100;if(!Double.isFinite(factor)||factor<=0)throw new IllegalArgumentException("Enter a positive percentage.");
            long length=Math.round((clip.end-clip.start)*factor);edit(()->project.stretch(clip,length),"Clip timing stretched.");
        }catch(Exception e){error(e);}
    }
    private void duplicateTrack(){
        if(track!=null)edit(()->{var t=project.duplicateTrack(track);select(t,t.clips.isEmpty()?null:t.clips.getFirst());},"Track duplicated.");
    }
    private void reorderTrack(int direction){if(track!=null)edit(()->project.reorder(track,direction),"Track reordered.");}
    private void addClip(){if(track!=null)createClip(track,playhead);}
    private void createClip(StudioProject.Track t,long start){
        var meter=project.meterAt(start);long length=StudioProject.PPQ*4L*meter.numerator()/meter.denominator()*2,at=snapGrid().nearestInRange(start,0,StudioProject.MAX_TICK-length);
        edit(()->select(t,project.addClip(t,"Phrase "+(t.clips.size()+1),at,at+length)),"Clip created.");
    }
    private void splitClip(){
        if(clip==null)return;long at=playhead;
        if(at<=clip.start||at>=clip.end){message("Place the cursor inside the selected clip.");return;}
        if(clip.notes.stream().anyMatch(n->n.start()<at&&n.end()>at)&&JOptionPane.showConfirmDialog(this,
            "Notes crossing the split will be divided into two attacks. Continue?","Split clip",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        edit(()->select(track,project.split(track,clip,at)),"Clip split.");
    }
    private void duplicateClip(){
        if(clip==null)return;var group=selectedClipRefs();if(group.size()<=1){edit(()->select(track,project.duplicate(track,clip)),"Duplicated clip after original.");return;}
        long begin=group.stream().mapToLong(r->r.clip.start).min().orElse(0),end=group.stream().mapToLong(r->r.clip.end).max().orElse(begin),offset=end-begin;
        if(end+offset>StudioProject.MAX_TICK){message("Duplicate exceeds timeline limit.");return;}
        edit(()->{List<UUID> ids=new ArrayList<>();StudioProject.Clip anchor=null;for(var r:group){var copy=project.copyTo(r.track,r.clip,r.clip.start+offset);if(r.clip==clip)anchor=copy;ids.add(copy.id);}if(anchor!=null)select(track,anchor);chooseClips(ids);},"Duplicated clip selection.");
    }
    private void renameProject(){String n=JOptionPane.showInputDialog(this,"Composition title",project.title);if(n!=null&&!n.isBlank())edit(()->project.title=n.strip(),"Composition renamed.");}
    private void renameTrack(StudioProject.Track t){
        String name=JOptionPane.showInputDialog(this,"Track name",t.name);if(name!=null&&!name.isBlank())edit(()->project.renameTrack(t,name),"Track renamed.");
    }
    private void chooseTrackColor(StudioProject.Track t){
        Color c=JColorChooser.showDialog(this,"Color for "+t.name,trackColor(t));
        if(c!=null)edit(()->t.customColor=c.getRGB()&0xffffff,"Track color updated.");
    }
    private void resetTrackColor(StudioProject.Track t){edit(()->t.customColor=-1,"Default track color restored.");}
    private void resizeClip(){
        if(clip==null)return;
        double current=(clip.end-clip.start)/(double)project.bar();
        JSpinner bars=new JSpinner(new SpinnerNumberModel(current,0.25,10000.0,0.25));
        if(JOptionPane.showConfirmDialog(this,bars,"Clip length in bars",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        long end=clip.start+Math.round((Double)bars.getValue()*project.bar());
        if(clip.notes.stream().anyMatch(n->n.end()>end)){message("Cannot shorten through existing notes; split or move the notes first.");return;}
        edit(()->clip.end=end,"Clip resized.");
    }
    private void renameClip(){
        if(clip==null)return;String name=JOptionPane.showInputDialog(this,"Clip name",clip.name);if(name!=null&&!name.isBlank())edit(()->clip.name=name.strip(),"Clip renamed.");
    }
    private void removeTrack(StudioProject.Track t){
        if(JOptionPane.showConfirmDialog(this,"Delete "+t.name+" and all of its clips?","Delete track",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)
            edit(()->{project.tracks.remove(t);selectFirst();},"Track deleted.");
    }
    private void removeClip(){
        if(clip==null)return;var group=selectedClipRefs();edit(()->{if(group.isEmpty())track.clips.remove(clip);else group.forEach(r->r.track.clips.remove(r.clip));clip=track.clips.isEmpty()?null:track.clips.getFirst();selectedNotes.clear();chooseClips(clip==null?List.of():List.of(clip.id));},"Clip selection deleted.");
    }
    private void addMarker(){
        String name=JOptionPane.showInputDialog(this,"Marker name","Section "+(project.markers.size()+1));if(name==null||name.isBlank())return;
        edit(()->{project.markers.add(new StudioProject.Marker(playhead,name.strip()));project.markers.sort(Comparator.comparingLong(StudioProject.Marker::tick));},"Marker added.");
    }
    private void markerDialog(){
        DefaultListModel<StudioProject.Marker> model=new DefaultListModel<>();project.markers.forEach(model::addElement);
        JList<StudioProject.Marker> list=new JList<>(model);list.setCellRenderer(new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){var m=(StudioProject.Marker)v;return super.getListCellRendererComponent(l,barBeat(m.tick())+"  ·  "+m.name(),i,s,f);}});
        Object[] choices={"Go to","Rename","Delete","Cancel"};int a=JOptionPane.showOptionDialog(this,new JScrollPane(list),"Timeline markers",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
        var m=list.getSelectedValue();if(m==null)return;
        if(a==0)seek(m.tick());if(a==2)edit(()->project.markers.remove(m),"Marker removed.");
        if(a==1){String n=JOptionPane.showInputDialog(this,"Marker name",m.name());if(n!=null&&!n.isBlank())edit(()->project.markers.set(project.markers.indexOf(m),new StudioProject.Marker(m.tick(),n.strip())),"Marker renamed.");}
    }
    private void tempoMapDialog(){
        JList<StudioProject.Tempo> list=new JList<>(project.tempos.toArray(StudioProject.Tempo[]::new));
        list.setSelectedIndex(0);list.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){var t=(StudioProject.Tempo)v;return super.getListCellRendererComponent(l,barBeat(t.tick())+" — "+Math.round(60_000_000.0/t.mpq())+" BPM",i,selected,focus);}});
        Object[] choices={"Go to","Edit BPM","Move to cursor","Delete","Cancel"};int action=JOptionPane.showOptionDialog(this,new JScrollPane(list),"Tempo map",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
        var t=list.getSelectedValue();if(t==null)return;
        if(action==0){seek(t.tick());followViewport(timelineScroll,timeline.x(playhead),0);}
        else if(action==1){Integer value=integerPrompt("Edit tempo","BPM",Math.round(60_000_000f/t.mpq()),10,600);if(value!=null)edit(()->project.tempo(t.tick(),value),"Tempo updated.");}
        else if(action==2&&t.tick()!=0&&playhead!=0)edit(()->{project.tempos.remove(t);project.tempo(playhead,Math.round(60_000_000f/t.mpq()));},"Tempo moved.");
        else if(action==3&&t.tick()!=0)edit(()->project.tempos.remove(t),"Tempo deleted.");
    }
    private void addTempo(){
        JSpinner spin=new JSpinner(new SpinnerNumberModel(Math.clamp(project.bpm(playhead),10,600),10,600,1));
        if(JOptionPane.showConfirmDialog(this,spin,"Tempo change at "+barBeat(playhead),JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
            edit(()->project.tempo(playhead,(Integer)spin.getValue()),"Tempo event inserted.");
    }
    private void changeMeter(){changeMeter(playhead);}
    private void changeMeter(long tick){
        var current=project.meterAt(tick);
        JSpinner num=new JSpinner(new SpinnerNumberModel(current.numerator(),1,32,1));JComboBox<Integer> den=new JComboBox<>(new Integer[]{1,2,4,8,16,32});den.setSelectedItem(current.denominator());
        JPanel p=new JPanel();p.add(num);p.add(new JLabel("/"));p.add(den);
        if(JOptionPane.showConfirmDialog(this,p,"Time signature at "+barBeat(tick),JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
            edit(()->project.meter(tick,(Integer)num.getValue(),(Integer)den.getSelectedItem()),"Time signature updated at cursor.");
    }
    private void meterMapDialog(){
        var meters=new ArrayList<StudioProject.Meter>();meters.add(project.meterAt(0));meters.addAll(project.meterChanges);
        JList<StudioProject.Meter> list=new JList<>(meters.toArray(StudioProject.Meter[]::new));list.setSelectedIndex(0);
        list.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){var m=(StudioProject.Meter)v;return super.getListCellRendererComponent(l,barBeat(m.tick())+" — "+m.numerator()+"/"+m.denominator(),i,selected,focus);}});
        Object[] choices={"Go to","Edit","Delete","Cancel"};int action=JOptionPane.showOptionDialog(this,new JScrollPane(list),"Time signatures",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
        var m=list.getSelectedValue();if(m==null)return;
        if(action==0){seek(m.tick());followViewport(timelineScroll,timeline.x(playhead),0);}else if(action==1)changeMeter(m.tick());else if(action==2&&m.tick()!=0)edit(()->project.meterChanges.remove(m),"Time signature removed.");
    }
    private void groupClips(){
        if(selectedClips.size()<2){message("Select two or more clips to group.");return;}
        String name=JOptionPane.showInputDialog(this,"Clip group name","Group "+(project.clipGroups.size()+1));
        if(name!=null&&!name.isBlank())edit(()->project.groupClips(name,selectedClips),"Clip group saved.");
    }
    private void ungroupClips(){if(selectedClips.isEmpty())return;edit(()->project.ungroupClips(selectedClips),"Selected clips ungrouped.");}
    private void selectGroup(){
        if(project.clipGroups.isEmpty()){message("No saved clip groups.");return;}
        var groups=project.clipGroups.toArray(StudioProject.ClipGroup[]::new);
        JList<StudioProject.ClipGroup> list=new JList<>(groups);list.setSelectedIndex(0);
        list.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){var g=(StudioProject.ClipGroup)v;return super.getListCellRendererComponent(l,g.name()+" ("+g.members().size()+" clips)",i,selected,focus);}});
        if(JOptionPane.showConfirmDialog(this,new JScrollPane(list),"Select clip group",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        var group=list.getSelectedValue();if(group==null)return;
        for(var t:project.tracks)for(var c:t.clips)if(group.members().contains(c.id)){select(t,c);chooseClips(group.members());seek(c.start);followViewport(timelineScroll,timeline.x(playhead),0);return;}
    }
    StudioSnapGrid snapGrid(){return new StudioSnapGrid(project,snapDiv);}
    private long snapped(long tick){return snapGrid().nearest(tick);}

    // One grid renderer for both canvases. Beat accents are drawn only when
    // they coincide with a selectable snap boundary; no competing beat grid.
    private void paintSnapGrid(Graphics2D g,java.util.function.LongToIntFunction toX,long begin,long end,
                               double barPixels,int rulerHeight,int bottom,int labelY){
        StudioSnapGrid grid=snapGrid();
        // At very low zoom, individual subdivisions cannot be distinguished.
        // Show bar lines only, while editing still uses the chosen snap grid.
        if(barPixels/grid.divisions()<3)grid=new StudioSnapGrid(project,1);
        for(long i=grid.floorIndex(begin);;i++){
            long at=grid.tick(i);if(at>end)break;if(at<begin)continue;
            int xx=toX.applyAsInt(at);var measure=grid.barAt(at);boolean bar=at==measure.start();
            g.setColor(bar?new Color(0x607385):(at-measure.start())%measure.beat()==0?new Color(0x455467):new Color(0x3b4a59));
            g.drawLine(xx,bar?0:rulerHeight,xx,bottom);
            if(bar){g.setColor(TEXT);g.drawString(Long.toString(measure.index()+1),xx+5,labelY);}
        }
    }
    static double wheelFactor(MouseWheelEvent e){return Math.pow(1.15,-e.getPreciseWheelRotation());}
    static void scrollWheel(JScrollBar bar,MouseWheelEvent e,int step){
        long next=(long)bar.getValue()+Math.round(e.getPreciseWheelRotation()*step);
        bar.setValue((int)Math.clamp(next,bar.getMinimum(),Math.max(bar.getMinimum(),bar.getMaximum()-bar.getVisibleAmount())));
    }
    static void scrollHorizontal(JScrollPane pane,MouseWheelEvent e){scrollWheel(pane.getHorizontalScrollBar(),e,96);}
    static void anchorScroll(JScrollPane pane,JComponent canvas,int x,int oldLocalX){
        JViewport vp=pane.getViewport();
        Dimension pref=canvas.getPreferredSize(),extent=vp.getExtentSize();
        vp.setViewSize(new Dimension(Math.max(extent.width,pref.width),Math.max(extent.height,pref.height)));
        Point pos=vp.getViewPosition();pos.x=Math.clamp(x-oldLocalX,0,Math.max(0,vp.getViewSize().width-extent.width));
        vp.setViewPosition(pos);canvas.revalidate();canvas.repaint();
    }
    private void zoomTimeline(double f){zoomTimeline(f,timelineScroll.getViewport().getViewPosition().x+timelineScroll.getViewport().getWidth()/2);}
    private void zoomTimeline(double f,int mouseX){
        long at=timeline.tickAt(mouseX);int local=mouseX-timelineScroll.getViewport().getViewPosition().x;
        timelineBarWidth=Math.clamp(timelineBarWidth*f,24,900);anchorScroll(timelineScroll,timeline,timeline.x(at),local);
    }
    private void zoomPiano(double f){zoomPiano(f,pianoScroll.getViewport().getViewPosition().x+pianoScroll.getViewport().getWidth()/2,piano.gridBottom()/2,false);}
    private void zoomPiano(double f,int mouseX,int mouseY,boolean vertical){
        long at=piano.tick(mouseX);int local=mouseX-pianoScroll.getViewport().getViewPosition().x;
        if(vertical){
            double pitch=piano.topPitch-(Math.clamp(mouseY,piano.TOP,piano.gridBottom()-1)-piano.TOP)/(double)piano.NOTE_H;
            piano.NOTE_H=(int)Math.clamp(Math.round(piano.NOTE_H*f),7,34);
            // Ensure small wheel steps still change the integral row height when possible.
            piano.topPitch=Math.clamp((int)Math.round(pitch+(Math.clamp(mouseY,piano.TOP,piano.gridBottom()-1)-piano.TOP)/(double)piano.NOTE_H),0,127);
        }
        rollBeatWidth=Math.clamp(rollBeatWidth*f,16,640);anchorScroll(pianoScroll,piano,piano.x(at),local);
    }
    record RollNote(StudioProject.Track track,StudioProject.Clip owner,EditableNote note){}
    List<RollNote> rollNotes(){
        if(clip==null)return List.of();
        List<RollNote> result=new ArrayList<>();
        if(multiTrackRoll)for(var t:project.tracks)if(rollVisibility(t)==StudioRollScope.Visibility.EDITABLE)for(var c:t.clips)if(c!=clip&&c.start<clip.end&&c.end>clip.start)
            for(var n:c.notes)if(n.end()>clip.start&&n.start()<clip.end)result.add(new RollNote(t,c,n));
        for(var n:clip.notes)result.add(new RollNote(track,clip,n));return result;
    }
    List<RollNote> rollNotesIn(long from,long to){
        if(clip==null)return List.of();
        from=Math.max(clip.start,from);to=Math.min(clip.end,to);
        if(to<=from)return List.of();
        List<RollNote> result=new ArrayList<>();
        if(multiTrackRoll)for(var t:project.tracks)if(rollVisibility(t)==StudioRollScope.Visibility.EDITABLE)for(var c:t.clips)
            if(c!=clip&&c.start<to&&c.end>from)for(var n:c.notesIn(from,to))result.add(new RollNote(t,c,n));
        for(var n:clip.notesIn(from,to))result.add(new RollNote(track,clip,n));
        return result;
    }
    private List<RollNote> selectedRefs(){
        if(clip==null||selectedNotes.isEmpty())return List.of();
        List<RollNote> result=new ArrayList<>();
        if(multiTrackRoll)for(var t:project.tracks)if(rollVisibility(t)==StudioRollScope.Visibility.EDITABLE)for(var c:t.clips)
            if(c!=clip&&c.start<clip.end&&c.end>clip.start)for(var n:c.notes)
                if(n.end()>clip.start&&n.start()<clip.end&&selectedNotes.contains(n.id())){
                    result.add(new RollNote(t,c,n));if(result.size()==selectedNotes.size())return result;
                }
        for(var n:clip.notes)if(selectedNotes.contains(n.id())){
            result.add(new RollNote(track,clip,n));if(result.size()==selectedNotes.size())break;
        }
        return result;
    }
    private List<EditableNote> selected(){return selectedRefs().stream().map(RollNote::note).toList();}
    private Map<StudioProject.Clip,StudioProject.Track> noteGroups(){
        Map<StudioProject.Clip,StudioProject.Track> groups=new LinkedHashMap<>();
        if(selectedNotes.isEmpty()){if(clip!=null)groups.put(clip,track);}
        else for(var r:selectedRefs())groups.put(r.owner(),r.track());
        return groups;
    }
    private void transformSelected(java.util.function.BiFunction<StudioProject.Clip,EditableNote,EditableNote> fn){
        for(var c:noteGroups().keySet())c.notes.replaceAll(n->selectedNotes.contains(n.id())?fn.apply(c,n):n);
    }
    private void changeVelocity(int val){
        if(updating)return;var ns=selected();if(ns.isEmpty()){defaultVelocity=val;return;}
        int delta=val-ns.getFirst().velocity();if(delta==0)return;
        edit(()->transformSelected((c,n)->new EditableNote(n.id(),n.pitch(),Math.clamp(n.velocity()+delta,1,127),n.channel(),n.start(),n.end())),"Velocity adjusted.");
    }
    private void deleteNotesOrClip(){
        if(recording)return;if(!selectedNotes.isEmpty()&&clip!=null){
            edit(()->{for(var c:noteGroups().keySet())c.notes.removeIf(n->selectedNotes.contains(n.id()));selectedNotes.clear();},"Selected notes deleted.");
        }else removeClip();
    }
    private void copyNotes(){
        var list=selected();if(list.isEmpty()){message("Select notes in the piano roll first.");return;}
        noteClipboard=List.copyOf(list);multiNoteClipboard=selectedRefs().stream().map(r->new CopiedRollNote(r.track().id,r.note())).toList();message("Copied "+list.size()+" notes.");
    }
    private void pasteNotes(){
        if(clip==null||noteClipboard.isEmpty())return;long min=noteClipboard.stream().mapToLong(EditableNote::start).min().orElse(0);
        long at=snapGrid().nearestInRange(playhead,clip.start,clip.end-1);
        edit(()->{selectedNotes.clear();
            for(var n:noteClipboard){long s=at+n.start()-min,end=s+n.end()-n.start();if(end>StudioProject.MAX_TICK)throw new IllegalArgumentException("Paste exceeds timeline limit");
                var nn=EditableNote.create(n.pitch(),n.velocity(),project.channel(track),s,end);clip.notes.add(nn);clip.end=Math.max(clip.end,end);selectedNotes.add(nn.id());}
        },"Notes pasted at cursor.");
    }
    private void selectCurrentPartNotes(){if(clip!=null){selectedNotes.clear();clip.notes.forEach(n->selectedNotes.add(n.id()));refreshSelection();}}
    private void selectAllNotes(){if(clip!=null){selectedNotes.clear();rollNotes().forEach(r->selectedNotes.add(r.note().id()));refreshSelection();}}
    /** Explicit multi-track paste retains original track identities and exact
     * relative timings. Create a phrase clip if no existing one fits the group. */
    private void pasteNotesAcrossTracks(){
        if(multiNoteClipboard.isEmpty()||clip==null)return;
        var groups=new LinkedHashMap<StudioProject.Track,List<EditableNote>>();
        long earliest=multiNoteClipboard.stream().mapToLong(r->r.note().start()).min().orElse(0),at=snapped(playhead);
        for(var copied:multiNoteClipboard){
            var t=project.tracks.stream().filter(p->p.id.equals(copied.track())).findFirst().orElse(null);
            if(t==null){message("Original paste track no longer exists; no notes changed.");return;}
            var n=copied.note();long start=at+n.start()-earliest,end=at+n.end()-earliest;
            if(start<0||end>StudioProject.MAX_TICK){message("Paste exceeds timeline limit; no notes changed.");return;}
            groups.computeIfAbsent(t,k->new ArrayList<>()).add(EditableNote.create(n.pitch(),n.velocity(),project.channel(t),start,end));
        }
        edit(()->{
            selectedNotes.clear();
            for(var group:groups.entrySet()){
                var t=group.getKey();var ns=group.getValue();long start=ns.stream().mapToLong(EditableNote::start).min().orElseThrow(),end=ns.stream().mapToLong(EditableNote::end).max().orElseThrow();
                var destination=t.clips.stream().filter(c->c.start<=start&&c.end>=end).findFirst().orElse(null);
                if(destination==null)destination=project.addClip(t,"Pasted phrase",start,end);
                destination.notes.addAll(ns);ns.forEach(n->selectedNotes.add(n.id()));
            }
        },"Pasted notes across "+groups.size()+" original track(s).");
    }
    private Integer integerPrompt(String title,String label,int value,int min,int max){
        JSpinner spinner=new JSpinner(new SpinnerNumberModel(value,min,max,1));
        JPanel panel=new JPanel(new GridLayout(0,1,4,4));panel.add(new JLabel(label));panel.add(spinner);
        if(JOptionPane.showConfirmDialog(this,panel,title,JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return null;
        try{spinner.commitEdit();return (Integer)spinner.getValue();}catch(Exception e){error(e);return null;}
    }
    private void transposeClips(Collection<StudioProject.Clip> clips,int semitones){
        if(semitones==0||clips.isEmpty())return;
        var targets=List.copyOf(clips);
        if(targets.stream().flatMap(c->c.notes.stream()).anyMatch(n->n.pitch()+semitones<0||n.pitch()+semitones>127)){message("Transpose would exceed MIDI pitch range; no notes changed.");return;}
        edit(()->{targets.forEach(c->StudioNoteTools.transpose(c,Set.of(),semitones));piano.fitPitch();},"Transposed "+targets.size()+" clip(s) by "+semitones+" semitones.");
    }
    private void transposeDialog(Collection<StudioProject.Clip> clips,String scope){
        var octaves=new JSpinner(new SpinnerNumberModel(0,-10,10,1));var semitones=new JSpinner(new SpinnerNumberModel(0,-11,11,1));
        var panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Octaves (+/−)"));panel.add(octaves);panel.add(new JLabel("Additional semitones (+/−)"));panel.add(semitones);
        panel.add(new JLabel("Changes written notes"));panel.add(new JLabel("Undoable; LOTRO range is checked separately."));
        if(JOptionPane.showConfirmDialog(this,panel,"Transpose "+scope,JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)try{octaves.commitEdit();semitones.commitEdit();transposeClips(clips,12*(Integer)octaves.getValue()+(Integer)semitones.getValue());}catch(Exception e){error(e);}
    }
    private void transposeNotes(){
        if(clip==null)return;Integer n=integerPrompt("Transpose","Semitones (+/-). Selected notes, or entire clip if none selected.",12,-127,127);
        if(n!=null)edit(()->noteGroups().forEach((c,t)->StudioNoteTools.transpose(c,selectedNotes,n)),"Notes transposed.");
    }
    private void scaleVelocities(){
        if(clip==null)return;Integer n=integerPrompt("Scale velocity","Percentage of existing velocities (selection or entire clip).",100,1,300);
        if(n!=null)edit(()->noteGroups().forEach((c,t)->StudioNoteTools.scaleVelocity(c,selectedNotes,n)),"Velocities scaled proportionally.");
    }
    private void velocityRamp(){
        if(clip==null)return;
        var mode=new JComboBox<>(new String[]{"Absolute MIDI velocity","Relative percentage (preserve accents)"});
        var first=new JSpinner(new SpinnerNumberModel(50,1,127,1));var last=new JSpinner(new SpinnerNumberModel(110,1,127,1));
        mode.addActionListener(e->{int max=mode.getSelectedIndex()==0?127:300;for(var spinner:List.of(first,last)){
            var model=(SpinnerNumberModel)spinner.getModel();model.setMaximum(max);spinner.setValue(Math.min((Integer)spinner.getValue(),max));
        }});
        var panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Ramp type"));panel.add(mode);panel.add(new JLabel("First attack"));panel.add(first);panel.add(new JLabel("Last attack"));panel.add(last);panel.add(new JLabel("Linear over song time"));panel.add(new JLabel("Selection / current clip"));
        if(JOptionPane.showConfirmDialog(this,panel,"Written note velocity ramp",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)try{
            first.commitEdit();last.commitEdit();var groups=noteGroups();var ids=Set.copyOf(selectedNotes);int a=(Integer)first.getValue(),b=(Integer)last.getValue();
            edit(()->StudioTransforms.ramp(groups,ids,a,b,mode.getSelectedIndex()==1),"Note velocity ramp applied.");
        }catch(Exception ex){error(ex);}
    }
    private void gateNotes(){
        if(clip==null)return;
        Integer n=integerPrompt("Gate note lengths","Length as a percentage (50 = half, 100 = unchanged). LOTRO timing warnings still apply.",80,1,400);
        if(n!=null&&n!=100){var groups=noteGroups();var selection=Set.copyOf(selectedNotes);edit(()->StudioTransforms.gate(groups,selection,n),"Note lengths changed; attacks preserved.");}
    }
    private void swingNotes(){
        if(clip==null)return;
        if(snapDiv%2!=0){message("Select an even snap division (e.g. 1/8 or 1/16) for swing.");return;}
        Integer n=integerPrompt("Swing grid attacks","Swing ratio (50 = straight, 67 = triplet feel). Only exact offbeat snap positions move.",67,50,75);
        if(n!=null&&n!=50){var groups=noteGroups();var selection=Set.copyOf(selectedNotes);var grid=snapGrid();
            edit(()->StudioTransforms.swing(groups,selection,grid,n),"Swing applied to eligible offbeats; pinned chords and clip limits preserved.");
        }
    }
    private void humanizeNotes(){
        if(clip==null)return;
        JSpinner timing=new JSpinner(new SpinnerNumberModel(18,0,480,1)),vel=new JSpinner(new SpinnerNumberModel(6,0,63,1));
        JCheckBox preserve=new JCheckBox("Keep simultaneous attacks together",true);
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));JLabel timingLabel=new JLabel("Timing variation ± ticks");timingLabel.setToolTipText("Even chord-preserving timing changes can create LOTRO minimum-gap warnings.");timing.setToolTipText(timingLabel.getToolTipText());panel.add(timingLabel);panel.add(timing);panel.add(new JLabel("Velocity variation ± units"));panel.add(vel);panel.add(preserve);panel.add(new JLabel("Recommended for ABC chords"));
        panel.add(new JLabel("ABC: timing = 0 is safest"));panel.add(new JLabel("Timing warnings still apply."));
        if(JOptionPane.showConfirmDialog(this,panel,"Humanize selected notes / clip",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
            try{
                timing.commitEdit();vel.commitEdit();int dt=(Integer)timing.getValue(),dv=(Integer)vel.getValue();var groups=noteGroups();var selection=Set.copyOf(selectedNotes);long seed=System.nanoTime();
                edit(()->{if(preserve.isSelected())StudioTransforms.humanize(groups,selection,dt,dv,seed);else groups.forEach((c,t)->StudioNoteTools.humanize(c,selection,dt,dv,seed^c.id.getLeastSignificantBits()));},"Humanized; note lengths preserved.");
            }catch(Exception e){error(e);}
        }
    }
    private void fitNotes(){if(clip!=null)edit(()->{noteGroups().forEach((c,t)->StudioNoteTools.fitRange(t,c,selectedNotes));piano.fitPitch();},"Folded notes by octaves into playable LOTRO range.");}
    private void scaleGuide(){
        JComboBox<String> root=new JComboBox<>(PITCH_CLASSES),type=new JComboBox<>(SCALE_NAMES);root.setSelectedIndex(scaleRoot);type.setSelectedIndex(scaleType);
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Root"));panel.add(root);panel.add(new JLabel("Scale"));panel.add(type);
        if(JOptionPane.showConfirmDialog(this,panel,"Scale guide (visual only)",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){scaleRoot=root.getSelectedIndex();scaleType=type.getSelectedIndex();piano.repaint();}
    }
    private void fitScale(){
        if(clip==null)return;var root=new JComboBox<>(PITCH_CLASSES);root.setSelectedIndex(scaleRoot);var type=new JComboBox<>(Arrays.copyOfRange(SCALE_NAMES,1,SCALE_NAMES.length));type.setSelectedIndex(Math.max(0,scaleType-1));
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Scale root"));panel.add(root);panel.add(new JLabel("Scale"));panel.add(type);panel.add(new JLabel("Nearest playable pitch"));panel.add(new JLabel("Selection or current clip"));
        if(JOptionPane.showConfirmDialog(this,panel,"Fit pitches to scale",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)edit(()->{noteGroups().forEach((c,t)->StudioNoteTools.transform(c,selectedNotes,n->n.move(StudioPatterns.fitPitch(t,n.pitch(),root.getSelectedIndex(),SCALES[type.getSelectedIndex()+1])-n.pitch(),0)));scaleRoot=root.getSelectedIndex();scaleType=type.getSelectedIndex()+1;piano.fitPitch();},"Notes fitted to scale.");
    }
    private void repeatPhrase(){phraseLibrary();}
    private void chordProgression(){
        if(track==null||recording)return;
        var target=track;
        var root=new JComboBox<>(PITCH_CLASSES);root.setSelectedIndex(scaleRoot);
        var scale=new JComboBox<>(StudioProgressions.Scale.values());
        var degrees=new JComboBox<>(new String[]{"1 5 6 4","1 4 5 1","2 5 1","1 6 4 5","1 6 3 7","1 4 5 1 6 7 1"});degrees.setEditable(true);degrees.setToolTipText("Enter custom scale degrees 1–7, separated by spaces");
        var register=new JComboBox<>(java.util.stream.IntStream.rangeClosed(0,127).filter(p->StudioIO.playable(target,p)).boxed().toArray(Integer[]::new));
        register.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){return super.getListCellRendererComponent(l,v==null?"":pitchName((Integer)v),i,selected,focus);}});
        int preferred=selected().isEmpty()?54+target.instrument().octaveDelta*12:selected().getFirst().pitch();
        if(register.getItemCount()==0){message("No playable pitches on this instrument.");return;}
        register.setSelectedItem(java.util.stream.IntStream.range(0,register.getItemCount()).mapToObj(register::getItemAt).min(Comparator.comparingInt(p->Math.abs(p-preferred))).orElse(register.getItemAt(0)));
        var seventh=new JCheckBox("Seventh chords");var close=new JCheckBox("Use inversions for close voice leading",true);
        var pattern=new JComboBox<>(StudioPatterns.Pattern.values());var duration=new JComboBox<>(new String[]{"1 bar","1/2 bar","1/4 bar"});
        var panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Destination"));panel.add(new JLabel(target.name));panel.add(new JLabel("Key"));panel.add(root);panel.add(new JLabel("Scale"));panel.add(scale);panel.add(new JLabel("Scale degrees (editable)"));panel.add(degrees);panel.add(new JLabel("Preferred register"));panel.add(register);panel.add(seventh);panel.add(close);panel.add(new JLabel("Chord pattern"));panel.add(pattern);panel.add(new JLabel("Duration per chord"));panel.add(duration);
        panel.add(new JLabel("Starts at next chord-grid boundary"));panel.add(new JLabel("Follows meter changes; creates a clip"));
        if(JOptionPane.showConfirmDialog(this,panel,"Insert diatonic chord progression",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        try{
            var result=StudioProgressions.build(project,target,root.getSelectedIndex(),(Integer)register.getSelectedItem(),(StudioProgressions.Scale)scale.getSelectedItem(),StudioProgressions.degrees(String.valueOf(degrees.getEditor().getItem())),seventh.isSelected(),close.isSelected(),(StudioPatterns.Pattern)pattern.getSelectedItem(),1<<duration.getSelectedIndex(),playhead,defaultVelocity);
            var phrase=new StudioPhrase(PITCH_CLASSES[root.getSelectedIndex()]+" "+scale.getSelectedItem()+" progression",result.phrase().length(),result.phrase().notes());
            edit(()->select(target,phrase.insert(project,target,result.start())),"Chord progression inserted.");
        }catch(Exception ex){error(ex);}
    }
    private void insertChord(){
        if(clip==null)return;if(playhead<clip.start||playhead>=clip.end){message("Place the playhead inside the selected clip before inserting a chord.");return;}
        String[] names={"Major","Minor","Diminished","Augmented","Sus2","Sus4","Major 7","Minor 7","Dominant 7","Power fifth"};
        int[][] intervals={{0,4,7},{0,3,7},{0,3,6},{0,4,8},{0,2,7},{0,5,7},{0,4,7,11},{0,3,7,10},{0,4,7,10},{0,7}};
        JComboBox<String> quality=new JComboBox<>(names);var invert=new JSpinner(new SpinnerNumberModel(0,0,2,1));var pattern=new JComboBox<>(StudioPatterns.Pattern.values());
        int root=selected().isEmpty()?48+track.instrument().octaveDelta*12:selected().getFirst().pitch();
        Integer[] roots=java.util.stream.IntStream.rangeClosed(0,127).filter(p->StudioIO.playable(track,p)).boxed().toArray(Integer[]::new);
        JComboBox<Integer> pitch=new JComboBox<>(roots);pitch.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){return super.getListCellRendererComponent(l,v==null?"":piano.keyLabel(track,(Integer)v).replace("D#","Eb").replace("G#","Ab").replace("A#","Bb"),i,selected,focus);}});
        pitch.setSelectedItem(Arrays.stream(roots).min(Comparator.comparingInt(p->Math.abs(p-root))).orElse(null));
        Runnable updateRoots=()->{
            Integer previous=(Integer)pitch.getSelectedItem();int desired=previous==null?root:previous;
            Integer[] valid=Arrays.stream(roots).filter(p->Arrays.stream(StudioPatterns.inversion(intervals[quality.getSelectedIndex()],(Integer)invert.getValue())).allMatch(i->StudioIO.playable(track,p+i))).toArray(Integer[]::new);
            pitch.setModel(new DefaultComboBoxModel<>(valid));pitch.setSelectedItem(Arrays.stream(valid).min(Comparator.comparingInt(p->Math.abs(p-desired))).orElse(null));
        };quality.addActionListener(e->{int max=intervals[quality.getSelectedIndex()].length-1;var model=(SpinnerNumberModel)invert.getModel();model.setMaximum(max);if((Integer)invert.getValue()>max)invert.setValue(max);updateRoots.run();});invert.addChangeListener(e->updateRoots.run());updateRoots.run();
        JComboBox<String> lengths=new JComboBox<>(new String[]{"1/16","1/8","1/4","1/2","1 bar"});lengths.setSelectedIndex(2);
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Root note"));panel.add(pitch);panel.add(new JLabel("Chord"));panel.add(quality);panel.add(new JLabel("Inversion"));panel.add(invert);panel.add(new JLabel("Pattern"));panel.add(pattern);panel.add(new JLabel("Total duration"));panel.add(lengths);
        if(JOptionPane.showConfirmDialog(this,panel,"Insert chord at playhead",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
            try{if(pitch.getSelectedItem()==null)throw new IllegalArgumentException("No playable root for this chord and instrument.");int p=(Integer)pitch.getSelectedItem();invert.commitEdit();int[] voicing=StudioPatterns.inversion(intervals[quality.getSelectedIndex()],(Integer)invert.getValue());if(Arrays.stream(voicing).anyMatch(i->!StudioIO.playable(track,p+i)))throw new IllegalArgumentException("This chord does not fit the instrument range. Choose a lower root or a different chord.");long[] durations={240,480,960,1920,project.meterMap().at(playhead).end()-project.meterMap().at(playhead).start()};long at=snapGrid().nearestInRange(playhead,clip.start,clip.end-1);
                edit(()->{var notes=StudioPatterns.insert(track,clip,project.channel(track),p,voicing,(StudioPatterns.Pattern)pattern.getSelectedItem(),at,durations[lengths.getSelectedIndex()],defaultVelocity);
                    selectedNotes.clear();notes.forEach(n->selectedNotes.add(n.id()));piano.fitPitch();},"Chord inserted.");
            }catch(Exception e){error(e);}
        }
    }
    private void quantize(){
        if(clip==null)return;
        edit(()->noteGroups().keySet().forEach(c->c.notes.replaceAll(n->selectedNotes.isEmpty()||selectedNotes.contains(n.id())?n.move(0,snapGrid().nearestInRange(n.start(),c.start,Math.max(c.start,c.end-(n.end()-n.start())))-n.start()):n)),"Note starts quantized.");
    }
    private void navigateBars(int bars){
        if(recording||recordArming||rulerDragging){message("Stop recording or finish scrubbing before navigating bars.");return;}
        navigateTo(project.meterMap().navigate(playing?audio.tick():playhead,bars));
    }
    private void navigateMarker(int direction){
        long at=playing?audio.tick():playhead;
        var marker=project.markers.stream().mapToLong(StudioProject.Marker::tick).filter(t->direction<0?t<at:t>at);
        var next=direction<0?marker.max():marker.min();if(next.isPresent())navigateTo(next.getAsLong());
    }
    private void jog(int delta,boolean bars){
        if(delta==0)return;long at=playing?audio.tick():playhead;
        if(bars){navigateBars(delta);return;}
        var map=project.meterMap();
        for(int i=0;i<Math.abs(delta);i++){
            var bar=map.at(at);long start=bar.start()+(at-bar.start())/bar.beat()*bar.beat();
            if(delta>0)at=Math.min(bar.end(),start+bar.beat());
            else if(at>start)at=start;else if(start>bar.start())at=start-bar.beat();
            else if(at>0){var prev=map.at(at-1);at=prev.start()+(at-1-prev.start())/prev.beat()*prev.beat();}
            at=Math.clamp(at,0,StudioProject.MAX_TICK);
        }
        navigateTo(at);
    }
    private void setLoop(boolean enabled){
        if(recording||recordArming||enabled&&playing&&automationWriteMode!=StudioAutomationWrite.Mode.READ&&!automationLayers.isEmpty()){if(loopButton!=null)loopButton.setSelected(loop);message("Stop recording or the automation write pass before changing loop.");return;}
        loop=enabled;if(loopButton!=null)loopButton.setSelected(loop);
        if(playing){pauseTransport();playTransport();}syncMidiFeedback();
    }
    private void setPunch(boolean enabled){
        if(recording||recordArming)return;
        if(enabled&&timeRange==null){message("Select a punch range on the arrangement ruler first.");return;}
        punchEnabled=enabled;message(enabled?"Punch recording enabled.":"Punch recording disabled.");syncMidiFeedback();
    }
    private void navigateTo(long target){
        if(recording||recordArming||rulerDragging){message("Stop recording or finish scrubbing before navigating.");return;}
        // Do not silently wrap a requested seek to the song or loop start.
        if(playing&&(target>=project.songEnd()||loop&&clip!=null&&(target<clip.start||target>=clip.end)))pauseTransport();
        seek(target);
        var vp=timelineScroll.getViewport();var preferred=timeline.getPreferredSize();
        if(preferred.width>vp.getViewSize().width)vp.setViewSize(new Dimension(preferred.width,Math.max(preferred.height,vp.getExtentSize().height)));
        timeline.revalidate();followViewport(timelineScroll,timeline.x(playhead),0);
        if(clip!=null&&playhead>=clip.start&&playhead<=clip.end)followViewport(pianoScroll,piano.x(playhead),piano.KEY);
    }
    private void seek(long tick){
        if(recording)return;cancelCountIn();boolean resume=playing;if(resume)pauseTransport();playhead=Math.clamp(tick,0,StudioProject.MAX_TICK);updatePosition();timeline.repaint();piano.repaint();if(showTrackPolyphony)headers.repaint();if(resume)playTransport();
    }
    private void updatePosition(){
        var meter=project.meterAt(playhead);meterLabel.setText(meter.numerator()+"/"+meter.denominator());totalGraph.repaint();position.setText(barBeat(playhead)+" / "+totalBars+" bars");
        time.setText(StudioStats.time(project.secondsAt(playhead))+" / "+totalTime+" • "+project.bpm(playhead)+" BPM");
    }
    private void followPlayhead(){
        if(!followToggle.isSelected()||rulerDragging)return;
        followViewport(timelineScroll,timeline.x(playhead),0);
        if(clip!=null&&playhead>=clip.start&&playhead<=clip.end)followViewport(pianoScroll,piano.x(playhead),piano.KEY);
    }
    private void followViewport(JScrollPane pane,int x,int pinned){
        var vp=pane.getViewport();int left=vp.getViewPosition().x,w=vp.getExtentSize().width;
        if(w<=pinned+20)return;
        if(x<left+pinned||x>left+w-22){
            int target=Math.clamp(x-pinned-24,0,Math.max(0,vp.getViewSize().width-w));
            vp.setViewPosition(new Point(target,vp.getViewPosition().y));
        }
    }
    private void beginRulerDrag(long at){
        if(recording)return;cancelCountIn();rulerResume=playing;if(playing)pauseTransport();
        rulerDragging=true;moveRulerDrag(at);
    }
    private void moveRulerDrag(long at){
        playhead=Math.clamp(at,0,StudioProject.MAX_TICK);updatePosition();timeline.repaint();piano.repaint();if(showTrackPolyphony)headers.repaint();
    }
    private void endRulerDrag(){
        if(!rulerDragging)return;rulerDragging=false;if(rulerResume)playTransport();rulerResume=false;
    }
    private String barBeat(long tick){
        var bar=project.meterMap().at(tick);long offset=tick-bar.start(),beat=bar.beat();
        var text=StudioText.number(new StringBuilder(20),bar.index()+1,3,'0').append(" : ");
        StudioText.number(text,offset/beat+1,2,'0').append(" : ");
        return StudioText.number(text,offset%beat,3,'0').toString();
    }
    private void togglePlayback(){
        if(playing||countInTimer!=null){pauseTransport();return;}
        if(countInBars==0||recording){playTransport();return;}
        if(track==null){message("Create a track first.");return;}
        if(playhead>=project.songEnd())playhead=0;
        if(loop&&clip!=null&&(playhead<clip.start||playhead>=clip.end))playhead=clip.start;
        startCountIn(countInBars,this::playTransport);
    }
    private void startCountIn(int bars,Runnable next){
        if(bars==0){next.run();return;}
        try{
            audio.prepareClick();var meter=project.meterAt(playhead);int beats=bars*meter.numerator();
            int interval=Math.max(1,(int)Math.round(60000.0/project.bpm(playhead)*4/meter.denominator()));
            int[] elapsed={0};audio.click(true);play.setText("Cancel");message("Count-in 1 / "+beats);
            countInTimer=new javax.swing.Timer(interval,e->{
                int n=++elapsed[0];
                if(n>=beats){cancelCountIn();next.run();}
                else{audio.click(n%meter.numerator()==0);message("Count-in "+(n+1)+" / "+beats);}
            });countInTimer.start();
        }catch(Exception e){cancelCountIn();error(e);}
    }
    private void cancelCountIn(){
        if(countInTimer!=null){countInTimer.stop();countInTimer=null;audio.stop();play.setText("Play");}
        if(recordArming){recordArming=false;record.setText("● Record");}
    }
    private void playTransport(){
        if(playing)return;if(track==null){message("Create a track first.");return;}
        if(!recording&&loop&&automationWriteMode!=StudioAutomationWrite.Mode.READ&&!automationLayers.isEmpty()){message("Disable clip loop or choose Read before an automation write pass.");return;}
        try{
            if(!recording&&playhead>=project.songEnd())playhead=0;
            boolean lp=loop&&!recording&&clip!=null;audio.play(recordingPlaybackProject(),playhead,lp,lp?clip.start:0,lp?clip.end:0,metronome);playing=true;play.setText("Pause");message(recording?"Recording MIDI input…":"Playing");if(!recording)beginAutomationPass();syncMidiFeedback();
        }catch(Exception e){playing=false;error(e);}
    }
    private void pauseTransport(){
        cancelCountIn();
        if(recording){stopTransport();return;}
        if(playing)playhead=audio.tick();finishAutomationPass(playhead);audio.stop();playing=false;play.setText("Play");message("Paused.");updatePosition();syncMidiFeedback();
    }
    private void stopTransport(){
        cancelCountIn();
        long at=playing?audio.tick():playhead;
        if(recording){
            finishTake(at);
        }
        finishAutomationPass(at);audio.stop();inputSustain.clear();playing=false;play.setText("Play");playhead=0;updatePosition();timeline.repaint();piano.repaint();if(showTrackPolyphony)headers.repaint();message("Stopped.");syncMidiFeedback();
    }
    void repaintPlayhead(long old,long next){
        if(old==next)return;
        repaintCursor(timeline,timeline.x(old),timeline.x(next));
        if(clip!=null){
            if(old>=clip.start&&old<=clip.end)piano.repaint(piano.x(old)-8,0,17,piano.getHeight());
            if(next>=clip.start&&next<=clip.end)piano.repaint(piano.x(next)-8,0,17,piano.getHeight());
        }
    }
    private static void repaintCursor(JComponent canvas,int before,int after){
        canvas.repaint(before-8,0,17,canvas.getHeight());
        if(before!=after)canvas.repaint(after-8,0,17,canvas.getHeight());
    }
    private void tick(){
        if(playing){
            long previous=playhead;boolean liveEdit=recording||automationPassCheckpoint||!automationWrites.isEmpty();
            playhead=audio.tick();if(!recording)advanceAutomationPass(playhead,System.nanoTime());
            if(recording&&recordingSession!=null&&playhead>=recordingSession.range.end()){long end=recordingSession.range.end();audio.stop();playing=false;playhead=end;finishTake(end);play.setText("Play");message("Recording range finished.");}
            else if(!audio.running()){
                if(recording)finishTake(playhead);else finishAutomationPass(playhead);
                playing=false;play.setText("Play");message("Playback ended.");
            }
            updatePosition();
            if(liveEdit||recording||automationPassCheckpoint||!automationWrites.isEmpty()){timeline.repaint();piano.repaint();}
            else repaintPlayhead(previous,playhead);
            if(showTrackPolyphony)headers.repaint();followPlayhead();
        }
        syncMidiFeedback();
        if(midiDiagnosticsPending&&(System.nanoTime()-lastLearnEdit>150_000_000L)){midiDiagnosticsPending=false;refreshDiagnostics();refreshStats();timeline.repaint();}
        var pcm=audio.pcmLevel();if(stereoMeter.setLevel(pcm)||options.pcmMonitor&&pcmInfo.getText().isEmpty()||!options.pcmMonitor&&!pcmInfo.getText().isEmpty()){
            String text=!options.pcmMonitor?"":pcm==null?"PCM meters idle":String.format(Locale.ROOT,"PCM L %.1f / R %.1f dBFS · RMS %.1f / %.1f",pcm.leftPeak(),pcm.rightPeak(),pcm.leftRms(),pcm.rightRms());
            if(!text.equals(pcmInfo.getText()))pcmInfo.setText(text);
        }
        long now=System.nanoTime();
        for(var t:project.tracks){int route=project.route(t);var pcmTrack=trackPcmMeters.get(t.id);if(pcmTrack!=null)pcmTrack.setLevel(audio.trackPcmLevel(route));var m=meters.get(t.id);if(m!=null)m.pulse(audio.takePeak(route),audio.heldVelocity(route),now);}
        if(midiCapture==null&&!soundfontSetupActive)midiDisplay.activity(audio.midiPorts,midiProfiles,project.tracks.size(),i->{var meter=meters.get(project.tracks.get(i).id);return meter==null?0:(int)Math.ceil(meter.value);},System.nanoTime());
    }
    private void connectInput(){
        if(recording||recordArming||playing)return;var inputs=StudioMidiPorts.ports(true).stream().filter(p->{var c=audio.midiPorts.get(p.id());return c==null||c.keyboard();}).toList();
        if(inputs.isEmpty()){JOptionPane.showMessageDialog(this,"No MIDI controller inputs detected. Connect a USB MIDI device and try again.");return;}
        var selected=(StudioMidiPorts.Port)JOptionPane.showInputDialog(this,"Musical keyboard input (notes and sustain)","Connect MIDI keyboard",JOptionPane.QUESTION_MESSAGE,null,inputs.toArray(),inputs.getFirst());
        if(selected==null)return;
        try{if(!playing)audio.stop();inputSustain.clear();audio.midiPorts.connect(selected,null,true,this::enqueueMidi);midiConnections.remember(selected,null,true);updateMidiStatus();message("Keyboard connected. Arm a track to monitor and record.");}
        catch(Exception e){error(e);}
    }
    private static final String SOUNDFONT_DEFERRED="soundfont.setup.deferred";
    private void updateSoundfontStatus(String description){
        soundInfo.setText(audio.mode());headers.repaint();piano.repaint();message(description);
    }
    /** Only real desktop startup invokes this, not headless regressions or the package probe. */
    void initializeSoundfontPreview(){
        if(!StudioDesktop.isSoundfontFile(StudioDesktop.soundfont())){
            audio.setSoundbank(null,false);
            updateSoundfontStatus("General MIDI preview; set up LOTRO instruments from Transport.");
        }
    }
    private void offerSoundfontSetup(){
        if(!StudioDesktop.isSoundfontFile(StudioDesktop.soundfont())&&!options.prefs.getBoolean(SOUNDFONT_DEFERRED,false))setupSoundfont(true);
    }
    private void selectGeneralMidi(boolean defer){
        stopTransport();audio.setSoundbank(null,false);
        if(defer)options.prefs.putBoolean(SOUNDFONT_DEFERRED,true);
        updateSoundfontStatus("General MIDI preview selected.");
    }
    private void selectInstalledSoundfont(){
        if(!StudioDesktop.isSoundfontFile(StudioDesktop.soundfont())){setupSoundfont(false);return;}
        stopTransport();audio.useBundled();options.prefs.remove(SOUNDFONT_DEFERRED);
        updateSoundfontStatus("Installed LOTRO SoundFont selected (application or user folder).");
    }
    private void setupSoundfont(boolean startup){
        if(soundfontSetupActive)return;
        if(playing||recording||recordArming||exporting||midiFeedback.anyTouched()){
            message("Stop playback, recording or export and release faders before SoundFont setup.");return;
        }
        if(StudioDesktop.isSoundfontFile(StudioDesktop.soundfont())){
            selectInstalledSoundfont();
            if(!startup)JOptionPane.showMessageDialog(this,"A valid LOTRO SoundFont is already installed. No download needed.");
            return;
        }
        try{
            var bank=StudioSoundfontInstaller.distribution();
            soundfontSetupActive=true;
            var result=StudioSoundfontSetup.show(this,bank,StudioDesktop.userSoundfont());
            if(result==StudioSoundfontSetup.Result.INSTALLED)selectInstalledSoundfont();
            else if(result==StudioSoundfontSetup.Result.GENERAL_MIDI||startup)selectGeneralMidi(true);
        }catch(Exception e){
            if(startup)selectGeneralMidi(true);
            error(e);
        }finally{soundfontSetupActive=false;}
    }
    private void chooseSoundfont(){
        var f=chooser("SoundFont 2 (.sf2)","sf2");
        if(f.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){
            if(!StudioDesktop.isSoundfontFile(f.getSelectedFile())){error(new IOException("Select a complete SF2 file, not a Git LFS pointer or partial download."));return;}
            stopTransport();audio.setSoundbank(f.getSelectedFile(),true);updateSoundfontStatus("LOTRO SoundFont selected. It will load on playback.");
        }
    }
    private void recordingSettings(){
        if(recording||recordArming)return;
        var mode=new JComboBox<>(StudioRecording.Mode.values());mode.setSelectedItem(options.recordingMode);
        var latency=new JSpinner(new SpinnerNumberModel(options.recordingLatencyMillis,-250,500,1));
        var count=new JSpinner(new SpinnerNumberModel(options.recordingCountIn,0,2,1));
        var punch=new JCheckBox("Punch in/out at selected time range",punchEnabled);
        JPanel panel=new JPanel(new GridLayout(0,2,8,6));panel.add(new JLabel("Recording mode"));panel.add(mode);panel.add(new JLabel("Input latency compensation (ms)"));panel.add(latency);panel.add(new JLabel("Recording count-in (bars)"));panel.add(count);panel.add(punch);panel.add(new JLabel("Shift+drag arrangement ruler to select range"));var controllers=new JCheckBox("Record MIDI automation",options.recordControllers);panel.add(controllers);panel.add(new JLabel("CC, pitch bend, pressure on armed track"));
        if(JOptionPane.showConfirmDialog(this,panel,"Recording settings",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)try{latency.commitEdit();count.commitEdit();options.recordingMode=(StudioRecording.Mode)mode.getSelectedItem();options.recordingLatencyMillis=(Integer)latency.getValue();options.recordingCountIn=(Integer)count.getValue();punchEnabled=punch.isSelected();options.recordControllers=controllers.isSelected();options.save();}catch(Exception e){error(e);}
    }
    private void startRecording(){
        cancelCountIn();
        if(playing)pauseTransport();
        if(!audio.hasInput()){connectInput();if(!audio.hasInput())return;}
        var t=project.tracks.stream().filter(x->x.armed).findFirst().orElse(null);
        if(t==null){message("Arm a track in the mixer or track list first.");return;}
        if(punchEnabled&&timeRange==null){message("Select a punch range with Shift+drag on the arrangement ruler.");return;}
        if(playhead>=StudioProject.MAX_TICK){message("Move the playhead earlier before recording.");return;}
        var range=punchEnabled?timeRange:new StudioRecording.Range(playhead,Math.min(StudioProject.MAX_TICK,Math.max(project.songEnd(),playhead+project.bar()*16)));
        if(punchEnabled&&playhead>=range.start())playhead=range.start();
        recordArming=true;record.setText("● Count-in");
        startCountIn(options.recordingCountIn,()->beginRecording(t,range));
    }
    private void beginRecording(StudioProject.Track t,StudioRecording.Range range){
        recordArming=false;inputSustain.clear();
        try{
            checkpoint();var take=project.addClip(t,"MIDI take",range.start(),range.end());
            recordingSession=new StudioRecording(project,t,take,range,options.recordingMode,options.recordingLatencyMillis);
            track=t;clip=take;selectedNotes.clear();piano.fitPitch();recording=true;refreshAll();playTransport();
            if(!playing){t.clips.remove(take);recordingSession=null;recording=false;record.setText("● Record");selectFirst();refreshAll();return;}
            record.setText("● Recording");message("Recording to "+t.name+" • "+options.recordingMode+" • stop to finish the take.");
        }catch(Exception e){recording=false;recordingSession=null;record.setText("● Record");error(e);}
    }
    private StudioProject recordingPlaybackProject()throws Exception{
        var session=recordingSession;if(!recording||session==null||session.mode!=StudioRecording.Mode.REPLACE)return project;
        var snapshot=StudioIO.decode(StudioIO.bytes(project));var t=snapshot.tracks.get(project.tracks.indexOf(session.track));
        for(var c:t.clips)if(!c.id.equals(session.take.id))StudioRecording.erase(c,session.range.start(),session.range.end());
        return snapshot;
    }
    private void enqueueMidi(StudioMidiPorts.Event event){
        long receivedAt=System.nanoTime(),at=playing?audio.tick():playhead;var session=recordingSession;
        SwingUtilities.invokeLater(()->{
            if(!audio.midiPorts.active(event))return;
            midiMonitor.accept(event.port().name(),event.keyboard(),event.message());
            if(soundfontSetupActive)return;
            if(event.keyboard())inputNote(event.message(),at,session);
            else if(midiCapture!=null){if(midiCapture.port.id().equals(event.port().id()))midiCapture.accept(event.message());}
            else surfaceInput(event.port().id(),event.port().name(),event.message(),at,session,receivedAt);
        });
    }
    private void updateMidiStatus(){
        var keyboard=audio.midiPorts.keyboard();long surfaces=audio.midiPorts.connections().stream().filter(c->!c.keyboard()).count();
        refreshSurfaceLayerIndicator();
        inputInfo.setText("MIDI: "+(keyboard==null?"no keyboard":keyboard.input().info().getName())+(surfaces==0?"":" · "+surfaces+" surface"+(surfaces==1?"":"s"))+(automationLayers.isEmpty()?"":" · Auto "+automationLayers.size()));
        inputInfo.setToolTipText(audio.midiPorts.connections().stream().map(c->c.input().name()+(!c.keyboard()?(automationLayers.contains(c.input().id())?" · Automation: "+StudioAutomation.label(selectedSurfaceLane()):" · Mixer"):"")+(midiProfiles.enabled(c.input().id())?" · tracks "+midiProfiles.firstTrack(c.input().id())+"–"+(midiProfiles.firstTrack(c.input().id())+7):"")).collect(java.util.stream.Collectors.joining(" | ")));
    }
    private void disconnectMidi(){
        stopTransport();for(var c:audio.midiPorts.connections()){clearMidiInputState(c.input().id());midiFeedback.clear(c.input().id());midiDisplay.clear(c.input().id());}
        audio.disconnect();midiConnections.forgetAll();midiCapture=null;updateMidiStatus();
    }
    private void surfaceDialog(){
        if(recording||recordArming||playing){message("Stop playback before changing MIDI connections.");return;}
        while(true){
            var inputs=StudioMidiPorts.ports(true).stream().filter(p->{var c=audio.midiPorts.get(p.id());return c==null||!c.keyboard();}).toList();
            var in=new JComboBox<>(inputs.toArray(StudioMidiPorts.Port[]::new));
            var outputs=new ArrayList<Object>();outputs.add("None (input only)");outputs.addAll(StudioMidiPorts.ports(false));
            var out=new JComboBox<>(outputs.toArray());var connected=new JTextArea(5,48);connected.setEditable(false);
            connected.setText(audio.midiPorts.connections().stream().map(c->(c.keyboard()?"Keyboard: ":"Surface: ")+c.input().name()+(c.output()==null?"":" → "+c.output().name())).collect(java.util.stream.Collectors.joining("\n")));
            Runnable sync=()->{var p=(StudioMidiPorts.Port)in.getSelectedItem();var c=p==null?null:audio.midiPorts.get(p.id());out.setSelectedIndex(0);if(c!=null&&c.output()!=null)for(int i=1;i<out.getItemCount();i++)if(((StudioMidiPorts.Port)out.getItemAt(i)).id().equals(c.output().id()))out.setSelectedIndex(i);};
            in.addActionListener(e->sync.run());sync.run();
            var panel=new JPanel(new BorderLayout(8,8));var form=new JPanel(new GridLayout(0,1,4,4));
            form.add(new JLabel("Control surface input (not the musical keyboard)"));form.add(in);
            form.add(new JLabel("Optional feedback output: explicitly select the SAME physical surface"));form.add(out);
            form.add(new JLabel("Choose None for input only. Connections are remembered; configure presets in MIDI surface profiles."));panel.add(form,BorderLayout.NORTH);panel.add(new JScrollPane(connected));
            Object[] buttons={"Connect / update","Disconnect selected","Manage saved surfaces…","Close"};
            int answer=JOptionPane.showOptionDialog(this,panel,"MIDI control surfaces",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,buttons,buttons[0]);
            if(answer==2){savedSurfacesDialog();continue;}
            if(answer!=0&&answer!=1)return;var port=(StudioMidiPorts.Port)in.getSelectedItem();if(port==null)continue;
            if(!surfaceManagementReady(port.id()))continue;
            try{
                if(answer==1){audio.midiPorts.disconnect(port.id());midiConnections.forget(port.id());}
                else{var output=out.getSelectedItem() instanceof StudioMidiPorts.Port p?p:null;audio.midiPorts.connect(port,output,false,this::enqueueMidi);midiConnections.remember(port,output,false);}
                midiFeedback.clear(port.id());midiDisplay.clear(port.id());clearMidiInputState(port.id());updateMidiStatus();
                message(answer==1?"Surface disconnected.":"Surface connected. Configure a surface profile or use MIDI Learn.");
            }catch(Exception ex){error(ex);}
        }
    }
    private StudioSavedSurfaces savedSurfaces(){
        return new StudioSavedSurfaces(midiConnections,midiProfiles,midiLearn,midiDisplay,audio.midiPorts);
    }
    private boolean surfaceManagementReady(String selected){
        // A powered-off controller may have lost its final touch-release
        // packet. Allow explicitly repairing that missing port, but never
        // change routing while another surface is being touched or recording.
        boolean missing=StudioMidiPorts.ports(true).stream().noneMatch(p->p.id().equals(selected));
        if(playing||recording||recordArming||!automationWrites.isEmpty()||midiCapture!=null||midiFeedback.anyTouchedExcept(missing?selected:null)){
            message("Stop transport and release all connected faders before managing saved surfaces.");return false;
        }
        return true;
    }
    private void savedSurfacesDialog(){
        if(playing||recording||recordArming){message("Stop transport before managing saved surfaces.");return;}
        var manager=savedSurfaces();
        while(true){
            var inputs=StudioMidiPorts.ports(true);var outputs=StudioMidiPorts.ports(false);
            var entries=manager.entries(inputs,outputs);
            if(entries.isEmpty()){JOptionPane.showMessageDialog(this,"No saved control surfaces. Connect a surface first.","Manage saved surfaces",JOptionPane.INFORMATION_MESSAGE);return;}
            var list=new JList<>(entries.toArray(StudioSavedSurfaces.Entry[]::new));
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setVisibleRowCount(Math.min(7,entries.size()));
            var details=new JTextArea(3,60);details.setEditable(false);details.setLineWrap(true);details.setWrapStyleWord(true);
            Runnable refresh=()->{
                var entry=list.getSelectedValue();
                details.setText(entry==null?"Select a saved surface.":"Input: "+entry.name()+"\nSaved feedback output: "+entry.output()+"\n"+entry.state()+" · "+entry.bank()+" · "+entry.mappings()+" custom mapping(s)");
                details.setCaretPosition(0);
            };
            list.addListSelectionListener(e->refresh.run());list.setSelectedIndex(0);refresh.run();
            var panel=new JPanel(new BorderLayout(8,8));
            panel.add(new JLabel("<html>Missing or outdated device IDs retain their setup and bank position.<br>Reassign the same physical controller to its current input, or forget a setup to free its bank.</html>"),BorderLayout.NORTH);
            var scroll=new JScrollPane(list);scroll.setPreferredSize(new Dimension(780,Math.min(150,Math.max(65,entries.size()*25+12))));panel.add(scroll);
            panel.add(new JScrollPane(details),BorderLayout.SOUTH);
            Object[] buttons={"Reassign / reconnect…","Forget saved surface…","Close"};
            int answer=JOptionPane.showOptionDialog(this,panel,"Manage saved surfaces",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,buttons,buttons[2]);
            if(answer!=0&&answer!=1)return;
            var entry=list.getSelectedValue();if(entry==null||!surfaceManagementReady(entry.id()))continue;
            if(answer==1){
                if(JOptionPane.showConfirmDialog(this,"Forget "+entry.name()+"?\nThis disconnects it and removes its saved profile, learned mappings (including cross-surface layer targets) and display settings.\nIts bank position will be free. Export a surface configuration backup first if needed.","Forget saved surface",JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.OK_OPTION)continue;
                if(!surfaceManagementReady(entry.id()))continue;
                try{var changed=manager.forget(entry.id());changed.forEach(this::resetMidiMapping);clearMidiInputState(entry.id());midiFeedback.clear(entry.id());midiDisplay.clear(entry.id());surfaceBankChanged();message("Forgot saved surface and released its bank position.");}
                catch(Exception ex){error(ex);}continue;
            }
            var available=StudioMidiPorts.ports(true).stream().filter(p->!manager.keyboard(p.id())).toList();
            if(available.isEmpty()){JOptionPane.showMessageDialog(this,"No available control surface inputs. Power on the controller and try again.");continue;}
            var input=new JComboBox<>(available.toArray(StudioMidiPorts.Port[]::new));input.setSelectedIndex(-1);
            var choices=new ArrayList<Object>();choices.add("None (input only)");choices.addAll(StudioMidiPorts.ports(false));
            var output=new JComboBox<>(choices.toArray());
            var reassign=new JPanel(new GridLayout(0,1,4,4));
            reassign.add(new JLabel("Saved surface: "+entry.name()+" · "+entry.bank()));
            reassign.add(new JLabel("Old input ID: "+entry.id()));
            reassign.add(new JLabel("Select the current input of the SAME physical controller:"));reassign.add(input);
            reassign.add(new JLabel("Feedback output — explicitly select the SAME controller, or None:"));reassign.add(output);
            reassign.add(new JLabel("<html>Profile, bank position, custom mappings and display settings follow the new input.<br>Feedback is never paired by name alone.</html>"));
            if(JOptionPane.showConfirmDialog(this,reassign,"Reassign or reconnect saved surface",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)continue;
            var current=(StudioMidiPorts.Port)input.getSelectedItem();if(current==null){message("Choose the replacement input explicitly.");continue;}
            var paired=output.getSelectedItem() instanceof StudioMidiPorts.Port p?p:null;
            boolean replace=!current.id().equals(entry.id())&&manager.hasSettings(current.id());
            String warning=replace?"\nThe replacement input already has its own profile or mappings/display settings. Continue to discard those settings and move the selected saved setup instead?":"\nThe saved setup will follow this input.";
            if(JOptionPane.showConfirmDialog(this,"Move "+entry.name()+"\nto "+current.name()+"\nFeedback: "+(paired==null?"None (input only)":paired.name())+warning+"\nConfirm that these endpoints belong to the intended physical controller.","Confirm surface reassignment",JOptionPane.OK_CANCEL_OPTION,replace?JOptionPane.WARNING_MESSAGE:JOptionPane.QUESTION_MESSAGE)!=JOptionPane.OK_OPTION)continue;
            if(!surfaceManagementReady(entry.id()))continue;
            // Refresh enumeration before committing a modal selection.
            if(StudioMidiPorts.ports(true).stream().noneMatch(p->p.id().equals(current.id())&&p.name().equals(current.name()))||
               paired!=null&&StudioMidiPorts.ports(false).stream().noneMatch(p->p.id().equals(paired.id())&&p.name().equals(paired.name()))){
                message("The selected MIDI endpoint changed. Select the current input/output again.");continue;
            }
            try{
                var changed=manager.reassign(entry.id(),current,paired,replace,this::enqueueMidi);
                changed.forEach(this::resetMidiMapping);clearMidiInputState(entry.id());clearMidiInputState(current.id());
                midiFeedback.clear(entry.id());midiFeedback.clear(current.id());midiDisplay.clear(entry.id());midiDisplay.clear(current.id());
                surfaceBankChanged();message("Reassigned saved surface to "+current.name()+"; retained the saved setup and bank position.");
            }catch(Exception ex){
                // Failed opening does not erase saved settings (the old live
                // handle may have been closed to release the MIDI driver).
                if(audio.midiPorts.get(entry.id())==null){clearMidiInputState(entry.id());midiFeedback.clear(entry.id());midiDisplay.clear(entry.id());}
                updateMidiStatus();error(ex);
            }
        }
    }
    private void restoreMidiConnections(){
        if(recording||recordArming||playing||midiFeedback.anyTouched()){message("Stop playback and release faders before restoring MIDI connections.");return;}
        if(midiConnections.empty()){message("No saved MIDI connections. Connect devices once to remember them.");return;}
        var connected=audio.midiPorts.connections().stream().map(c->c.input().id()).collect(java.util.stream.Collectors.toSet());
        var result=midiConnections.restore(audio.midiPorts,StudioMidiPorts.ports(true),StudioMidiPorts.ports(false),this::enqueueMidi);
        for(var c:audio.midiPorts.connections())if(!connected.contains(c.input().id())){midiFeedback.clear(c.input().id());midiDisplay.clear(c.input().id());clearMidiInputState(c.input().id());}
        updateMidiStatus();message("MIDI: restored "+result.restored()+" connection(s), "+result.unavailable()+" unavailable. Use Transport > Manage saved surfaces to reassign changed IDs.");
    }
    private void midiProfilesDialog(){
        if(recording||recordArming||playing||midiFeedback.anyTouched()){message("Stop playback and release faders before configuring profiles.");return;}
        var inputs=new ArrayList<>(audio.midiPorts.connections().stream().filter(c->!c.keyboard()).map(StudioMidiPorts.Connection::input).toList());
        for(String id:midiProfiles.configuredPorts())if(inputs.stream().noneMatch(p->p.id().equals(id)))inputs.add(new StudioMidiPorts.Port(id,"Disconnected: "+midiProfiles.config(id).type()+" (position "+midiProfiles.config(id).order()+")",null));
        if(inputs.isEmpty()){message("Connect MIDI control surfaces first.");return;}
        var in=new JComboBox<>(inputs.toArray(StudioMidiPorts.Port[]::new));var type=new JComboBox<>(StudioMidiProfiles.Type.values());
        var order=new JSpinner(new SpinnerNumberModel(1,1,8,1));
        var bend=new JComboBox<>(new StudioMidiLearn.Mode[]{StudioMidiLearn.Mode.ABSOLUTE,StudioMidiLearn.Mode.SIGNED_PITCH_BEND});
        var feedback=new JCheckBox("Send hardware feedback (paired output required)");
        var overrides=new JCheckBox("Existing custom mappings override factory defaults");overrides.setToolTipText("Explicitly learned automation buttons override factory button assignments. Compact Layer A/B always respect learned assignments.");
        var colors=new JCheckBox("Extender: match track colors (hardware palette)");
        var meters=new JCheckBox("Extender: MIDI velocity activity meters");
        var compactEncoder=new JComboBox<>(StudioMidiProfiles.CompactEncoder.values());compactEncoder.setToolTipText("Compact notes 46 backward / 47 forward. Layer A/B default to previous/next bank; existing custom assignments remain.");
        var note=new JLabel("Bank positions are eight strips each. Position 1 = first eight tracks.");
        Runnable enable=()->{var t=(StudioMidiProfiles.Type)type.getSelectedItem();bend.setEnabled(t.pitchBend());colors.setEnabled(t.display());meters.setEnabled(t.display());compactEncoder.setEnabled(t==StudioMidiProfiles.Type.COMPACT_MC);};
        Runnable refresh=()->{
            var port=(StudioMidiPorts.Port)in.getSelectedItem();var c=midiProfiles.config(port.id());
            type.setSelectedItem(c.type());order.setValue(c.type()==StudioMidiProfiles.Type.NONE?midiProfiles.availableOrder(port.id()):c.order());
            var defaultBend=midiLearn.bindings.values().stream().filter(b->b.source().port().equals(port.id())&&b.source().kind()==StudioMidiLearn.Kind.PITCH_BEND).map(StudioMidiLearn.Binding::mode).findFirst().orElse(System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("linux")?StudioMidiLearn.Mode.SIGNED_PITCH_BEND:StudioMidiLearn.Mode.ABSOLUTE);
            bend.setSelectedItem(c.type()==StudioMidiProfiles.Type.NONE?defaultBend:c.bend());
            feedback.setSelected(c.type()==StudioMidiProfiles.Type.NONE?audio.midiPorts.get(port.id())!=null&&audio.midiPorts.get(port.id()).output()!=null:c.feedback());
            overrides.setSelected(c.customOverrides());colors.setSelected(c.type()==StudioMidiProfiles.Type.NONE||c.colors());meters.setSelected(c.type()==StudioMidiProfiles.Type.NONE||c.meters());compactEncoder.setSelectedItem(c.compactEncoder());
            enable.run();
            note.setText("Suggested: "+StudioMidiProfiles.suggested(port.name())+" · bank positions = groups of eight.");
        };
        in.addActionListener(e->refresh.run());type.addActionListener(e->enable.run());refresh.run();
        var panel=new JPanel(new GridLayout(0,1,4,4));panel.add(new JLabel("Connected or saved surface"));panel.add(in);panel.add(note);
        panel.add(new JLabel("Exact hardware operating mode (confirm before enabling)"));panel.add(type);
        panel.add(new JLabel("Position in shared bank (1 = tracks 1–8, 2 = 9–16, etc.)"));panel.add(order);
        panel.add(new JLabel("Pitch-bend input encoding (not output)"));panel.add(bend);panel.add(feedback);panel.add(overrides);panel.add(colors);panel.add(meters);panel.add(new JLabel("Compact right-side encoder (notes 46/47)"));panel.add(compactEncoder);
        panel.add(new JLabel("Custom maps stay saved; use Manage saved surfaces to reassign or forget old IDs."));
        if(JOptionPane.showConfirmDialog(this,panel,"MIDI surface profiles",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)return;
        try{
            order.commitEdit();var port=(StudioMidiPorts.Port)in.getSelectedItem();
            var config=new StudioMidiProfiles.Config((StudioMidiProfiles.Type)type.getSelectedItem(),(Integer)order.getValue(),(StudioMidiLearn.Mode)bend.getSelectedItem(),feedback.isSelected(),overrides.isSelected(),colors.isSelected(),meters.isSelected(),(StudioMidiProfiles.CompactEncoder)compactEncoder.getSelectedItem());
            if(config.feedback()&&(audio.midiPorts.get(port.id())==null||audio.midiPorts.get(port.id()).output()==null)&&config.type()!=StudioMidiProfiles.Type.NONE)message("No paired output; profile input works, feedback needs pairing.");
            midiProfiles.configure(port.id(),config);midiFeedback.clear(port.id());midiDisplay.clear(port.id());clearMidiInputState(port.id());
            midiProfiles.clamp(project.tracks.size());surfaceBankChanged();
        }catch(Exception ex){error(ex);}
    }
    private void surfaceBankChanged(){
        resetMidiGesture();syncMidiFeedback();
        int first=midiProfiles.offset()+1,last=Math.min(project.tracks.size(),midiProfiles.offset()+midiProfiles.width());
        message("MIDI surface bank: tracks "+first+"–"+Math.max(first,last));
        updateMidiStatus();
    }
    void stepSurfaceBank(int direction,boolean page){
        if(midiFeedback.anyTouched()||recording||recordArming||!automationWrites.isEmpty()){message("Release faders and stop recording or automation writing before changing surface banks.");return;}
        if(midiProfiles.step(direction,page,project.tracks.size()))surfaceBankChanged();
    }
    private Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> midiBindings(){return midiProfiles.effective(midiLearn.bindings);}
    private StudioMidiLearn.Binding midiBinding(StudioMidiLearn.Source source){return midiProfiles.binding(source,midiLearn.bindings);}
    private void midiDisplayDialog(){
        var surfaces=audio.midiPorts.connections().stream().filter(c->!c.keyboard()&&c.output()!=null).toList();
        if(surfaces.isEmpty()){message("Connect a surface and pair its physical feedback output first.");return;}
        var inputs=surfaces.stream().map(StudioMidiPorts.Connection::input).toArray(StudioMidiPorts.Port[]::new);
        var in=new JComboBox<>(inputs);var mode=new JComboBox<>(StudioMidiDisplay.Mode.values());var first=new JSpinner(new SpinnerNumberModel(1,1,64,1));
        Runnable refresh=()->{var p=(StudioMidiPorts.Port)in.getSelectedItem();var c=midiDisplay.config(p.id());mode.setSelectedItem(c.mode());first.setValue(c.firstTrack());};
        in.addActionListener(e->refresh.run());refresh.run();
        var panel=new JPanel(new GridLayout(0,1,4,4));panel.add(new JLabel("Surface with a paired output"));panel.add(in);
        panel.add(new JLabel("Experimental text protocol (leave Off for devices without screens)"));panel.add(mode);
        panel.add(new JLabel("First track displayed (8 consecutive track slots)"));panel.add(first);
        panel.add(new JLabel("Top: track name. Bottom: track number and level. Requires MCU-compatible displays."));
        if(JOptionPane.showConfirmDialog(this,panel,"MIDI display labels",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION)try{
            first.commitEdit();var p=(StudioMidiPorts.Port)in.getSelectedItem();
            if(midiProfiles.enabled(p.id())){message("This profile manages display labels automatically. Change its profile settings instead.");return;}
            midiDisplay.configure(p.id(),new StudioMidiDisplay.Config((StudioMidiDisplay.Mode)mode.getSelectedItem(),(Integer)first.getValue()));
        }catch(Exception ex){error(ex);}
    }
    private void midiMonitorDialog(){
        var area=new JTextArea(19,83);area.setEditable(false);area.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        var trace=new JCheckBox("Automation fader trace");
        Runnable refresh=()->{area.setText(trace.isSelected()?midiMonitor.faderText():midiMonitor.text());area.setCaretPosition(area.getDocument().getLength());};
        var panel=new JPanel(new BorderLayout(6,6));panel.add(new JLabel("MIDI input/output (last 2000 messages), or automation fader trace (8000 events). Select/copy the log."),BorderLayout.NORTH);panel.add(new JScrollPane(area));
        var clear=new JButton("Clear log");clear.addActionListener(e->midiMonitor.clear());trace.addActionListener(e->refresh.run());
        var controls=new JPanel(new FlowLayout(FlowLayout.LEFT));controls.add(clear);controls.add(trace);panel.add(controls,BorderLayout.SOUTH);
        // Coalesce bursts so a long monitor history does not delay the event queue.
        boolean[] pending={false};var timer=new javax.swing.Timer(100,e->{if(pending[0]&&area.getSelectionStart()==area.getSelectionEnd()){pending[0]=false;refresh.run();}});
        midiMonitor.changed(()->pending[0]=true);refresh.run();timer.start();try{JOptionPane.showMessageDialog(this,panel,"MIDI monitor",JOptionPane.PLAIN_MESSAGE);}finally{timer.stop();midiMonitor.changed(null);}
    }
    private String bindingLabel(StudioMidiLearn.Binding b){
        var c=audio.midiPorts.get(b.source().port());return (c==null?"Disconnected "+b.source().port().substring(0,Math.min(8,b.source().port().length())):c.input().name())+" · "+b+(b.target()==StudioMidiLearn.Target.AUTOMATION_LAYER?" → "+surfaceName(b.layerPort()):"")+(midiBinding(b.source())!=b?" · profile overrides":"");
    }
    private void surfaceConfig(boolean restore){
        if(playing||recording||recordArming||midiFeedback.anyTouched()){message("Stop transport and release faders before changing surface configuration.");return;}
        var f=chooser("Composer surface configuration (.cmpsurface)","cmpsurface");
        if((restore?f.showOpenDialog(this):f.showSaveDialog(this))!=JFileChooser.APPROVE_OPTION)return;
        try{
            Path path=f.getSelectedFile().toPath();
            if(restore){
                var data=StudioSurfaceConfig.open(path);
                if(JOptionPane.showConfirmDialog(this,"Replace all saved mappings and profiles with "+data.bindings().size()+" mappings and "+data.profiles().size()+" profiles? Device connections are not changed.","Import surface configuration",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                for(var b:midiBindings().values())resetMidiMapping(b.source());
                midiLearn.replace(data.bindings());midiProfiles.replace(data.profiles());automationLayers.clear();
                for(var c:audio.midiPorts.connections()){midiFeedback.clear(c.input().id());midiDisplay.clear(c.input().id());clearMidiInputState(c.input().id());}
                surfaceBankChanged();message("Surface configuration imported; verify physical device IDs and feedback pairing.");
            }else{
                if(!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".cmpsurface"))path=path.resolveSibling(path.getFileName()+".cmpsurface");
                if(Files.exists(path)&&JOptionPane.showConfirmDialog(this,"Replace "+path.getFileName()+"?","Export surface configuration",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                StudioIO.protect(project,path);StudioIO.atomic(path,StudioSurfaceConfig.encode(midiLearn,midiProfiles));message("Surface configuration saved.");
            }
        }catch(Exception e){error(e);}
    }
    private void midiLearnDialog(){
        if(recording||recordArming||playing){message("Stop playback before learning MIDI controls.");return;}
        while(true){
            var bindings=List.copyOf(midiLearn.bindings.values());var list=new JList<>(bindings.toArray(StudioMidiLearn.Binding[]::new));list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){return super.getListCellRendererComponent(l,v instanceof StudioMidiLearn.Binding b?bindingLabel(b):v,i,s,f);}});
            var pane=new JScrollPane(list);pane.setPreferredSize(new Dimension(770,220));var panel=new JPanel(new BorderLayout(5,5));
            panel.add(new JLabel("<html>Learn distinct controls on each connected surface. Track slots follow track-list order.<br>Learned maps remain saved even when overridden by a profile. Learned automation buttons override overlapping factory buttons. No keyboard notes are intercepted.</html>"),BorderLayout.NORTH);panel.add(pane);
            Object[] buttons={"Learn new…","Edit selected…","Remove selected","Connect surfaces…","Fader encoding…","Close"};
            if(!bindings.isEmpty())list.setSelectedIndex(0);
            int answer=JOptionPane.showOptionDialog(this,panel,"MIDI learn",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,buttons,buttons[0]);
            if(answer==3){surfaceDialog();continue;}if(answer<0||answer==5)return;
            var existing=list.getSelectedValue();if(answer==2){if(existing!=null){midiLearn.clear(existing.source());resetMidiMapping(existing.source());midiLearn.save();}continue;}
            if(answer==4){
                if(existing==null){message("Select any mapping on the device first.");continue;}
                String port=existing.source().port();
                var modes=new StudioMidiLearn.Mode[]{StudioMidiLearn.Mode.ABSOLUTE,StudioMidiLearn.Mode.SIGNED_PITCH_BEND};
                var chosen=(StudioMidiLearn.Mode)JOptionPane.showInputDialog(this,"Change all pitch-bend faders on this device only. Choose signed / ALSA wrap if the monitor wraps at half travel.","Fader encoding",JOptionPane.QUESTION_MESSAGE,null,modes,existing.mode()==modes[1]?modes[1]:modes[0]);
                if(chosen!=null){int changed=0;
                    for(var b:bindings)if(b.source().port().equals(port)&&b.source().kind()==StudioMidiLearn.Kind.PITCH_BEND&&b.mode()!=chosen){
                        midiLearn.bind(new StudioMidiLearn.Binding(b.source(),b.target(),b.slot(),chosen,b.output(),b.banked(),b.surfacePort()));resetMidiMapping(b.source());changed++;
                    }
                    midiLearn.save();message("Updated "+changed+" pitch-bend mappings on this device.");
                }continue;
            }
            if(answer==1&&existing==null)continue;
            var surfaces=audio.midiPorts.connections().stream().filter(c->!c.keyboard()).toList();
            if(surfaces.isEmpty()){message("Connect a MIDI control surface first.");surfaceDialog();continue;}
            StudioMidiPorts.Connection selected;
            if(answer==1){selected=audio.midiPorts.get(existing.source().port());if(selected==null){message("Reconnect that surface before editing this mapping.");continue;}}
            else{
                var ports=surfaces.stream().map(StudioMidiPorts.Connection::input).toList();
                var port=(StudioMidiPorts.Port)JOptionPane.showInputDialog(this,"Which connected surface?","Learn MIDI control",JOptionPane.QUESTION_MESSAGE,null,ports.toArray(),ports.getFirst());if(port==null)continue;
                selected=audio.midiPorts.get(port.id());
            }
            var capture=new StudioMidiCapture(selected.input(),selected.output()!=null,answer==1?existing:null,surfaces.stream().map(StudioMidiPorts.Connection::input).toList());
            midiCapture=capture;
            try{
                if(JOptionPane.showConfirmDialog(this,capture,"Learn MIDI control — "+selected.input().name(),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)continue;
                var binding=capture.binding();var previous=midiLearn.bindings.get(binding.source());
                if(previous!=null&&(answer!=1||!previous.source().equals(existing.source()))&&JOptionPane.showConfirmDialog(this,"Replace the existing mapping for "+binding.source()+"?","MIDI learn conflict",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)continue;
                if(binding.hasFeedback()){
                    var packet=StudioMidiFeedback.packet(binding,selected.input().name(),0);
                    for(var other:midiBindings().values())if(other.hasFeedback()&&other.source().port().equals(binding.source().port())&&!other.source().equals(binding.source())&&(answer!=1||!other.source().equals(existing.source()))){
                        var second=StudioMidiFeedback.packet(other,selected.input().name(),0);
                        if(packet.getStatus()==second.getStatus()&&(packet.getCommand()==ShortMessage.PITCH_BEND||packet.getData1()==second.getData1()))throw new IllegalArgumentException("Another mapping controls the same feedback address. Disable its feedback first.");
                    }
                }
                if(answer==1){midiLearn.clear(existing.source());resetMidiMapping(existing.source());}
                midiLearn.bind(binding);resetMidiMapping(binding.source());midiLearn.save();message("MIDI learned: "+binding+(midiBinding(binding.source())!=binding?" (profile currently takes priority)":""));
            }catch(Exception ex){error(ex);}finally{midiCapture=null;}
        }
    }
    StudioProject.Track midiTrack(StudioMidiLearn.Binding b){
        int index=midiProfiles.trackIndex(b);return b.slot()==0?track:index>=0&&index<project.tracks.size()?project.tracks.get(index):null;
    }
    private void updateFaderAddress(StudioMidiLearn.Binding b,StudioProject.Track t){
        if(!b.target().continuous()||b.target().jog())return;
        var next=new FaderAddress(t==null||b.target()==StudioMidiLearn.Target.MASTER?null:t.id,relativeFader(b,t),surfaceAutomationCC(b));
        var prior=midiFaderAddresses.put(b.source(),next);
        if(prior!=null&&!prior.equals(next)){
            if(b.source().equals(lastLearnSource))resetMidiGesture();
            if(b.feedback())midiFeedback.invalidatePosition(b.source());else if(b.mode().absolute())midiPickup.add(b.source());
        }
    }
    private int selectedSurfaceLane(){return laneMode==0?7:piano.automationCC();}
    private int surfaceAutomationCC(StudioMidiLearn.Binding b){
        return automationLayers.contains(b.source().port())&&b.target()==StudioMidiLearn.Target.LEVEL?selectedSurfaceLane():-1;
    }
    private String surfaceName(String port){
        var c=audio.midiPorts.get(port);return c==null?port:c.input().name();
    }
    int surfaceLayerFaderCount(String port){
        return (int)midiBindings().values().stream().filter(b->b.source().port().equals(port)&&b.target()==StudioMidiLearn.Target.LEVEL&&midiTrack(b)!=null).count();
    }
    private void refreshSurfaceLayerIndicator(){
        int count=automationLayers.size();String text="Layers: "+count;
        if(!surfaceLayersButton.getText().equals(text))surfaceLayersButton.setText(text);
        surfaceLayersButton.setForeground(count==0?UIManager.getColor("Button.foreground"):ACCENT);
        String tooltip=count==0?"All surfaces on Mixer layer. Click to select Automation for individual surfaces."
            :count+" surface(s) on Automation: "+StudioAutomation.label(selectedSurfaceLane())+". Curve-following motors pause during writes. Click to see or change each device.";
        if(!Objects.equals(surfaceLayersButton.getToolTipText(),tooltip))surfaceLayersButton.setToolTipText(tooltip);
        boolean active=count>0||automationWriteMode!=StudioAutomationWrite.Mode.READ;
        automationToggle.setForeground(active?GOLD:UIManager.getColor("ToggleButton.foreground"));
        String automationTooltip=(automationToggle.isSelected()?"Hide automation controls and show velocity lane.":"Show automation controls.")+" View only; hardware routing stays unchanged. "+automationWriteMode+" · "+count+" automation surface(s) · "+StudioAutomation.label(selectedSurfaceLane());
        if(!Objects.equals(automationToggle.getToolTipText(),automationTooltip))automationToggle.setToolTipText(automationTooltip);
    }
    private void surfaceLayersDialog(){
        var surfaces=audio.midiPorts.connections().stream().filter(c->!c.keyboard()).toList();
        if(surfaces.isEmpty()){message("Connect MIDI control surfaces first.");return;}
        var panel=new JPanel(new BorderLayout(4,8));
        panel.add(new JLabel("<html>Checked = Automation; unchecked = Mixer (Level / REL).<br>Track faders on checked devices follow the selected piano-roll lane: "+StudioAutomation.label(selectedSurfaceLane())+".<br>Pan knobs and the master fader are unchanged. Stop playback and release faders before switching.</html>"),BorderLayout.NORTH);
        var rows=new JPanel(new GridLayout(0,1,2,4));var choices=new LinkedHashMap<String,JCheckBox>();
        for(var c:surfaces){
            String port=c.input().id();int count=surfaceLayerFaderCount(port);
            var box=new JCheckBox(c.input().name()+" ("+count+" mapped track faders in current bank)",automationLayers.contains(port));
            choices.put(port,box);rows.add(box);
        }
        panel.add(rows,BorderLayout.CENTER);
        if(JOptionPane.showConfirmDialog(this,panel,"MIDI surface layers",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION){
            choices.forEach((port,box)->{if(audio.midiPorts.get(port)!=null&&box.isSelected()!=automationLayers.contains(port))setSurfaceAutomationLayer(port,box.isSelected());});
        }
    }
    boolean setSurfaceAutomationLayer(String port,boolean enabled){
        if(enabled==automationLayers.contains(port))return true;
        if(playing||recording||recordArming||midiFeedback.anyTouched()){message("Stop transport and release faders before changing surface layers.");return false;}
        if(enabled)automationLayers.add(port);else automationLayers.remove(port);
        resetMidiGesture();syncMidiFeedback();updateMidiStatus();
        int count=surfaceLayerFaderCount(port);
        message(surfaceName(port)+": "+(enabled?"Automation — "+StudioAutomation.label(selectedSurfaceLane())+(count==0?" (no mapped faders in current bank)":" ("+count+" track faders)"):"Mixer — Level / REL"));
        return true;
    }
    private void toggleAutomationLayer(StudioMidiLearn.Binding binding){
        String port=binding.layerPort();
        if(!binding.surfacePort().isEmpty()){
            var c=audio.midiPorts.get(port);
            if(c==null||c.keyboard()){message("Automation destination surface is not connected: "+surfaceName(port));return;}
        }
        setSurfaceAutomationLayer(port,!automationLayers.contains(port));
    }
    private boolean relativeMode(StudioProject.Track t){return t==null?relativeMaster:relativeTracks.contains(t.id);}
    private boolean relativeFader(StudioMidiLearn.Binding b,StudioProject.Track t){
        return b.target()==StudioMidiLearn.Target.MASTER?relativeMaster:b.target()==StudioMidiLearn.Target.LEVEL&&t!=null&&surfaceAutomationCC(b)<0&&relativeMode(t);
    }
    private boolean setRelativeMode(StudioProject.Track target,boolean relative){
        if(relativeMode(target)==relative)return true;
        if(recording||recordArming||midiFeedback.anyTouched()||trackFaders.values().stream().anyMatch(f->f.changing)||masterFader!=null&&masterFader.changing){
            message("Release faders and stop recording before switching Level / REL.");return false;
        }
        if(target==null)relativeMaster=relative;else if(relative)relativeTracks.add(target.id);else relativeTracks.remove(target.id);
        resetMidiGesture();
        for(var b:midiBindings().values())if(target==null?b.target()==StudioMidiLearn.Target.MASTER:b.target()==StudioMidiLearn.Target.LEVEL&&midiTrack(b)==target){
            if(b.feedback())midiFeedback.invalidatePosition(b.source());
            else if(b.mode().absolute())midiPickup.add(b.source());
        }
        refreshMixControls();syncMidiFeedback();return true;
    }
    int midiValue(StudioMidiLearn.Binding b,StudioProject.Track t){
        if(b.target()==StudioMidiLearn.Target.MASTER)return relativeMaster?StudioVelocity.peak(project.tracks):project.masterLevel;
        if(t==null)return -1;
        int cc=surfaceAutomationCC(b);if(cc>=0)return (int)Math.round(t.controlAt(cc,playing?audio.tick():playhead)*127.0/StudioAutomation.max(cc));
        return b.target()==StudioMidiLearn.Target.PAN?t.pan:relativeMode(t)?StudioVelocity.peak(List.of(t)):t.level;
    }
    int midiIndicatorValue(StudioMidiLearn.Binding b,StudioProject.Track t){
        if(b.target().continuous())return midiValue(b,t);
        return (switch(b.target()){
            case PLAY->playing;case STOP->!playing&&!recording&&!recordArming;
            case RECORD->recording||recordArming;case HOME->playhead==0;
            case MUTE->t!=null&&t.mute;case SOLO->t!=null&&t.solo;case ARM->t!=null&&t.armed;case SELECT->t!=null&&t==track;case PAN_CENTER->t!=null&&t.pan==64;
            case TRACK_REL->t!=null&&relativeMode(t);case MASTER_REL->relativeMaster;case LOOP->loop;case PUNCH->punchEnabled;case AUTOMATION_LAYER->automationLayers.contains(b.layerPort());
            case AUTO_READ->automationWriteMode==StudioAutomationWrite.Mode.READ;case AUTO_WRITE->automationWriteMode==StudioAutomationWrite.Mode.WRITE;
            case AUTO_TOUCH->automationWriteMode==StudioAutomationWrite.Mode.TOUCH;case AUTO_LATCH->automationWriteMode==StudioAutomationWrite.Mode.LATCH;
            default->false;
        })?127:0;
    }
    void syncMidiFeedback(){
        refreshSurfaceLayerIndicator();if(midiCapture!=null||soundfontSetupActive)return;long now=System.nanoTime();
        if(!midiFeedback.anyTouched())midiProfiles.clamp(project.tracks.size());
        var effective=midiBindings();for(var b:effective.values())syncMidiFeedback(b,now,effective.values());
        Map<String,Integer> displayLanes=new HashMap<>();for(String port:automationLayers)displayLanes.put(port,selectedSurfaceLane());
        midiDisplay.sync(audio.midiPorts,project,midiProfiles,now,relativeTracks,displayLanes,playing?audio.tick():playhead);
    }
    private boolean automationFaderWriting(StudioMidiLearn.Binding b){
        return surfaceAutomationCC(b)>=0&&playing&&(automationWriteMode!=StudioAutomationWrite.Mode.READ||recording&&options.recordControllers);
    }
    private boolean writeMotorSilent(String port,String name){
        return midiProfiles.config(port).type()==StudioMidiProfiles.Type.EXTENDER_MC
            ||StudioMidiProfiles.suggested(name)==StudioMidiProfiles.Type.EXTENDER_MC;
    }
    /** During writes, never follow the timeline with a motor. On the Extender
     * even an exact-position touch-up acknowledgement can interrupt hardware
     * reporting for roughly 500 ms. Keep it entirely motor-silent until stop.
     * Other surfaces retain exact physical-position release acknowledgements. */
    private void syncMidiFeedback(StudioMidiLearn.Binding b,long now,Collection<StudioMidiLearn.Binding> effective){
        updateFaderAddress(b,midiTrack(b));if(!b.hasFeedback())return;
        boolean writing=automationFaderWriting(b);midiFeedback.suspendMotor(b,writing);
        var c=audio.midiPorts.get(b.source().port());if(c==null||c.output()==null)return;
        if(writing&&b.feedback()&&writeMotorSilent(b.source().port(),c.input().name()))return;
        Integer releaseRaw=writing?midiFeedback.writeReleasePosition(b):null;
        if(writing&&b.feedback()&&releaseRaw==null)return;
        int value=midiIndicatorValue(b,midiTrack(b));if(value<0){if(b.feedback()&&!midiProfiles.generated(b))return;value=0;}
        if(b.feedback()&&releaseRaw==null&&!midiFeedback.due(b,value,now))return;
        try{
            var packet=releaseRaw==null?StudioMidiFeedback.packet(b,c.input().name(),value):StudioMidiFeedback.rawPositionPacket(b,c.input().name(),releaseRaw);
            if(midiProfiles.generated(b)&&midiTrack(b)==null&&b.output()==StudioMidiLearn.Feedback.MC_RING)packet.setMessage(ShortMessage.CONTROL_CHANGE,0,packet.getData1(),0);
            if(!b.feedback()&&!midiFeedback.indicatorDue(b,packet))return;
            boolean conflict=false;for(var other:effective)if(other!=b&&other.hasFeedback()&&other.source().port().equals(b.source().port())){
                var second=StudioMidiFeedback.packet(other,c.input().name(),0);
                if(packet.getStatus()==second.getStatus()&&(packet.getCommand()==ShortMessage.PITCH_BEND||packet.getData1()==second.getData1())){conflict=true;break;}
            }
            long sentAt=System.nanoTime();
            if(!conflict&&audio.midiPorts.send(c.input().id(),packet)){
                if(releaseRaw!=null)midiFeedback.writeReleaseSent(b,releaseRaw,sentAt);else if(b.feedback())midiFeedback.sent(b,value,sentAt);else midiFeedback.indicatorSent(b,packet,sentAt);
                midiMonitor.output(c.output().name(),packet);
                if(b.feedback()&&surfaceAutomationCC(b)>=0)midiMonitor.fader(c.output().name(),"OUT",packet,playing?audio.tick():playhead,releaseRaw!=null?"Release acknowledgement, exact raw "+releaseRaw:"Curve/idle motor position "+value);
            }
        }
        catch(Exception ex){message("MIDI feedback unavailable: "+ex.getMessage());}
    }
    boolean surfaceInput(String port,String name,ShortMessage m,long rawTick,StudioRecording captured){
        return surfaceInput(port,name,m,rawTick,captured,System.nanoTime());
    }
    private boolean surfaceInput(String port,String name,ShortMessage m,long rawTick,StudioRecording captured,long receivedAt){
        var source=StudioMidiLearn.source(port,m);if(source==null)return false;
        int raw=StudioMidiLearn.raw(m);long now=System.nanoTime();
        var position=StudioMidiFeedback.touchedPosition(name,source);
        if(position!=null){var mapped=midiBinding(position);if(mapped!=null&&(mapped.feedback()||midiProfiles.generated(mapped))){
            boolean held=midiFeedback.touched(position),released=midiFeedback.touch(position,raw!=0,now);
            if((released||raw!=0&&!held)&&position.equals(lastLearnSource))resetMidiGesture();
            boolean writing=automationFaderWriting(mapped);
            if(raw!=0)pendingTouchReleases.remove(position);
            if(released&&automationWriteMode==StudioAutomationWrite.Mode.TOUCH){
                if(writing)pendingTouchReleases.put(position,new TouchRelease(rawTick,now));
                else releaseAutomation(position,playing?rawTick:playhead);
            }
            if(writing)midiMonitor.fader(name,"IN",m,rawTick,raw!=0?"Touch down":released?(writeMotorSilent(port,name)?"Touch up: motor silent for write pass":"Touch up: acknowledge physical position"):"Duplicate touch up",receivedAt);
            if(released&&mapped.feedback())syncMidiFeedback(mapped,now,midiBindings().values());
            return true;
        }}
        var b=midiBinding(source);if(b==null)return false;
        if(midiFeedback.indicatorEcho(port,m,now)&&(!b.target().continuous()&&b.mode()==StudioMidiLearn.Mode.TOGGLE||raw!=0))return true;
        if(!b.target().continuous()){
            if(!midiLearn.pressed(b,raw))return true;var t=midiTrack(b);
            switch(b.target()){
                case PLAY->togglePlayback();case STOP->stopTransport();case HOME->seek(0);
                case RECORD->{if(recording||recordArming)stopTransport();else startRecording();}
                case JOG_BAR_FORWARD->jog(1,true);case JOG_BAR_BACKWARD->jog(-1,true);
                case JOG_BEAT_FORWARD->jog(1,false);case JOG_BEAT_BACKWARD->jog(-1,false);
                case BAR_START->navigateBars(0);case NEXT_BAR->navigateBars(1);case PREVIOUS_MARKER->navigateMarker(-1);case NEXT_MARKER->navigateMarker(1);case LOOP->setLoop(!loop);case PUNCH->setPunch(!punchEnabled);case AUTOMATION_LAYER->toggleAutomationLayer(b);
                case AUTO_READ->setAutomationMode(StudioAutomationWrite.Mode.READ);case AUTO_WRITE->setAutomationMode(StudioAutomationWrite.Mode.WRITE);
                case AUTO_TOUCH->setAutomationMode(StudioAutomationWrite.Mode.TOUCH);case AUTO_LATCH->setAutomationMode(StudioAutomationWrite.Mode.LATCH);case BACK_5_BARS->navigateBars(-5);case FORWARD_5_BARS->navigateBars(5);
                case BACK_10_BARS->navigateBars(-10);case FORWARD_10_BARS->navigateBars(10);
                case TRACK_REL->{if(t!=null)setRelativeMode(t,!relativeMode(t));}
                case MASTER_REL->setRelativeMode(null,!relativeMaster);
                case MUTE->{if(t!=null)mixUpdate(t,true,()->t.mute=!t.mute);}
                case SOLO->{if(t!=null)mixUpdate(t,true,()->t.solo=!t.solo);}
                case ARM->{if(t!=null)mixUpdate(t,true,()->arm(t));}
                case SELECT->{if(t!=null&&t!=track)select(t,t.clips.isEmpty()?null:t.clips.getFirst());}
                case PAN_CENTER->{if(t!=null){
                    var session=recordingSession;
                    if(options.recordControllers&&session!=null&&session==captured&&t==session.track){if(session.controller(10,rawTick,64)){markDirty();audio.syncMix(project);piano.repaint();}}
                    else if(t.pan!=64)mixUpdate(t,true,()->t.pan=64);
                }}
                case BANK_LEFT->stepSurfaceBank(-1,true);case BANK_RIGHT->stepSurfaceBank(1,true);
                case CHANNEL_LEFT->stepSurfaceBank(-1,false);case CHANNEL_RIGHT->stepSurfaceBank(1,false);
                default->{}
            }
            return true;
        }
        boolean liveWrite=automationFaderWriting(b);
        if(liveWrite?midiFeedback.writeEcho(b,raw,receivedAt):midiFeedback.echo(b,raw,now,StudioMidiFeedback.hasFactoryTouch(name,source))){
            if(liveWrite)midiMonitor.fader(name,"IN",m,rawTick,"Ignored exact motor echo",receivedAt);return true;
        }
        if(b.target().jog()){jog(StudioMidiLearn.delta(b.mode(),raw),b.target()==StudioMidiLearn.Target.JOG_BAR);return true;}
        var t=midiTrack(b);updateFaderAddress(b,t);int current=midiValue(b,t);if(current<0){if(liveWrite)midiMonitor.fader(name,"IN",m,rawTick,"No track in bank",receivedAt);return true;}
        boolean relative=relativeFader(b,t);
        var session=recordingSession;boolean automation=!relative&&options.recordControllers&&session!=null&&session==captured&&t==session.track&&b.target()!=StudioMidiLearn.Target.MASTER;
        int layerCC=surfaceAutomationCC(b),cc=layerCC>=0?layerCC:b.target()==StudioMidiLearn.Target.PAN?10:7;
        if(automation)current=(int)Math.round(t.controlAt(cc,Math.max(0,session.compensated(rawTick)))*127.0/StudioAutomation.max(cc));
        boolean writing=layerCC>=0&&playing&&!recording&&!recordArming&&automationWriteMode!=StudioAutomationWrite.Mode.READ;
        if(writing){
            var active=automationWrites.get(new StudioAutomationWrite.Key(t.id,cc));
            current=(int)Math.round((active==null?t.controlAt(cc,Math.max(0,rawTick)):active.stroke().value)*127.0/StudioAutomation.max(cc));
        }
        int value=StudioMidiLearn.value(b,raw,current);
        if(!b.feedback()&&b.mode().absolute()){
            Integer previous=midiAbsolutePositions.put(source,value);
            if(midiPickup.contains(source)){
                if(Math.abs(value-current)<=1||previous!=null&&(previous<=current&&value>=current||previous>=current&&value<=current))midiPickup.remove(source);
                else{if(liveWrite)midiMonitor.fader(name,"IN",m,rawTick,"Waiting for nonmotor pickup",receivedAt);return true;}
            }
        }
        midiFeedback.input(b,value,raw,now);
        if(liveWrite)pendingTouchReleases.remove(source);
        int written=(int)Math.round(value*StudioAutomation.max(cc)/127.0);
        if(liveWrite)midiMonitor.fader(name,"IN",m,rawTick,"Accepted "+StudioAutomation.label(cc)+" = "+written+" ("+(midiFeedback.touched(source)?"touch down":"no touch")+") → "+t.name,receivedAt);
        if(automation){if(session.controller(cc,rawTick,written)){markDirty();monitorAutomation(t,cc,written);piano.repaint();}return true;}
        if(recording||recordArming||value==current&&!writing)return true;
        if(layerCC>=0){
            if(playing){if(automationWriteMode!=StudioAutomationWrite.Mode.READ)writeSurfaceAutomation(b,t,cc,rawTick,written,now);return true;}
            if(lastLearnEdit==0||now-lastLearnEdit>300_000_000L||!source.equals(lastLearnSource))checkpoint();
            lastLearnEdit=now;lastLearnSource=source;t.automationPoint(cc,playhead,written);markDirty();monitorAutomation(t,cc,written);piano.repaint();midiDiagnosticsPending=true;return true;
        }
        if(relative){
            if(current==0)return true;value=Math.max(1,value);if(value==current)return true;
            var target=b.target()==StudioMidiLearn.Target.MASTER?null:t;
            if(playing)pauseTransport();
            if(midiVelocityGesture==null||midiVelocityTrack!=target||!source.equals(lastLearnSource)||!midiFeedback.touched(source)&&now-lastLearnEdit>300_000_000L){
                checkpoint();midiVelocityGesture=new StudioVelocity(target==null?project.tracks:List.of(target));midiVelocityTrack=target;
            }
            midiVelocityGesture.apply(value);markDirty();lastLearnEdit=now;lastLearnSource=source;
            refreshMixControls();refreshSelection();midiDiagnosticsPending=true;return true;
        }
        if(lastLearnEdit==0||now-lastLearnEdit>300_000_000L||!source.equals(lastLearnSource))checkpoint();
        lastLearnEdit=now;lastLearnSource=source;
        switch(b.target()){case MASTER->project.masterLevel=value;case LEVEL->t.level=value;case PAN->t.pan=value;default->{}}markDirty();
        audio.syncMix(project);refreshMixControls();midiDiagnosticsPending=true;return true;
    }
    private void setAutomationMode(StudioAutomationWrite.Mode mode){
        if(mode==automationWriteMode)return;
        if(playing||recording||recordArming||midiFeedback.anyTouched()){automationMode.setSelectedItem(automationWriteMode);message("Stop transport and release faders before changing automation mode.");return;}
        automationWriteMode=mode;automationMode.setSelectedItem(mode);message("Automation mode: "+mode);syncMidiFeedback();
    }
    private void publishAutomationOverrides(){
        Set<Integer> routes=new HashSet<>();for(var active:automationWrites.values()){var s=active.stroke();routes.add(project.route(s.track)*130+s.lane);}
        audio.automationOverrides(routes);
    }
    private void beginAutomationPass(){
        automationPassCheckpoint=false;pendingTouchReleases.clear();
        if(automationWriteMode!=StudioAutomationWrite.Mode.WRITE)return;
        long tick=audio.tick(),now=System.nanoTime();
        for(var b:midiBindings().values()){
            int cc=surfaceAutomationCC(b);var t=midiTrack(b);
            if(cc>=0&&t!=null&&audio.midiPorts.get(b.source().port())!=null&&!audio.midiPorts.get(b.source().port()).keyboard())writeSurfaceAutomation(b,t,cc,tick,t.controlAt(cc,tick),now);
        }
    }
    private void writeSurfaceAutomation(StudioMidiLearn.Binding b,StudioProject.Track t,int cc,long tick,int value,long now){
        if(t==null||recording||loop||automationWriteMode==StudioAutomationWrite.Mode.READ)return;
        tick=Math.clamp(tick,0,project.songEnd());
        var key=new StudioAutomationWrite.Key(t.id,cc);var active=automationWrites.get(key);
        boolean fresh=active==null,changed=fresh||active.stroke().value!=value;
        if(fresh){
            if(!automationPassCheckpoint){checkpoint();automationPassCheckpoint=true;}
            active=new ActiveAutomation(new StudioAutomationWrite.Stroke(t,cc,tick,value),b.source(),now);
        }else active.stroke().change(tick,value);
        automationWrites.put(key,new ActiveAutomation(active.stroke(),b.source(),now));markDirty();
        if(fresh)publishAutomationOverrides();
        // The active route ignores sequencer automation. Refresh the complete
        // mix once at stroke start, not for every incoming fader position.
        if(changed)monitorAutomation(t,cc,value,fresh);piano.repaint();
    }
    private void advanceAutomationPass(long tick,long now){
        // Ignore momentary capacitive-sensor dropouts. A genuine touch-up
        // restores the old curve at the captured release tick after a short
        // grace period; continued movement or re-touch cancels that release.
        for(var e:List.copyOf(pendingTouchReleases.entrySet()))if(now-e.getValue().at()>=TOUCH_RELEASE_GRACE){
            pendingTouchReleases.remove(e.getKey());releaseAutomation(e.getKey(),e.getValue().tick());
        }
        for(var e:List.copyOf(automationWrites.entrySet())){
            var active=e.getValue();
            if(automationWriteMode==StudioAutomationWrite.Mode.TOUCH&&!pendingTouchReleases.containsKey(active.source())&&!midiFeedback.touched(active.source())&&now-active.lastInput()>300_000_000L)endAutomationStroke(e.getKey(),tick,true);
            else {active.stroke().advance(tick);markDirty();}
        }
    }
    private void releaseAutomation(StudioMidiLearn.Source source,long tick){
        for(var e:List.copyOf(automationWrites.entrySet()))if(e.getValue().source().equals(source))endAutomationStroke(e.getKey(),tick,true);
    }
    private void endAutomationStroke(StudioAutomationWrite.Key key,long tick,boolean restoreAudio){
        var active=automationWrites.remove(key);if(active==null)return;
        var stroke=active.stroke();int old=stroke.finish(tick,project.songEnd());markDirty();publishAutomationOverrides();
        if(restoreAudio)monitorAutomation(stroke.track,stroke.lane,old);
        piano.repaint();
    }
    private void finishAutomationPass(long tick){
        for(var e:List.copyOf(automationWrites.entrySet())){
            var released=pendingTouchReleases.get(e.getValue().source());
            endAutomationStroke(e.getKey(),released==null?tick:Math.min(tick,released.tick()),false);
        }
        pendingTouchReleases.clear();
        if(automationPassCheckpoint){automationPassCheckpoint=false;refreshDiagnostics();refreshStats();timeline.repaint();}
    }
    private void monitorAutomation(StudioProject.Track t,int cc,int value){monitorAutomation(t,cc,value,true);}
    private void monitorAutomation(StudioProject.Track t,int cc,int value,boolean refreshMix){
        try{if(refreshMix&&(cc==7||cc==10))audio.syncMix(project);if(!java.awt.GraphicsEnvironment.isHeadless())audio.monitorAutomation(project,t,cc,value);}
        catch(Exception e){message("MIDI automation monitor unavailable: "+e.getMessage());}
    }
    private void inputNote(ShortMessage m,long at,StudioRecording captured){
        var session=recordingSession;
        var t=session!=null?session.track:project.tracks.stream().filter(x->x.armed).findFirst().orElse(null);
        int cc=StudioAutomation.laneFor(m);
        // Sustain is still captured as extended note durations on the keyboard.
        if(cc>=0&&cc!=64&&t!=null){
            int value=StudioAutomation.input(m);
            if(options.recordControllers&&session!=null&&session==captured&&session.controller(cc,at,value)){markDirty();piano.repaint();}
            if(cc!=7&&cc!=10||options.recordControllers)monitorAutomation(t,cc,value);
            return;
        }
        for(var edge:inputSustain.accept(m)){
            if(t!=null)try{audio.monitor(project,t,edge.pitch(),edge.velocity(),edge.on());}catch(Exception e){message("Input monitor unavailable: "+e.getMessage());}
            if(session!=null&&captured==session){session.accept(edge,at);markDirty();piano.repaint();timeline.repaint();}
        }
    }
    private void finishTake(long at){
        var session=recordingSession;recordingSession=null;recording=false;record.setText("● Record");inputSustain.clear();
        if(session!=null){session.finish(at);if(!session.track.clips.contains(session.take)){clip=session.track.clips.stream().findFirst().orElse(null);chooseClips(clip==null?List.of():List.of(clip.id));}project.pruneGroups();dirty=true;refreshAll();}
    }
    private void setTimeRange(long a,long b){
        a=Math.clamp(a,0,StudioProject.MAX_TICK);b=Math.clamp(b,0,StudioProject.MAX_TICK);if(a==b)return;timeRange=new StudioRecording.Range(Math.min(a,b),Math.max(a,b));timeline.repaint();piano.repaint();message("Time range: "+barBeat(timeRange.start())+" — "+barBeat(timeRange.end()));
    }
    private void rangeDialog(){
        if(recording)return;long a=timeRange==null?playhead:timeRange.start(),b=timeRange==null?Math.min(StudioProject.MAX_TICK,a+project.bar()):timeRange.end();
        var first=new JSpinner(new SpinnerNumberModel(a,0L,StudioProject.MAX_TICK,1L));var last=new JSpinner(new SpinnerNumberModel(b,0L,StudioProject.MAX_TICK,1L));
        var p=new JPanel(new GridLayout(0,2,6,6));p.add(new JLabel("Start tick"));p.add(first);p.add(new JLabel("End tick"));p.add(last);
        if(JOptionPane.showConfirmDialog(this,p,"Time range",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)try{first.commitEdit();last.commitEdit();setTimeRange((Long)first.getValue(),(Long)last.getValue());}catch(Exception e){error(e);}
    }
    private void selectRangeNotes(){if(timeRange==null){message("Select a time range first.");return;}selectedNotes.clear();for(var r:rollNotes())if(r.note().start()<timeRange.end()&&r.note().end()>timeRange.start())selectedNotes.add(r.note().id());refreshSelection();}
    private void eraseRange(){if(track==null||timeRange==null)return;var t=track;var r=timeRange;if(JOptionPane.showConfirmDialog(this,"Erase written notes within the range on "+t.name+"?","Erase time range",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)edit(()->t.clips.forEach(c->StudioRecording.erase(c,r.start(),r.end())),"Time range erased.");}
    private void slipClip(){if(clip==null)return;var c=clip;Integer delta=integerPrompt("Slip clip","Move written notes within fixed clip boundaries (ticks).",0,-Math.toIntExact(StudioProject.MAX_TICK),Math.toIntExact(StudioProject.MAX_TICK));if(delta!=null){long offset=project.slipDelta(c,delta,snapGrid());if(offset!=0)edit(()->project.slip(c,offset),"Clip notes slipped.");}}
    private void mixUpdate(StudioProject.Track t,boolean history,Runnable action){
        if(recording&&history){message("Stop recording before changing track state.");updateMixButtons();return;}
        if(history)checkpoint();action.run();audio.syncMix(project);refreshMixControls();refreshSelection();refreshDiagnostics();refreshStats();title();
    }
    /** Discrete surface actions and continuous knobs must invalidate the same controls. */
    private void refreshMixControls(){
        for(var f:trackFaders.values())f.sync();if(masterFader!=null)masterFader.sync();
        headers.repaint();mixer.repaint();
    }
    private void updateMixButtons(){
        for(var t:project.tracks){var buttons=mixButtons.get(t.id);if(buttons!=null){boolean[] states={t.mute,t.solo,t.armed};
            for(int i=0;i<3;i++){
                var b=buttons[i];b.setSelected(states[i]);
                b.setBackground(states[i]?activeMixColor(i):UIManager.getColor("ToggleButton.background"));
                b.setForeground(states[i]?Color.WHITE:UIManager.getColor("ToggleButton.foreground"));

            }}}
    }
    private void arm(StudioProject.Track t){if(recordArming)cancelCountIn();if(!playing)audio.stop();inputSustain.clear();boolean next=!t.armed;for(var other:project.tracks)other.armed=false;t.armed=next;}
    private JToggleButton[] mixControls(StudioProject.Track t){
        var buttons=new JToggleButton[]{toggle("M",t.mute,v->mixUpdate(t,true,()->t.mute=v)),toggle("S",t.solo,v->mixUpdate(t,true,()->t.solo=v)),toggle("R",t.armed,v->mixUpdate(t,true,()->arm(t)))};
        for(int i=0;i<buttons.length;i++){
            String hex=String.format("#%06x",activeMixColor(i).getRGB()&0xffffff);
            buttons[i].putClientProperty("FlatLaf.style","selectedBackground: "+hex+"; selectedForeground: #ffffff");
        }
        return buttons;
    }
    private void createBus(){
        String name=JOptionPane.showInputDialog(this,"Name of logical mixer bus:","New bus");if(name!=null&&!name.isBlank())edit(()->{var bus=project.addBus(name);if(track!=null)track.busId=bus.id;},"Mixer bus created; selected track assigned.");
    }
    private void assignBus(StudioProject.Track t){
        List<Object> choices=new ArrayList<>();choices.add("Master (no bus)");choices.addAll(project.buses);
        Object current=project.bus(t);Object choice=JOptionPane.showInputDialog(this,"Route "+t.name+" to a mixer bus. Bus gain, mute and solo affect playback and exports.","Mixer routing",JOptionPane.PLAIN_MESSAGE,null,choices.toArray(),current==null?choices.getFirst():current);
        if(choice!=null)edit(()->t.busId=choice instanceof StudioProject.Bus b?b.id:null,"Mixer routing updated.");
    }
    private void manageBuses(){
        if(project.buses.isEmpty()){createBus();return;}
        var bus=(StudioProject.Bus)JOptionPane.showInputDialog(this,"Choose logical mixer bus","Mixer buses",JOptionPane.PLAIN_MESSAGE,null,project.buses.toArray(),project.buses.getFirst());if(bus==null)return;
        JPanel panel=new JPanel(new BorderLayout(8,8));var name=new JTextField(bus.name);panel.add(name,BorderLayout.NORTH);
        var list=new JPanel(new GridLayout(0,1));Map<StudioProject.Track,JCheckBox> checks=new LinkedHashMap<>();
        for(var t:project.tracks){var cb=new JCheckBox(t.name,bus.id.equals(t.busId));checks.put(t,cb);list.add(cb);}
        var scroll=new JScrollPane(list);scroll.setPreferredSize(new Dimension(300,Math.min(350,project.tracks.size()*30+10)));panel.add(scroll);var actions=new Object[]{"Apply membership","Delete bus","Cancel"};
        int choice=JOptionPane.showOptionDialog(this,panel,"Bus membership (checked tracks become members)",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,actions,actions[0]);
        if(choice==0){String n=name.getText().strip();if(n.isEmpty()||n.length()>120||project.buses.stream().anyMatch(b->b!=bus&&b.name.equalsIgnoreCase(n))){message("Invalid or duplicate bus name.");return;}edit(()->{bus.name=n;checks.forEach((t,cb)->{if(cb.isSelected())t.busId=bus.id;else if(bus.id.equals(t.busId))t.busId=null;});},"Mixer bus membership updated.");}
        if(choice==1&&JOptionPane.showConfirmDialog(this,"Delete this bus? Member tracks will route directly to master.","Delete mixer bus",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)edit(()->project.removeBus(bus),"Mixer bus deleted.");
    }
    final class BusStrip extends JPanel {
        BusStrip(StudioProject.Bus b){
            super(new BorderLayout(3,3));setBackground(new Color(0x2b3e48));setBorder(new EmptyBorder(4,7,3,7));setMinimumSize(new Dimension(110,148));setMaximumSize(new Dimension(110,Integer.MAX_VALUE));setPreferredSize(new Dimension(110,220));
            var title=new JLabel(b.name,JLabel.CENTER);title.setForeground(ACCENT);title.setToolTipText("Logical bus: "+b.name);
            var mute=toggle("M",b.mute,v->mixUpdate(null,true,()->b.mute=v));var solo=toggle("S",b.solo,v->mixUpdate(null,true,()->b.solo=v));
            mute.setToolTipText("Mute all member tracks");solo.setToolTipText("Solo all member tracks");
            JToggleButton[] bs={mute,solo};for(int i=0;i<bs.length;i++){final int index=i;var button=bs[i];
                button.putClientProperty("FlatLaf.style",String.format("selectedBackground: #%06x; selectedForeground: #ffffff",activeMixColor(i).getRGB()&0xffffff));
                Runnable paint=()->{button.setBackground(button.isSelected()?activeMixColor(index):UIManager.getColor("ToggleButton.background"));button.setForeground(button.isSelected()?Color.WHITE:UIManager.getColor("ToggleButton.foreground"));};
                button.addItemListener(e->paint.run());button.addActionListener(e->{if(recording)button.setSelected(index==0?b.mute:b.solo);});paint.run();}
            var top=new JPanel(new GridLayout(2,1));var row=new JPanel(new GridLayout(1,2,3,0));row.add(mute);row.add(solo);top.add(title);top.add(row);add(top,BorderLayout.NORTH);
            var slider=new JSlider(JSlider.VERTICAL,0,127,b.level);var value=new JLabel("Bus "+b.level,JLabel.CENTER);boolean[] changing={false};slider.addChangeListener(e->{if(recording){if(slider.getValue()!=b.level)slider.setValue(b.level);return;}if(!changing[0]){checkpoint();changing[0]=true;}b.level=slider.getValue();markDirty();value.setText("Bus "+b.level);audio.syncMix(project);if(!slider.getValueIsAdjusting()){changing[0]=false;refreshDiagnostics();refreshStats();timeline.repaint();}});
            add(slider);add(value,BorderLayout.SOUTH);
        }
    }
    private void rebuildMixer(){
        mixer.removeAll();meters.clear();trackPcmMeters.clear();mixButtons.clear();trackFaders.clear();relativeTracks.retainAll(project.tracks.stream().map(t->t.id).toList());
        for(var t:project.tracks)mixer.add(new Strip(t));
        for(var b:project.buses)mixer.add(new BusStrip(b));mixer.add(new MasterStrip());mixer.add(Box.createHorizontalGlue());mixer.revalidate();mixer.repaint();
    }
    final class MixerPanel extends JPanel implements Scrollable {
        public Dimension getPreferredScrollableViewportSize(){return new Dimension(800,230);}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 40;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(40,r.width-80);}
        public boolean getScrollableTracksViewportWidth(){return getParent()!=null&&getPreferredSize().width<getParent().getWidth();}
        public boolean getScrollableTracksViewportHeight(){return true;}
    }
    final class Strip extends JPanel{
        Strip(StudioProject.Track t){
            super(new BorderLayout(3,2));setBackground(PANEL);setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,0,1,LINE),new EmptyBorder(4,7,3,7)));
            int width=options.pcmMonitor&&options.perTrackPcm?176:140;setMinimumSize(new Dimension(width,148));setPreferredSize(new Dimension(width,220));setMaximumSize(new Dimension(width,Integer.MAX_VALUE));
            JPanel top=new JPanel(new BorderLayout());top.setBackground(PANEL);JLabel name=new JLabel(t.name,JLabel.CENTER);name.setForeground(trackColor(t));name.setFont(name.getFont().deriveFont(Font.BOLD));name.setToolTipText(t.name);
            name.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){select(t,t.clips.isEmpty()?null:t.clips.getFirst());if(e.getClickCount()==2)renameTrack(t);}});
            top.add(name,BorderLayout.NORTH);var b=mixControls(t);mixButtons.put(t.id,b);JPanel row=new JPanel(new GridLayout(1,3,3,0));row.setBackground(PANEL);
            for(var button:b){button.setMargin(new Insets(1,1,1,1));row.add(button);}top.add(row);add(top,BorderLayout.NORTH);
            JPanel center=new JPanel(new BorderLayout(4,0));center.setBackground(PANEL);JPanel panPanel=new JPanel(new BorderLayout());panPanel.setBackground(PANEL);panPanel.setPreferredSize(new Dimension(55,58));
            PanKnob pan=new PanKnob(t);panPanel.add(pan,BorderLayout.NORTH);center.add(panPanel,BorderLayout.WEST);
            MixFader fader=new MixFader(t);trackFaders.put(t.id,fader);
            JPanel modeRow=new JPanel(new FlowLayout(FlowLayout.CENTER,0,0));modeRow.setOpaque(false);modeRow.add(fader.mode);panPanel.add(modeRow,BorderLayout.CENTER);center.add(fader.slider,BorderLayout.CENTER);VelocityMeter vm=new VelocityMeter();meters.put(t.id,vm);if(options.pcmMonitor&&options.perTrackPcm){var pcm=new StereoMeter();pcm.setToolTipText("Isolated track PCM peak/RMS in dBFS, after track/bus/master gain and pan.");trackPcmMeters.put(t.id,pcm);var right=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));right.setLayout(new BorderLayout(2,0));right.setOpaque(false);right.add(vm,BorderLayout.WEST);right.add(pcm,BorderLayout.CENTER);center.add(right,BorderLayout.EAST);}else center.add(vm,BorderLayout.EAST);center.add(fader.value,BorderLayout.SOUTH);add(center);
            JPanel foot=new JPanel(new BorderLayout());foot.setBackground(trackColor(t));JLabel subtitle=new JLabel(project.bus(t)==null?String.format("TRACK %02d",project.trackNumber(t)):String.format("%02d · %s",project.trackNumber(t),project.bus(t).name),JLabel.CENTER);subtitle.setForeground(contrast(trackColor(t)));subtitle.setToolTipText((project.portCount()>1?"MIDI port "+(project.port(t)+1)+", channel ":"MIDI channel ")+(project.channel(t)+1)+(t.drums?" (GM drums)":""));subtitle.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(SwingUtilities.isRightMouseButton(e)||e.getClickCount()==2)chooseTrackColor(t);}});foot.add(subtitle);add(foot,BorderLayout.SOUTH);
        }
    }
    final class MasterStrip extends JPanel{
        MasterStrip(){
            super(new BorderLayout());setBackground(new Color(0x2d4051));setBorder(new EmptyBorder(5,9,5,9));setMinimumSize(new Dimension(110,148));setMaximumSize(new Dimension(110,Integer.MAX_VALUE));setPreferredSize(new Dimension(110,210));
            JLabel title=new JLabel("MASTER",JLabel.CENTER);title.setForeground(ACCENT);title.setFont(title.getFont().deriveFont(Font.BOLD));
            masterFader=new MixFader(null);JPanel top=new JPanel(new GridLayout(2,1));top.setOpaque(false);top.add(title);top.add(masterFader.mode);add(top,BorderLayout.NORTH);
            add(masterFader.slider);stereoMeter.setVisible(options.pcmMonitor);add(stereoMeter,BorderLayout.EAST);add(masterFader.value,BorderLayout.SOUTH);
        }
    }
    final class StereoMeter extends JComponent{
        StudioPcm.Level level;
        boolean setLevel(StudioPcm.Level value){if(Objects.equals(level,value))return false;level=value;repaint();return true;}
        StereoMeter(){setPreferredSize(new Dimension(36,110));setToolTipText("Actual stereo master output: dBFS peak bars and RMS ticks (−60 to 0 dBFS). Velocity meters remain separate.");}
        @Override protected void paintComponent(Graphics gr){
            var g=graphics(gr);int h=Math.max(1,getHeight()-17);g.setColor(BG);g.fillRect(0,0,getWidth(),getHeight());g.setFont(getFont().deriveFont(9f));
            for(int i=0;i<2;i++){int x=3+i*16;double peak=level==null?-120:i==0?level.leftPeak():level.rightPeak(),rms=level==null?-120:i==0?level.leftRms():level.rightRms();
                int ph=(int)Math.round(h*Math.clamp((peak+60)/60,0,1)),rh=(int)Math.round(h*Math.clamp((rms+60)/60,0,1));g.setColor(LINE);g.fillRect(x,0,12,h);g.setColor(peak>=-1?ACTIVE_RED:peak>=-6?GOLD:ACCENT);g.fillRect(x,h-ph,12,ph);g.setColor(Color.WHITE);if(rh>0)g.drawLine(x,h-rh,x+11,h-rh);g.setColor(DIM);g.drawString(i==0?"L":"R",x+3,getHeight()-4);}
            g.dispose();
        }
    }
    /** Gray = conventional CC7/level; green = scale written note velocities. */
    final class MixFader{
        final StudioProject.Track target;
        final JSlider slider=new JSlider(JSlider.VERTICAL,0,127,100);
        final JLabel value=new JLabel("",JLabel.CENTER);
        final JToggleButton mode=new JToggleButton("REL");
        boolean syncing,changing;
        StudioVelocity gesture;
        MixFader(StudioProject.Track target){
            this.target=target;slider.setOpaque(false);value.setForeground(DIM);
            mode.setMargin(new Insets(1,1,1,1));mode.setPreferredSize(new Dimension(54,24));mode.setFocusable(false);mode.putClientProperty("FlatLaf.style","selectedBackground: #297a54; selectedForeground: #ffffff");
            mode.setSelected(relative());mode.addActionListener(e->{
                if(!setRelativeMode(target,mode.isSelected()))mode.setSelected(relative());
            });
            slider.addChangeListener(e->changed());sync();
        }
        boolean relative(){return relativeMode(target);}
        Collection<StudioProject.Track> tracks(){return target==null?project.tracks:List.of(target);}
        int current(){return relative()?StudioVelocity.peak(tracks()):target==null?project.masterLevel:target.level;}
        void sync(){
            if(changing)return;syncing=true;
            try{boolean rel=relative();mode.setSelected(rel);mode.setText(rel?"REL":"LEVEL");int v=current();slider.setMinimum(rel&&v>0?1:0);slider.setValue(v);
                slider.setEnabled(!rel||v>0);mode.setToolTipText(rel?"Relative velocity: scale written notes, undoable. Click to return to level.":"Level: conventional volume; affects playback and export. Click for relative note velocity.");
                slider.setToolTipText(rel?"Loudest written note velocity: "+v:"Level (affects playback and export): "+v);
                value.setText((rel?"Vel ":"Level ")+v);
            }finally{syncing=false;}
        }
        void changed(){
            if(syncing)return;
            int v=slider.getValue();
            if(recording&&relative()){sync();return;}
            if(!changing){
                if(v==current())return;
                if(relative()){if(playing)pauseTransport();gesture=new StudioVelocity(tracks());if(gesture.maximum==0){sync();return;}}
                if(!recording)checkpoint();changing=true;
            }
            if(relative()){
                gesture.apply(v);markDirty();value.setText("Vel "+v);piano.repaint();timeline.repaint();
            }else{if(target==null)project.masterLevel=v;else target.level=v;markDirty();value.setText("Level "+v);audio.syncMix(project);}
            if(!slider.getValueIsAdjusting()){
                boolean rel=relative();changing=false;gesture=null;sync();
                if(rel){refreshSelection();for(var f:trackFaders.values())f.sync();if(masterFader!=null)masterFader.sync();message("Written note velocities scaled.");}
                refreshDiagnostics();refreshStats();timeline.repaint();
            }
        }
    }
    final class PanKnob extends JComponent{
        final StudioProject.Track t;int start,y;boolean changed;
        PanKnob(StudioProject.Track t){
            this.t=t;setPreferredSize(new Dimension(90,58));setToolTipText("Drag vertically to pan; double-click center.");
            MouseAdapter mouse=new MouseAdapter(){
                public void mousePressed(MouseEvent e){if(e.getClickCount()==2){mixUpdate(t,true,()->t.pan=64);repaint();return;}start=t.pan;y=e.getY();changed=false;}
                public void mouseDragged(MouseEvent e){int v=Math.clamp(start+(y-e.getY())*2,0,127);if(v==t.pan)return;if(!changed){if(!recording)checkpoint();changed=true;}t.pan=v;markDirty();audio.syncMix(project);repaint();headers.repaint();}
            };addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        @Override protected void paintComponent(Graphics gr){
            Graphics2D g=graphics(gr);int x=getWidth()/2,y=25,r=17;
            g.setColor(new Color(0x111a22));g.fillOval(x-r,y-r,r*2,r*2);g.setStroke(new BasicStroke(2));g.setColor(LINE);g.drawOval(x-r,y-r,r*2,r*2);
            double angle=Math.toRadians(-135+t.pan/127.0*270-90);g.setColor(ACCENT);g.setStroke(new BasicStroke(2.6f));g.drawLine(x,y,x+(int)(Math.cos(angle)*(r-4)),y+(int)(Math.sin(angle)*(r-4)));
            String text=t.pan==64?"PAN  C":"PAN  "+(t.pan<64?"L "+Math.round((64-t.pan)*100f/64):"R "+Math.round((t.pan-64)*100f/63));g.setFont(getFont().deriveFont(10f));g.setColor(DIM);g.drawString(text,x-g.getFontMetrics().stringWidth(text)/2,54);g.dispose();
        }
    }
    final class VelocityMeter extends JComponent{
        double value;int peak;long expiry;
        VelocityMeter(){setPreferredSize(new Dimension(28,120));setToolTipText("MIDI note velocity (0–127), with configurable peak hold. Not audio dB.");}
        void pulse(int attack,int held,long now){
            double previous=value;int previousPeak=peak;
            if(now>=expiry)peak=0;
            if(attack>0&&attack>=peak&&options.peakMillis>0){peak=attack;expiry=now+options.peakMillis*1_000_000L;}
            if(options.peakMillis==0)peak=0;
            value=options.holdSustain&&held>0?held:Math.max(attack,value*.83);if(value<.01)value=0;if(Double.compare(previous,value)!=0||previousPeak!=peak)repaint();
        }
        @Override protected void paintComponent(Graphics gr){
            Graphics2D g=graphics(gr);int h=getHeight()-9,w=11;int count=Math.max(1,h/7);
            for(int i=0;i<count;i++){
                double fraction=(i+1)/(double)count;g.setColor(fraction*127<=value?(fraction>.86?GOLD:ACCENT):new Color(0x34414c));
                g.fillRoundRect(2,getHeight()-5-(i+1)*h/count,w,Math.max(2,h/count-2),2,2);
            }
            if(peak>0){int y=getHeight()-5-(int)Math.round(peak*h/127.0);g.setColor(Color.WHITE);g.fillRect(1,Math.max(0,y),13,2);}
            g.setColor(DIM);g.setFont(getFont().deriveFont(9f));g.drawString("127",14,10);g.drawString("0",15,getHeight()-4);g.dispose();
        }
    }
    static Graphics2D graphics(Graphics g){
        Graphics2D a=(Graphics2D)g.create();a.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        a.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);return a;
    }
    private static final String[] MIDI_PITCH_CLASSES={"C","C#","D","D#","E","F","F#","G","G#","A","A#","B"};
    private static final String[] MIDI_PITCH_NAMES=new String[128];
    static{for(int i=0;i<MIDI_PITCH_NAMES.length;i++)MIDI_PITCH_NAMES[i]=MIDI_PITCH_CLASSES[i%12]+(i/12-1);}
    static String pitchName(int pitch){return pitch>=0&&pitch<128?MIDI_PITCH_NAMES[pitch]:MIDI_PITCH_CLASSES[Math.floorMod(pitch,12)]+(Math.floorDiv(pitch,12)-1);}
    static String limited(Graphics2D g,String text,int width){if(g.getFontMetrics().stringWidth(text)<=width)return text;String s=text;while(!s.isEmpty()&&g.getFontMetrics().stringWidth(s+"…")>width)s=s.substring(0,s.length()-1);return s+"…";}
    static String compactName(String name){return StudioTrackNames.compact(name,false);}
    static final int RULER=47,ROW=59,HEAD=220;
    final Set<UUID> collapsedTracks=new HashSet<>();
    int rowHeight(StudioProject.Track t){return collapsedTracks.contains(t.id)?29:ROW;}
    int rowTop(int i){int y=RULER;for(int n=0;n<i&&n<project.tracks.size();n++)y+=rowHeight(project.tracks.get(n));return y;}
    int rowAt(int y){if(y<RULER)return -1;for(int n=0;n<project.tracks.size();n++)if(y<rowTop(n+1))return n;return project.tracks.size();}
    int rowsHeight(){return Math.max(RULER+29,rowTop(project.tracks.size()));}
    void fold(StudioProject.Track t){if(t==null){boolean all=project.tracks.stream().allMatch(k->collapsedTracks.contains(k.id));collapsedTracks.clear();if(!all)project.tracks.forEach(k->collapsedTracks.add(k.id));}else if(!collapsedTracks.add(t.id))collapsedTracks.remove(t.id);headers.revalidate();timeline.revalidate();timelineScroll.revalidate();headers.repaint();timeline.repaint();}
    int rulerTop(){return timelineScroll.getViewport().getViewPosition().y;}
    long graphDuration(){return Math.max(1,Math.max(project.songEnd(),totalPolyphony.points().isEmpty()?0:totalPolyphony.points().lastKey()));}
    void jumpToPeak(){
        if(totalPolyphony.peak()==0){message("No audible notes.");return;}
        seek(totalPolyphony.peakTick());followViewport(timelineScroll,timeline.x(playhead),0);
        if(clip!=null&&playhead>=clip.start&&playhead<=clip.end)followViewport(pianoScroll,piano.x(playhead),piano.KEY);
        message("Peak polyphony: "+totalPolyphony.peak()+" / 64 at "+barBeat(playhead));
    }
    final class TotalPolyphonyGraph extends JComponent{
        StudioStats.Polyphony rendered;long renderedDuration;int[] bins;
        final JButton peakButton=btn("Peak",StudioFrame.this::jumpToPeak);
        TotalPolyphonyGraph(){
            setPreferredSize(new Dimension(240,70));setMinimumSize(new Dimension(100,62));setLayout(null);peakButton.setMargin(new Insets(0,4,0,4));peakButton.setToolTipText("Jump to first peak audible polyphony");add(peakButton);
            setToolTipText("Estimated LOTRO audible voices (sample ring-out and release); click or drag to seek.");
            MouseAdapter mouse=new MouseAdapter(){
                long at(MouseEvent e){return Math.round(Math.clamp((e.getX()-45)/(double)Math.max(1,getWidth()-55),0,1)*graphDuration());}
                public void mousePressed(MouseEvent e){if(!runMouseCommand(e)&&SwingUtilities.isLeftMouseButton(e))beginRulerDrag(at(e));}
                public void mouseDragged(MouseEvent e){if(rulerDragging)moveRulerDrag(at(e));}
                public void mouseReleased(MouseEvent e){if(rulerDragging){moveRulerDrag(at(e));endRulerDrag();}}
            };addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        @Override public void doLayout(){peakButton.setBounds(268,0,50,20);}
        @Override protected void paintComponent(Graphics gr){
            Graphics2D g=graphics(gr);int w=getWidth(),h=getHeight(),left=45,right=w-10,base=h-8,top=22;
            g.setColor(PANEL);g.fillRect(0,0,w,h);if(right<=left||base<=top){g.dispose();return;}
            var data=totalPolyphony;int max=data.peak()>48?Math.max(64,data.peak()):Math.max(8,Math.ceilDiv(data.peak(),8)*8);long duration=graphDuration();
            g.setFont(getFont().deriveFont(10f));g.setColor(TEXT);g.drawString("TOTAL POLYPHONY  •  "+data.at(playhead)+" now  •  "+data.peak()+"/64 peak",8,14);
            g.setColor(DIM);g.drawString(Integer.toString(max),9,top+9);g.drawString("0",9,base);
            g.setColor(LINE);g.drawLine(left,top,right,top);g.drawLine(left,base,right,base);
            // Preserve narrow spikes at zoomed-out scales by taking a maximum per pixel.
            if(rendered!=data||renderedDuration!=duration||bins==null||bins.length!=right-left){
                rendered=data;renderedDuration=duration;bins=new int[right-left];int prior=0;long from=0;
                for(var point:data.points().entrySet()){
                    long to=point.getKey();int a=(int)Math.clamp(from*bins.length/duration,0,bins.length-1),b=(int)Math.clamp(to*bins.length/duration,0,bins.length);
                    if(to>from)for(int i=a;i<Math.max(a+1,b);i++)bins[i]=Math.max(bins[i],prior);
                    from=to;prior=point.getValue();
                }
            }
            if(max>=64){int limitY=base-(int)Math.round(64*(base-top)/(double)max);g.setColor(ACTIVE_RED);g.drawLine(left,limitY,right,limitY);}for(int i=0;i<bins.length;i++)if(bins[i]>0){g.setColor(bins[i]>64?ACTIVE_RED:ACCENT);int height=Math.max(1,(int)Math.round(bins[i]*(base-top)/(double)max));g.drawLine(left+i,base,left+i,base-height);}
            int cursor=left+(int)Math.round(Math.clamp(playhead/(double)duration,0,1)*(right-left));g.setColor(GOLD);g.drawLine(cursor,top,cursor,base);g.dispose();
        }
    }
    final class TrackHeaders extends JComponent{
        StudioProject.Track reorderSource;int reorderTarget=-1;boolean foldPressed;
        TrackHeaders(){
            setOpaque(true);
            setFocusable(true);setToolTipText("Click +/- to fold a track; drag the track number to reorder; right-click for track options.");
            MouseAdapter mouse=new MouseAdapter(){
                public void mousePressed(MouseEvent e){
                    requestFocusInWindow();if(recording||runMouseCommand(e))return;if(e.getY()<rulerTop()+RULER){if(SwingUtilities.isLeftMouseButton(e)&&e.getX()>getWidth()-30)fold(null);return;}int i=rowAt(e.getY());if(i<0||i>=project.tracks.size())return;
                    var t=project.tracks.get(i);if(SwingUtilities.isLeftMouseButton(e)&&e.getX()<18){reorderSource=t;reorderTarget=i;foldPressed=true;return;}select(t,t.clips.isEmpty()?null:t.clips.getFirst());
                    if(SwingUtilities.isRightMouseButton(e)){
                        JPopupMenu menu=new JPopupMenu();
                        JMenuItem rename=new JMenuItem("Rename track");rename.addActionListener(a->renameTrack(t));menu.add(rename);
                        JMenuItem route=new JMenuItem("Assign to mixer bus…");route.addActionListener(a->assignBus(t));menu.add(route);
                        JMenuItem transpose=new JMenuItem("Transpose track…");transpose.addActionListener(a->transposeDialog(t.clips,"track"));menu.add(transpose);
                        JMenuItem color=new JMenuItem("Track color…");color.addActionListener(a->chooseTrackColor(t));menu.add(color);
                        JMenuItem resetColor=new JMenuItem("Reset track color");resetColor.addActionListener(a->resetTrackColor(t));menu.add(resetColor);
                        JMenuItem duplicate=new JMenuItem("Duplicate track");duplicate.addActionListener(a->duplicateTrack());menu.add(duplicate);
                        JMenuItem up=new JMenuItem("Move up");up.addActionListener(a->reorderTrack(-1));menu.add(up);
                        JMenuItem down=new JMenuItem("Move down");down.addActionListener(a->reorderTrack(1));menu.add(down);
                        JMenuItem delete=new JMenuItem("Delete track");delete.addActionListener(a->removeTrack(t));menu.add(delete);menu.show(TrackHeaders.this,e.getX(),e.getY());return;
                    }
                    int rowY=e.getY()-rowTop(i);boolean compact=rowHeight(t)<ROW;int buttonStart=compact?getWidth()-72:27,buttonWidth=compact?23:31;
                    if(SwingUtilities.isLeftMouseButton(e)&&rowY<31&&e.getX()<41){reorderSource=t;reorderTarget=i;}
                    else if((compact||rowY>31)&&e.getX()>=buttonStart&&e.getX()<buttonStart+3*buttonWidth){
                        int b=(e.getX()-buttonStart)/buttonWidth;if(b==0)mixUpdate(t,true,()->t.mute=!t.mute);else if(b==1)mixUpdate(t,true,()->t.solo=!t.solo);else if(b==2)mixUpdate(t,true,()->arm(t));
                    }else if(e.getClickCount()==2)renameTrack(t);
                }
                public void mouseDragged(MouseEvent e){
                    if(reorderSource!=null){reorderTarget=Math.clamp(rowAt(e.getY()),0,project.tracks.size()-1);repaint();}
                }
                public void mouseReleased(MouseEvent e){
                    var source=reorderSource;int target=reorderTarget;boolean wasFold=foldPressed;foldPressed=false;reorderSource=null;reorderTarget=-1;
                    if(wasFold&&source!=null&&target==project.tracks.indexOf(source)){fold(source);return;}
                    if(source!=null&&target>=0&&target!=project.tracks.indexOf(source))edit(()->project.moveTrack(source,target),"Track reordered.");
                    else repaint();
                }
            };addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        @Override public Dimension getPreferredSize(){return new Dimension(HEAD,rowsHeight());}
        @Override public String getToolTipText(MouseEvent e){int row=rowAt(e.getY());return e.getY()<rulerTop()+RULER?"Fold or expand all tracks":row>=0&&row<project.tracks.size()?project.tracks.get(row).name+" — drag number to reorder":"Tracks";}
        @Override protected void paintComponent(Graphics gr){
            var g=graphics(gr);g.setColor(PANEL);g.fillRect(0,0,getWidth(),getHeight());g.setColor(new Color(0x263746));g.fillRect(0,0,getWidth(),RULER);
            g.setColor(DIM);g.setFont(getFont().deriveFont(Font.BOLD,11));g.drawString("TRACKS   /   "+project.tracks.size(),13,19);g.drawString("NAME   •   MUTE   SOLO   ARM",13,36);
            for(int i=0;i<project.tracks.size();i++){
                var t=project.tracks.get(i);int y=rowTop(i),h=rowHeight(t);if(!g.getClipBounds().intersects(0,y,getWidth(),h))continue;boolean compact=h<ROW;
                g.setColor(t==track?new Color(0x34495b):PANEL);g.fillRect(0,y,getWidth(),h-1);
                g.setColor(trackColor(t));g.fillRect(0,y,4,h-1);g.setFont(getFont().deriveFont(Font.BOLD,11));g.drawString(compact?"+":"−",6,y+19);g.drawString(String.format("%02d",i+1),19,y+19);
                g.setColor(TEXT);g.drawString(limited(g,compact?compactName(t.name):t.name,getWidth()-(compact?116:48)),42,y+19);
                g.setFont(getFont().deriveFont(10f));
                if(!compact){
                    String sub=audio.isLotro()?t.instrument().friendlyName:t.drums?"DRUMS":String.valueOf(MidiInstrument.fromId(t.program));g.setColor(DIM);
                    if(!showTrackPolyphony)g.drawString(limited(g,sub,88),129,y+47);
                    else{var meter=polyphony.get(t.id);int count=meter==null?0:meter.at(playhead),peak=meter==null?0:meter.peak();
                        for(int k=0;k<6;k++){g.setColor(k<count?(count>6?ACTIVE_RED:trackColor(t)):LINE);g.fillRect(130+k*13,y+32,10,6);}
                        g.setColor(count>6?GOLD:DIM);g.drawString("P "+count+"/6 · max "+peak,129,y+51);}
                }
                String[] names={"M","S","R"};boolean[] active={t.mute,t.solo,t.armed};
                for(int j=0;j<3;j++){int x=compact?getWidth()-72+j*23:27+j*31,by=compact?4:32,bw=compact?21:26;g.setColor(active[j]?activeMixColor(j):new Color(0x182430));g.fillRoundRect(x,y+by,bw,21,6,6);g.setColor(active[j]?Color.WHITE:DIM);g.drawString(names[j],x+(bw-7)/2,y+by+15);}
                g.setColor(LINE);g.drawLine(0,y+h-1,getWidth(),y+h-1);
            }
            if(reorderSource!=null&&reorderTarget>=0){g.setColor(GOLD);g.fillRect(0,rowTop(reorderTarget),getWidth(),3);}
            int top=rulerTop();g.setColor(new Color(0x263746));g.fillRect(0,top,getWidth(),RULER);
            g.setColor(DIM);g.setFont(getFont().deriveFont(Font.BOLD,11));g.drawString("TRACKS   /   "+project.tracks.size(),13,top+19);g.drawString("NAME   •   MUTE   SOLO   ARM",13,top+36);
            g.setColor(LINE);g.fillRoundRect(getWidth()-27,top+6,22,22,5,5);g.setColor(TEXT);g.drawString(project.tracks.stream().allMatch(t->collapsedTracks.contains(t.id))?"+":"−",getWidth()-20,top+22);
            g.dispose();
        }
    }
    static int edgeStep(int pointer,int low,int high){
        final int margin=24;
        if(high-low<margin*2)return 0;
        if(pointer<low+margin)return -Math.clamp(4+(low+margin-pointer)*2,4,48);
        if(pointer>high-margin)return Math.clamp(4+(pointer-high+margin)*2,4,48);
        return 0;
    }
    /** Keep the last pointer in viewport coordinates, not the moving canvas's coordinates. */
    final class EdgeDrag{
        final JScrollPane pane;final JComponent canvas;
        final javax.swing.Timer timer;
        MouseAdapter handler;Point pointer;int modifiers;boolean advancing;
        EdgeDrag(JScrollPane pane,JComponent canvas){this.pane=pane;this.canvas=canvas;timer=new javax.swing.Timer(45,e->advance());}
        void capture(MouseEvent e,MouseAdapter m){
            if(advancing||!options.edgeScroll)return;
            Point vp=pane.getViewport().getViewPosition();pointer=new Point(e.getX()-vp.x,e.getY()-vp.y);modifiers=e.getModifiersEx();handler=m;
            if(!timer.isRunning())timer.start();
        }
        void stop(){timer.stop();pointer=null;handler=null;}
        void advance(){
            if(pointer==null||handler==null||!options.edgeScroll){stop();return;}
            if(canvas==piano&&!(rulerDragging||piano.marqueeOrigin!=null||(piano.pressed!=null&&piano.dragged&&!piano.velocityDrag))){stop();return;}
            if(canvas==timeline&&!(rulerDragging||timeline.drag!=null||timeline.rangeDragging)){stop();return;}
            JViewport vp=pane.getViewport();Point old=vp.getViewPosition(),next=new Point(old);Dimension size=vp.getExtentSize();
            int lowX=canvas==piano?piano.KEY:0;
            next.x=Math.clamp(next.x+edgeStep(pointer.x,lowX,size.width),0,Math.max(0,vp.getViewSize().width-size.width));
            int pitchShift=0;
            if(!rulerDragging){
                if(canvas==timeline)next.y=Math.clamp(next.y+edgeStep(pointer.y,RULER,size.height),0,Math.max(0,vp.getViewSize().height-size.height));
                else if(canvas==piano&&(piano.marqueeOrigin!=null||!piano.resize)){
                    int step=edgeStep(pointer.y,piano.TOP,piano.gridBottom());int shift=step==0?0:step<0?1:-1;
                    int before=piano.topPitch;piano.topPitch=Math.clamp(before+shift,0,127);pitchShift=piano.topPitch-before;
                    if(piano.marqueeOrigin!=null)piano.marqueeOrigin.translate(0,pitchShift*piano.NOTE_H);
                    else piano.pressY+=pitchShift*piano.NOTE_H;
                }
            }
            if(next.equals(old)&&pitchShift==0)return;
            vp.setViewPosition(next);Point pos=vp.getViewPosition();
            advancing=true;
            try{handler.mouseDragged(new MouseEvent(canvas,MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),modifiers,pointer.x+pos.x,pointer.y+pos.y,0,false,MouseEvent.NOBUTTON));}
            finally{advancing=false;}
        }
    }
    final class Timeline extends JComponent{
        StudioProject.Clip drag;StudioProject.Track dragTrack,ghostTrack;int pressX,pressY;long ghost;boolean moved,copyDrag,slipping,rangeDragging;long slipOffset,rangeStart,rangeEnd;
        EdgeDrag edge;List<ClipRef> dragGroup=List.of();boolean toggleClip,toggledExisting,rangeSelecting;int resizeEdge;long resizeStart,resizeEnd;
        Timeline(){
            setOpaque(true);setFocusable(true);
            MouseAdapter mouse=new MouseAdapter(){
                public void mousePressed(MouseEvent e){
                    requestFocusInWindow();if(recording||runMouseCommand(e))return;long at=snapped(tickAt(e.getX()));
                    if(e.getY()<rulerTop()+RULER){if(SwingUtilities.isLeftMouseButton(e)){if(gesture("timeRange",e)){rangeDragging=true;rangeStart=rangeEnd=at;}else beginRulerDrag(at);}return;}
                    int i=rowAt(e.getY());if(i>=project.tracks.size()||i<0)return;
                    var t=project.tracks.get(i);var c=hit(t,e.getX());
                    var old=new LinkedHashSet<>(selectedClips);var oldClip=clip;var oldTrack=track;
                    toggleClip=c!=null&&gesture("selectClip",e);toggledExisting=c!=null&&old.contains(c.id);
                    rangeSelecting=c!=null&&oldClip!=null&&gesture("rangeClip",e);
                    select(t,c);selectedNotes.clear();refreshSelection();
                    if(c!=null&&!SwingUtilities.isRightMouseButton(e)){
                        if(rangeSelecting){int low=Math.min(i,project.tracks.indexOf(oldTrack)),high=Math.max(i,project.tracks.indexOf(oldTrack));long begin=Math.min(c.start,oldClip.start),end=Math.max(c.end,oldClip.end);Set<UUID> ids=new LinkedHashSet<>();for(int row=low;row<=high;row++)for(var k:project.tracks.get(row).clips)if(k.start<end&&k.end>begin)ids.add(k.id);chooseClips(ids);}
                        else if(toggleClip||toggledExisting){old.add(c.id);chooseClips(old);}
                    }
                    if(SwingUtilities.isRightMouseButton(e)){
                        if(c!=null){JPopupMenu pop=new JPopupMenu();
                            JMenuItem rename=new JMenuItem("Rename clip");rename.addActionListener(a->renameClip());pop.add(rename);
                            JMenuItem transpose=new JMenuItem("Transpose clip…");transpose.addActionListener(a->transposeDialog(List.of(c),"clip"));pop.add(transpose);
                            JMenuItem slip=new JMenuItem("Slip clip…");slip.addActionListener(a->slipClip());pop.add(slip);
                            JMenuItem size=new JMenuItem("Resize clip…");size.addActionListener(a->resizeClip());pop.add(size);
                            JMenuItem split=new JMenuItem("Split at cursor");split.addActionListener(a->splitClip());pop.add(split);
                            JMenuItem dup=new JMenuItem("Duplicate clip");dup.addActionListener(a->duplicateClip());pop.add(dup);
                            JMenuItem copy=new JMenuItem("Copy clip");copy.addActionListener(a->copyClip());pop.add(copy);
                            JMenuItem merge=new JMenuItem("Merge with next clip");merge.addActionListener(a->mergeClip());pop.add(merge);
                            JMenuItem stretch=new JMenuItem("Stretch timing…");stretch.addActionListener(a->stretchClip());pop.add(stretch);
                            JMenuItem del=new JMenuItem("Delete clip");del.addActionListener(a->removeClip());pop.add(del);pop.show(Timeline.this,e.getX(),e.getY());}
                        else if(clipClipboard!=null){seek(at);JPopupMenu pop=new JPopupMenu();JMenuItem paste=new JMenuItem("Paste clip here");paste.addActionListener(a->pasteClip());pop.add(paste);pop.show(Timeline.this,e.getX(),e.getY());}
                        return;
                    }
                    if(c==null){seek(at);if(e.getClickCount()==2)createClip(t,at);}
                    else{if(e.getClickCount()==2){seek(c.start);editor.collapse(false);layoutPanes();}drag=c;dragTrack=t;ghostTrack=t;dragGroup=selectedClipRefs();pressX=e.getX();pressY=e.getY();ghost=c.start;moved=false;copyDrag=gesture("copyDrag",e);resizeEdge=gesture("resizeDrag",e)?(e.getX()-x(c.start)<=x(c.end)-e.getX()?-1:1):0;resizeStart=c.start;resizeEnd=c.end;slipping=resizeEdge==0&&gesture("slipDrag",e);slipOffset=0;}
                }
                public void mouseDragged(MouseEvent e){
                    if(rulerDragging||drag!=null||rangeDragging){if(edge==null)edge=new EdgeDrag(timelineScroll,Timeline.this);edge.capture(e,this);}
                    if(rangeDragging){rangeEnd=snapped(tickAt(e.getX()));repaint();return;}
                    if(rulerDragging){moveRulerDrag(snapped(tickAt(e.getX())));return;}
                    if(drag==null)return;moved|=Math.abs(e.getX()-pressX)>4||Math.abs(e.getY()-pressY)>4;
                    if(moved){
                        if(slipping){slipOffset=project.slipDelta(drag,tickAt(e.getX()-pressX),snapGrid());repaint();return;}
                        if(resizeEdge!=0){long delta=tickAt(e.getX()-pressX);
                            if(resizeEdge<0){long max=drag.notes.stream().mapToLong(EditableNote::start).min().orElse(drag.end-1);resizeStart=snapGrid().nearestInRange(drag.start+delta,0,Math.min(drag.end-1,max));}
                            else {long min=drag.notes.stream().mapToLong(EditableNote::end).max().orElse(drag.start+1);resizeEnd=snapGrid().nearestInRange(drag.end+delta,Math.max(drag.start+1,min),StudioProject.MAX_TICK);}
                            repaint();return;
                        }
                        copyDrag=gesture("copyDrag",e);
                        int anchor=project.tracks.indexOf(dragTrack),lo=dragGroup.stream().mapToInt(r->project.tracks.indexOf(r.track)).min().orElse(anchor),hi=dragGroup.stream().mapToInt(r->project.tracks.indexOf(r.track)).max().orElse(anchor);
                        int row=Math.clamp(rowAt(e.getY()),anchor-lo,project.tracks.size()-1-(hi-anchor));ghostTrack=project.tracks.get(row);
                        long begin=dragGroup.stream().mapToLong(r->r.clip.start).min().orElse(drag.start),end=dragGroup.stream().mapToLong(r->r.clip.end).max().orElse(drag.end);
                        ghost=snapGrid().nearestInRange(drag.start+tickAt(e.getX()-pressX),drag.start-begin,drag.start+StudioProject.MAX_TICK-end);repaint();
                    }
                }
                public void mouseReleased(MouseEvent e){
                    if(edge!=null)edge.stop();
                    if(rangeDragging){rangeDragging=false;setTimeRange(rangeStart,snapped(tickAt(e.getX())));repaint();return;}
                    if(rulerDragging){moveRulerDrag(snapped(tickAt(e.getX())));endRulerDrag();return;}
                    if(slipping){var c=drag;long delta=slipOffset;slipping=false;drag=null;dragTrack=null;ghostTrack=null;dragGroup=List.of();moved=false;if(c!=null&&delta!=0)edit(()->project.slip(c,delta),"Clip notes slipped.");else repaint();return;}
                    if(drag!=null&&resizeEdge!=0&&moved){var c=drag;var t=dragTrack;long start=resizeStart,end=resizeEnd;drag=null;dragTrack=null;ghostTrack=null;dragGroup=List.of();moved=false;resizeEdge=0;
                        if(start!=c.start||end!=c.end)edit(()->{project.resizeBounds(t,c,start,end);select(t,c);},"Clip resized without changing notes.");else repaint();return;}
                    resizeEdge=0;var c=drag;var t=dragTrack;var target=ghostTrack;long start=ghost;boolean copy=copyDrag||gesture("copyDrag",e);boolean commit=drag!=null&&moved&&(copy||drag.start!=ghost||t!=target);
                    var group=dragGroup;boolean wasMoved=moved;drag=null;dragTrack=null;ghostTrack=null;dragGroup=List.of();moved=false;
                    if(commit){long dt=start-c.start;int dy=project.tracks.indexOf(target)-project.tracks.indexOf(t);
                        edit(()->{List<UUID> ids=new ArrayList<>();StudioProject.Clip anchor=null;for(var r:group){var dest=project.tracks.get(project.tracks.indexOf(r.track)+dy);var item=r.clip;StudioProject.Clip result;if(copy)result=project.copyTo(dest,item,item.start+dt);else{project.moveTo(r.track,dest,item,item.start+dt);result=item;}if(item==c)anchor=result;ids.add(result.id);}select(target,anchor);chooseClips(ids);},copy?"Clip selection copied.":"Clip selection moved.");
                    }else if(c!=null&&!wasMoved&&!rangeSelecting){
                        if(toggleClip&&toggledExisting&&selectedClips.size()>1){var ids=new LinkedHashSet<>(selectedClips);ids.removeAll(project.expandGroups(List.of(c.id)));var next=selectedClipRefs().stream().filter(r->ids.contains(r.clip.id)).findFirst().orElse(null);if(next!=null){select(next.track,next.clip);chooseClips(ids);}}
                        else if(!toggleClip)chooseClips(List.of(c.id));repaint();
                    }else repaint();
                }
            };addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        long tickAt(int x){return Math.round(x*project.bar()/timelineBarWidth);}
        int x(long tick){return (int)Math.round(tick*timelineBarWidth/project.bar());}
        StudioProject.Clip hit(StudioProject.Track t,int x){
            for(int i=t.clips.size()-1;i>=0;i--){var c=t.clips.get(i);if(x>=x(c.start)&&x<x(c.end))return c;}return null;
        }
        @Override public Dimension getPreferredSize(){return new Dimension(Math.max(900,x(Math.max(project.length(),playhead)+project.bar()*2)),rowsHeight());}
        @Override protected void paintComponent(Graphics gr){
            var g=graphics(gr);Rectangle bounds=g.getClipBounds();g.setColor(BG);g.fillRect(bounds.x,bounds.y,bounds.width,bounds.height);
            g.setColor(new Color(0x263746));g.fillRect(bounds.x,0,bounds.width,RULER);
            // Paint the selected track behind the grid (rather than erasing
            // its bar and snap lines after the grid has been rendered).
            int selectedRow=project.tracks.indexOf(track);
            if(selectedRow>=0){g.setColor(new Color(0x163d4c));g.fillRect(bounds.x,rowTop(selectedRow),bounds.width,rowHeight(track)-1);}
            long bar=project.bar();long start=project.meterMap().at(tickAt(bounds.x-70)).start(),limit=Math.max(0,tickAt(bounds.x+bounds.width)+bar);
            g.setFont(getFont().deriveFont(11f));
            paintSnapGrid(g,this::x,start,limit,timelineBarWidth,RULER,getHeight(),37);
            for(var m:project.markers){
                int xx=x(m.tick());if(xx+Math.max(42,g.getFontMetrics().stringWidth(m.name())+12)<bounds.x||xx>bounds.x+bounds.width)continue;g.setColor(GOLD);g.fillRoundRect(xx+1,3,Math.max(42,g.getFontMetrics().stringWidth(m.name())+12),18,5,5);
                g.setColor(BG);g.drawString(m.name(),xx+7,16);g.setColor(new Color(0xe8bb6960,true));g.drawLine(xx,23,xx,getHeight());
            }
            for(var t:project.tempos){if(t.tick()==0)continue;int xx=x(t.tick());g.setColor(ACCENT);g.drawString("♩ "+Math.round(60_000_000.0/t.mpq()),xx+5,25);}
            for(var m:project.meterChanges){int xx=x(m.tick());g.setColor(GOLD);g.drawString(m.numerator()+"/"+m.denominator(),xx+5,13);}
            for(int i=0;i<project.tracks.size();i++){
                var t=project.tracks.get(i);int y=rowTop(i),h=rowHeight(t);
                if(y+h<bounds.y||y>bounds.y+bounds.height)continue;
                g.setColor(LINE);g.drawLine(bounds.x,y+h-1,bounds.x+bounds.width,y+h-1);
                boolean audible=project.audible(t);
                for(var c:t.clips){
                    long s=c.start;int xx=x(s)+2,w=Math.max(5,x(c.end)-xx);
                    if(xx+w<bounds.x||xx>bounds.x+bounds.width)continue;
                    Color color=trackColor(t);Color fill=audible?color:new Color(0x71808e);
                    g.setColor(new Color(fill.getRed(),fill.getGreen(),fill.getBlue(),selectedClips.contains(c.id)?100:52));g.fillRoundRect(xx,y+4,w,h-8,9,9);
                    g.setColor(selectedClips.contains(c.id)?GOLD:fill);g.setStroke(new BasicStroke(selectedClips.contains(c.id)?2f:1f));g.drawRoundRect(xx,y+4,w,h-8,9,9);
                    g.setColor(fill);g.fillRoundRect(xx+1,y+5,Math.max(2,w-2),19,7,7);g.setColor(contrast(fill));g.setFont(getFont().deriveFont(Font.BOLD,11));var group=project.groupFor(c.id);g.drawString(limited(g,group==null?c.name:"["+group.name()+"] "+c.name,Math.max(1,w-12)),xx+6,y+19);
                    if(h<ROW)continue;
                    int lo=c.lowPitch(),hi=Math.max(lo+12,c.highPitch());
                    g.setColor(fill);
                    var previewClip=g.getClip();g.clipRect(xx+1,y+24,Math.max(1,w-2),h-28);
                    long offset=slipping&&c==drag?slipOffset:0;
                    long visibleFrom=tickAt(bounds.x-4)-offset,visibleTo=tickAt(bounds.x+bounds.width+4)-offset+1;
                    for(var n:c.notesIn(visibleFrom,visibleTo)){
                        int nx=x(s+n.start()-c.start+offset),nw=Math.max(2,x(s+n.end()-c.start+offset)-nx);
                        if(showTrackVelocities){int height=Math.max(1,(int)Math.round(n.velocity()*(h-30)/127.0));g.fillRect(nx,y+h-5-height,2,height);}
                        else{int ny=y+h-10-(int)((n.pitch()-lo)*25.0/(hi-lo));g.fillRect(nx,ny,nw,2);}
                    }
                    g.setClip(previewClip);
                }
            }
            for(var issue:issues){
                if(x(issue.tick())>bounds.x+bounds.width)break;
                if(x(issue.end())+7<bounds.x)continue;
                int row=-1;for(int i=0;i<project.tracks.size();i++)if(project.tracks.get(i).id.equals(issue.trackId())){row=i;break;}
                if(row<0)continue;int a=x(issue.tick()),b=x(issue.end()),y=rowTop(row)+rowHeight(project.tracks.get(row))-6;
                if(Math.max(b,a+7)<bounds.x||a>bounds.x+bounds.width||y+3<bounds.y||y-7>bounds.y+bounds.height)continue;g.setColor(issue.kind()==StudioDiagnostics.Kind.POLYPHONY?new Color(0xff8585):GOLD);
                g.fillRect(a,y,Math.max(5,b-a),3);g.fillPolygon(new int[]{a,a+7,a},new int[]{y-7,y,y},3);
            }
            if(drag!=null&&moved&&resizeEdge!=0){int row=project.tracks.indexOf(dragTrack),y=rowTop(row),h=rowHeight(dragTrack);g.setColor(GOLD);g.setStroke(new BasicStroke(2));g.drawRoundRect(x(resizeStart)+2,y+4,Math.max(5,x(resizeEnd)-x(resizeStart)-2),h-8,8,8);}
            else if(drag!=null&&moved&&!slipping&&ghostTrack!=null){int dy=project.tracks.indexOf(ghostTrack)-project.tracks.indexOf(dragTrack);long dt=ghost-drag.start;g.setColor(GOLD);g.setStroke(new BasicStroke(2));for(var r:dragGroup){int row=project.tracks.indexOf(r.track)+dy,y=rowTop(row),h=rowHeight(project.tracks.get(row));g.drawRoundRect(x(r.clip.start+dt)+2,y+4,Math.max(5,x(r.clip.end+dt)-x(r.clip.start+dt)-2),h-8,8,8);}}
            int top=rulerTop();
            if(top>0){
                Graphics2D ruler=(Graphics2D)g.create();ruler.translate(0,top);ruler.clipRect(bounds.x,0,bounds.width,RULER);
                ruler.setColor(new Color(0x263746));ruler.fillRect(bounds.x,0,bounds.width,RULER);ruler.setFont(getFont().deriveFont(11f));
                paintSnapGrid(ruler,this::x,start,limit,timelineBarWidth,RULER,RULER,37);
                for(var m:project.markers){int xx=x(m.tick());if(xx+Math.max(42,ruler.getFontMetrics().stringWidth(m.name())+12)<bounds.x||xx>bounds.x+bounds.width)continue;ruler.setColor(GOLD);ruler.fillRoundRect(xx+1,3,Math.max(42,ruler.getFontMetrics().stringWidth(m.name())+12),18,5,5);ruler.setColor(BG);ruler.drawString(m.name(),xx+7,16);}
                for(var t:project.tempos)if(t.tick()!=0){ruler.setColor(ACCENT);ruler.drawString("♩ "+Math.round(60_000_000.0/t.mpq()),x(t.tick())+5,25);}
                ruler.dispose();
            }
            if(rangeDragging||timeRange!=null){long a=rangeDragging?Math.min(rangeStart,rangeEnd):timeRange.start(),b=rangeDragging?Math.max(rangeStart,rangeEnd):timeRange.end();g.setColor(new Color(0x3868d9c1,true));g.fillRect(x(a),top,Math.max(1,x(b)-x(a)),getHeight()-top);g.setColor(ACCENT);g.drawLine(x(a),top,x(a),getHeight());g.drawLine(x(b),top,x(b),getHeight());}
            g.setColor(ACCENT);g.setStroke(new BasicStroke(2));int cursor=x(playhead);g.drawLine(cursor,top+22,cursor,getHeight());g.fillPolygon(new int[]{cursor-6,cursor+6,cursor},new int[]{top+22,top+22,top+31},3);
            g.dispose();
        }
    }
    final class PianoCanvas extends JComponent implements Scrollable{
        int topPitch=72,NOTE_H=12;final int KEY=100,TOP=25,VEL=53;
        Long automationTick,automationOriginal;
        StudioProject.Track automationOwner;
        int automationValue,automationLane,automationPressX;
        long automationBase;
        void cancelAutomationDrag(){automationTick=null;automationOriginal=null;automationOwner=null;}
        boolean automationCollision(){return automationOwner!=null&&automationTick!=null&&!Objects.equals(automationTick,automationOriginal)&&automationOwner.automation(automationLane).containsKey(automationTick);}
        NavigableMap<Long,Integer> automationPreview(StudioProject.Track t,int cc){
            var points=t.automation(cc);
            if(automationTick==null||automationOwner!=t||automationLane!=cc||automationCollision())return points;
            var preview=new TreeMap<>(points);
            if(automationOriginal!=null)preview.remove(automationOriginal);
            preview.put(automationTick,automationValue);return preview;
        }
        int automationCC(){return StudioAutomation.LANES[Math.max(0,laneMode-1)];}
        long automationTime(int x){return snapGrid().nearestInRange(tick(x),clip.start,clip.end-1);}
        int automationAt(int y){return Math.clamp((int)Math.round((getHeight()-5-y)*StudioAutomation.max(automationCC())/(double)Math.max(1,getHeight()-gridBottom()-12)),0,StudioAutomation.max(automationCC()));}
        int automationY(int value){return getHeight()-5-(int)Math.round(value*(double)Math.max(1,getHeight()-gridBottom()-12)/StudioAutomation.max(automationCC()));}
        EditableNote pressed;
        StudioProject.Clip pressedOwner;
        Rectangle marquee;Point marqueeOrigin;Set<UUID> marqueeBase=Set.of();EdgeDrag edge;
        boolean resize,velocityDrag,auditionDrag;StudioProject.Track auditionTrack;int pressX,pressY,previewVelocity;long delta;int pitchDelta;boolean dragged;
        PianoCanvas(){
            setOpaque(true);setFocusable(true);
            MouseAdapter mouse=new MouseAdapter(){
                public void mouseWheelMoved(MouseWheelEvent e){
                    if(gesture("zoom",e))zoomPiano(wheelFactor(e),e.getX(),e.getY(),true);
                    else if(gesture("horizontalScroll",e))scrollHorizontal(pianoScroll,e);
                    else{topPitch=Math.clamp(topPitch-e.getWheelRotation()*3,0,127);repaint();}
                    e.consume();
                }
                public void mousePressed(MouseEvent e){
                    requestFocusInWindow();
                    if(recording||runMouseCommand(e)||clip==null)return;
                    if(e.getY()<TOP){if(SwingUtilities.isLeftMouseButton(e)&&e.getX()>=keyLeft()+KEY)beginRulerDrag(snapped(tick(e.getX())));return;}
                    int bottom=gridBottom();boolean vel=e.getY()>=bottom;
                    if(e.getX()<keyLeft()+KEY){if(!vel&&SwingUtilities.isLeftMouseButton(e))audition(track,pitchAt(e.getY()),defaultVelocity,playhead);return;}
                    if(vel&&displayLaneMode()>0){
                        if(tick(e.getX())>=clip.end)return;
                        var owner=controllerTarget();if(owner==null)return;
                        int cc=automationCC();var points=owner.automation(cc);long at=automationTime(e.getX());
                        Long near=points.keySet().stream().filter(k->k>=clip.start&&k<clip.end&&Math.abs(x(k)-e.getX())<=8&&Math.abs(automationY(points.get(k))-e.getY())<=9)
                            .min(Comparator.comparingInt(k->Math.abs(x(k)-e.getX())+Math.abs(automationY(points.get(k))-e.getY()))).orElse(null);
                        if(SwingUtilities.isRightMouseButton(e)){if(near!=null){long remove=near;edit(()->points.remove(remove),"Automation point removed from "+owner.name+".");}return;}
                        if(SwingUtilities.isLeftMouseButton(e)){
                            if(near==null&&points.containsKey(at))near=at;
                            automationOwner=owner;automationLane=cc;automationOriginal=near;automationTick=near==null?at:near;
                            automationBase=automationTick;automationPressX=e.getX();automationValue=automationAt(e.getY());repaint();
                        }return;
                    }
                    boolean cycle=!vel&&SwingUtilities.isLeftMouseButton(e)&&gesture("cycleNote",e);
                    var hit=vel?velocityHit(e.getX(),e.getY()):cycle?cycleNoteHit(e.getX(),e.getY()):noteHit(e.getX(),e.getY());pressed=hit==null?null:hit.note();pressedOwner=hit==null?null:hit.owner();
                    auditionDrag=false;auditionTrack=null;
                    if(pressed!=null){
                        if(SwingUtilities.isRightMouseButton(e)){UUID id=pressed.id();var owner=pressedOwner;pressed=null;edit(()->owner.notes.removeIf(n->n.id().equals(id)),"Note deleted.");return;}
                        boolean toggle=gesture("selectNote",e);
                        if(cycle){selectedNotes.clear();selectedNotes.add(pressed.id());}
                        else if(toggle){if(!selectedNotes.add(pressed.id()))selectedNotes.remove(pressed.id());}
                        else if(!selectedNotes.contains(pressed.id())){selectedNotes.clear();selectedNotes.add(pressed.id());}
                        pressX=e.getX();pressY=e.getY();delta=0;pitchDelta=0;dragged=false;velocityDrag=vel;
                        previewVelocity=pressed.velocity();resize=!vel&&Math.abs(e.getX()-x(pressed.end()))<7;
                        auditionDrag=!vel&&!toggle&&SwingUtilities.isLeftMouseButton(e)&&selectedNotes.size()==1;
                        if(auditionDrag){auditionTrack=hit.track();audition(auditionTrack,pressed.pitch(),pressed.velocity(),pressed.start());}
                        refreshSelection();return;
                    }
                    boolean placing=placementHeld||gesture("placeNote",e);boolean addMarquee=gesture("marqueeAdd",e);boolean selecting=gesture("marquee",e)||addMarquee;
                    if(!vel&&SwingUtilities.isLeftMouseButton(e)&&(selecting||(!draw&&!placing))){
                        marqueeOrigin=e.getPoint();marqueeBase=addMarquee?Set.copyOf(selectedNotes):Set.of();
                        selectedNotes.clear();selectedNotes.addAll(marqueeBase);marquee=new Rectangle(e.getX(),e.getY(),1,1);refreshSelection();return;
                    }
                    selectedNotes.clear();refreshSelection();
                    if(!vel&&(draw||placing)&&SwingUtilities.isLeftMouseButton(e)&&!selecting&&tick(e.getX())<clip.end){
                        long at=drawNoteStart(e.getX()),end=Math.min(clip.end,snapGrid().next(at));
                        int pitch=pitchAt(e.getY());edit(()->{var n=EditableNote.create(pitch,defaultVelocity,project.channel(track),at,end);clip.notes.add(n);selectedNotes.add(n.id());},"Note inserted.");audition(track,pitch,defaultVelocity,at);
                    }
                }
                public void mouseDragged(MouseEvent e){
                    if(rulerDragging||marqueeOrigin!=null||automationTick!=null||(pressed!=null&&!velocityDrag)){if(edge==null)edge=new EdgeDrag(pianoScroll,PianoCanvas.this);edge.capture(e,this);}
                    if(rulerDragging){moveRulerDrag(snapped(tick(Math.max(keyLeft()+KEY,e.getX()))));return;}
                    if(automationTick!=null){
                        automationValue=automationAt(e.getY());
                        long shift=Math.round((e.getX()-automationPressX)*StudioProject.PPQ/rollBeatWidth);
                        automationTick=Math.abs(e.getX()-automationPressX)<=3?automationBase:snapGrid().nearestInRange(automationBase+shift,clip.start,clip.end-1);
                        repaint();return;
                    }
                    if(marqueeOrigin!=null){
                        int x=Math.min(marqueeOrigin.x,e.getX()),y=Math.min(marqueeOrigin.y,e.getY());
                        marquee=new Rectangle(x,y,Math.max(1,Math.abs(e.getX()-marqueeOrigin.x)),Math.max(1,Math.abs(e.getY()-marqueeOrigin.y)));
                        selectedNotes.clear();selectedNotes.addAll(marqueeBase);
                        for(var r:rollNotesIn(tick(marquee.x-5),tick(marquee.x+marquee.width+5)+1)){var n=r.note();if(marquee.intersects(new Rectangle(x(Math.max(clip.start,n.start())),py(n.pitch()),Math.max(4,x(Math.min(clip.end,n.end()))-x(Math.max(clip.start,n.start()))),NOTE_H)))selectedNotes.add(n.id());}
                        refreshSelection();return;
                    }
                    if(pressed==null||!selectedNotes.contains(pressed.id()))return;
                    dragged=true;
                    if(velocityDrag){previewVelocity=velocityAt(e.getY());}
                    else{
                        long amount=Math.round((e.getX()-pressX)*StudioProject.PPQ/rollBeatWidth);
                        if(resize)delta=snapGrid().nearestInRange(pressed.end()+amount,pressed.start()+1,pressedOwner.end)-pressed.end();
                        else delta=snapped(pressed.start()+amount)-pressed.start();
                        pitchDelta=(int)Math.round((pressY-e.getY())/(double)NOTE_H);
                        var notes=selected();
                        if(!resize&&!notes.isEmpty()){
                            long low=selectedRefs().stream().mapToLong(r->r.owner().start-r.note().start()).max().orElse(0),high=selectedRefs().stream().mapToLong(r->r.owner().end-r.note().end()).min().orElse(0);
                            delta=snapGrid().nearestInRange(pressed.start()+amount,pressed.start()+low,pressed.start()+high)-pressed.start();
                            int lo=notes.stream().mapToInt(EditableNote::pitch).min().orElse(0),hi=notes.stream().mapToInt(EditableNote::pitch).max().orElse(127);
                            pitchDelta=Math.clamp(pitchDelta,-lo,127-hi);
                        }
                    }repaint();
                }
                public void mouseReleased(MouseEvent e){
                    if(edge!=null)edge.stop();
                    if(rulerDragging){moveRulerDrag(snapped(tick(Math.max(keyLeft()+KEY,e.getX()))));endRulerDrag();return;}
                    if(automationTick!=null){
                        long at=automationTick;int value=automationValue,cc=automationLane;Long original=automationOriginal;var owner=automationOwner;boolean collision=automationCollision();cancelAutomationDrag();
                        if(!project.tracks.contains(owner)||owner!=controllerTarget()||displayLaneMode()==0||cc!=automationCC()){repaint();return;}
                        if(collision){message("Automation point already exists at that tick; no points changed.");repaint();return;}
                        if(original!=null&&original==at&&Objects.equals(owner.automation(cc).get(original),value)){repaint();return;}
                        edit(()->{if(original!=null)owner.automation(cc).remove(original);owner.automationPoint(cc,at,value);},"Automation point set on "+owner.name+".");return;
                    }
                    if(marqueeOrigin!=null){marqueeOrigin=null;marquee=null;refreshSelection();return;}
                    if(pressed==null)return;
                    var n=pressed;boolean commit=dragged&&selectedNotes.contains(n.id());boolean v=velocityDrag,r=resize;long dt=delta;int dp=pitchDelta,dv=previewVelocity-n.velocity();
                    boolean single=auditionDrag;var target=auditionTrack;auditionDrag=false;auditionTrack=null;
                    pressed=null;dragged=false;resize=false;velocityDrag=false;
                    if(commit){edit(()->transformSelected((owner,note)->{
                        if(!selectedNotes.contains(note.id()))return note;
                        if(v)return new EditableNote(note.id(),note.pitch(),Math.clamp(note.velocity()+dv,1,127),note.channel(),note.start(),note.end());
                        if(r)return note.resize(Math.clamp(note.end()+dt,note.start()+1,owner.end));
                        return note.move(dp,dt);
                    }),v?"Note velocity edited.":r?"Note length edited.":"Notes moved.");if(single&&!v&&!r&&(dp!=0||dt!=0))audition(target,n.pitch()+dp,n.velocity(),n.start()+dt);}else repaint();
                }
            };addMouseListener(mouse);addMouseMotionListener(mouse);addMouseWheelListener(mouse);
        }
        String keyLabel(StudioProject.Track t,int p){
            if(t==null)return pitchName(p);
            if(t.drums&&!audio.isLotro()){
                String name=DrumLabels.name(DrumLabels.Kit.MIDI,p,0);return name==null||name.equals("Unknown")?"Drum "+p:name;
            }
            if(t.instrument()==LotroInstrument.BASIC_DRUM||t.drums){
                String name=DrumLabels.name(DrumLabels.Kit.LOTRO,p,t.instrument().octaveDelta*12);return name==null?"Unmapped "+p:name;
            }
            if(t.instrument()==LotroInstrument.BASIC_COWBELL||t.instrument()==LotroInstrument.MOOR_COWBELL)return t.instrument().friendlyName;
            return pitchName(p);
        }
        void drawKeyLabel(Graphics2D g,int pitch,int key,int y){
            Font old=g.getFont();String name=keyLabel(track,pitch);
            float size=Math.max(5,Math.min(17,NOTE_H-2));g.setFont(old.deriveFont(size));
            while(size>5&&g.getFontMetrics().stringWidth(name)>KEY-8){size-=.5f;g.setFont(old.deriveFont(size));}
            FontMetrics fm=g.getFontMetrics();int baseline=y+(NOTE_H-fm.getHeight())/2+fm.getAscent();
            g.drawString(limited(g,name,KEY-8),key+4,Math.min(y+NOTE_H-1,baseline));g.setFont(old);
        }
        void fitPitch(){
            if(clip==null||clip.notes.isEmpty()){int center=track==null?54:54+track.instrument().octaveDelta*12;topPitch=Math.clamp(center+Math.max(1,(gridBottom()-TOP+NOTE_H-1)/NOTE_H)/2,12,127);}
            else{int avg=(int)clip.notes.stream().mapToInt(EditableNote::pitch).average().orElse(60);int rows=Math.max(1,(gridBottom()-TOP+NOTE_H-1)/NOTE_H);topPitch=Math.clamp(avg+rows/2,12,127);}
        }
        void fitVisiblePitches(){
            if(clip==null){fitPitch();return;}
            var pitches=new ArrayList<Integer>();for(var r:rollNotes())pitches.add(r.note().pitch());
            for(var t:project.tracks)if(ghostTrack(t))for(var n:t.notes())if(n.start()<clip.end&&n.end()>clip.start)pitches.add(n.pitch());
            if(pitches.isEmpty()){fitPitch();return;}
            int low=Collections.min(pitches),high=Collections.max(pitches);
            int space=Math.max(NOTE_H*3,gridBottom()-TOP);
            NOTE_H=Math.clamp(space/(high-low+3),7,34);
            int rows=Math.max(1,space/NOTE_H);
            topPitch=Math.clamp(high+Math.max(0,(rows-(high-low+1))/2),0,127);
        }
        int gridBottom(){return Math.max(TOP+NOTE_H*3,getHeight()-VEL);}
        int pitchAt(int y){return Math.clamp(topPitch-(y-TOP)/NOTE_H,0,127);}
        int py(int pitch){return TOP+(topPitch-pitch)*NOTE_H;}
        int x(long tick){return KEY+(int)Math.round((tick-(clip==null?0:clip.start))*rollBeatWidth/StudioProject.PPQ);}
        long tick(int x){return Math.max(0,(clip==null?0:clip.start)+Math.round((x-KEY)*StudioProject.PPQ/rollBeatWidth));}
        long drawNoteStart(int pixel){
            StudioSnapGrid grid=snapGrid();long at=grid.floor(tick(pixel));
            // Pixel rounding can map a painted boundary back to one tick
            // before it. Select the cell whose rendered left edge was hit.
            for(long next=grid.next(at);next<clip.end&&x(next)<=pixel;next=grid.next(at))at=next;
            return Math.clamp(at,clip.start,clip.end-1);
        }
        int velocityAt(int y){return Math.clamp((int)Math.round((getHeight()-5-y)*127.0/Math.max(1,getHeight()-gridBottom()-12)),1,127);}
        int keyLeft(){return pianoScroll==null?0:pianoScroll.getViewport().getViewPosition().x;}
        List<RollNote> noteHits(int x,int y){
            if(clip==null)return List.of();
            return rollNotesIn(tick(x-6),tick(x+2)+1).reversed().stream().filter(r->{var n=r.note();return y>=py(n.pitch())&&y<py(n.pitch())+NOTE_H&&x>=x(Math.max(clip.start,n.start()))&&x<=Math.max(x(n.start())+4,x(Math.min(clip.end,n.end())));}).toList();
        }
        RollNote noteHit(int x,int y){
            var hits=noteHits(x,y);
            return hits.stream().filter(r->selectedNotes.contains(r.note().id())).findFirst().orElse(hits.isEmpty()?null:hits.getFirst());
        }
        RollNote cycleNoteHit(int x,int y){
            var hits=noteHits(x,y);if(hits.isEmpty())return null;
            for(int i=0;i<hits.size();i++)if(selectedNotes.contains(hits.get(i).note().id()))return hits.get((i+1)%hits.size());
            return hits.getFirst();
        }
        int velocityY(int value){return getHeight()-5-Math.max(2,(int)Math.round(value*Math.max(1,getHeight()-gridBottom()-12)/127.0));}
        RollNote velocityHit(int x,int y){
            return rollNotesIn(tick(x-9),tick(x+9)+1).reversed().stream().filter(r->r.note().start()>=clip.start&&Math.abs(x(r.note().start())-x)<=8)
                .min(Comparator.<RollNote>comparingInt(r->Math.abs(x(r.note().start())-x)*2+Math.abs(velocityY(r.note().velocity())-y))
                    .thenComparingInt(r->selectedNotes.contains(r.note().id())?0:1)).orElse(null);
        }
        private void paintAutomation(Graphics2D g,Rectangle b,StudioProject.Track t,boolean target){
            int cc=automationCC(),max=StudioAutomation.max(cc);var points=automationPreview(t,cc);
            if(!target&&points.isEmpty())return;
            var curve=t.curve(cc);int initial=t.initialControl(cc);
            // Start a few pixels outside the damage region so antialiased
            // curve segments crossing its edges match a full repaint.
            int first=Math.max(Math.max(x(clip.start),b.x-4),keyLeft()+KEY),last=Math.min(x(clip.end),b.x+b.width+4);
            Color color=trackColor(t);g.setStroke(new BasicStroke(target?2f:1f));g.setColor(target?color:new Color(color.getRed(),color.getGreen(),color.getBlue(),ghostTrack(t)?75:135));
            if(first>last)return;
            long from=Math.max(clip.start,tick(first-5)),to=Math.min(clip.end,tick(last+5));
            if(from>to)return;
            int prev=automationY(StudioAutomation.value(points,initial,curve,tick(first),max));
            if(curve==StudioAutomation.Curve.STEP){
                int px=first;
                long startTick=Math.clamp(tick(first),clip.start,clip.end),endTick=Math.clamp(tick(last+1),startTick,clip.end);
                for(var point:points.subMap(startTick,false,endTick,true).entrySet()){
                    int xx=Math.clamp(x(point.getKey()),first,last),yy=automationY(point.getValue());
                    g.drawLine(px,prev,xx,prev);g.drawLine(xx,prev,xx,yy);px=xx;prev=yy;
                }
                g.drawLine(px,prev,last,prev);
            }else for(int xx=first+1;xx<=last;xx++){int yy=automationY(StudioAutomation.value(points,initial,curve,tick(xx),max));g.drawLine(xx-1,prev,xx,yy);prev=yy;}
            for(var point:points.subMap(from,true,to,true).entrySet()){
                if(point.getKey()>=clip.end)continue;
                int xx=x(point.getKey()),yy=automationY(point.getValue());if(xx<first-4||xx>last+4)continue;
                if(target)g.fillOval(xx-3,yy-3,7,7);else g.drawOval(xx-2,yy-2,5,5);
            }
            if(target&&automationOwner==t&&automationTick!=null){
                g.setColor(automationCollision()?ACTIVE_RED:GOLD);g.drawOval(x(automationTick)-5,automationY(automationValue)-5,10,10);
            }
        }
        @Override public Dimension getPreferredSize(){return new Dimension(clip==null?900:Math.max(900,x(clip.end)+12),Math.max(140,pianoScroll==null?200:pianoScroll.getViewport().getHeight()));}
        @Override public Dimension getPreferredScrollableViewportSize(){return new Dimension(900,250);}
        @Override public int getScrollableUnitIncrement(Rectangle r,int orientation,int direction){return 42;}
        @Override public int getScrollableBlockIncrement(Rectangle r,int orientation,int direction){return Math.max(42,r.width-72);}
        @Override public boolean getScrollableTracksViewportWidth(){return getParent()!=null&&getPreferredSize().width<getParent().getWidth();}
        @Override public boolean getScrollableTracksViewportHeight(){return true;}
        @Override protected void paintComponent(Graphics gr){
            var g=graphics(gr);Rectangle b=g.getClipBounds();int bottom=gridBottom();g.setColor(BG);g.fillRect(b.x,b.y,b.width,b.height);
            if(clip==null){g.setColor(DIM);g.drawString("Select or create a clip in Arrangement to edit its notes.",20,36);g.dispose();return;}
            g.setColor(new Color(0x263746));g.fillRect(b.x,0,b.width,TOP);g.setFont(getFont().deriveFont(10f));
            for(int p=topPitch;p>=0&&py(p)<bottom;p--){
                int y=py(p);boolean black=Set.of(1,3,6,8,10).contains(p%12);
                boolean outside=showRange&&!StudioIO.playable(track,p);
                int pc=Math.floorMod(p-scaleRoot,12);boolean inScale=scaleType>0&&Arrays.stream(SCALES[scaleType]).anyMatch(v->v==pc);
                g.setColor(outside?new Color(0x35272b):inScale?new Color(0x24403c):black?new Color(0x18212d):new Color(0x222e3a));g.fillRect(KEY,y,Math.max(0,getWidth()-KEY),Math.min(NOTE_H,bottom-y));
                g.setColor(p%12==0?new Color(0x526579):LINE);g.drawLine(KEY,y,getWidth(),y);
                g.setColor(black?new Color(0x344251):new Color(0xc2d2dd));g.fillRect(keyLeft(),y,KEY-2,Math.min(NOTE_H-1,bottom-y));
                g.setColor(black?TEXT:BG);drawKeyLabel(g,p,keyLeft(),y);
            }
            long begin=Math.max(clip.start,project.meterMap().at(tick(b.x-70)).start()),end=Math.min(clip.end,tick(b.x+b.width)+project.bar());
            paintSnapGrid(g,this::x,begin,end,project.bar()*rollBeatWidth/StudioProject.PPQ,TOP,bottom,17);
            // Shade area outside the clip.
            g.setColor(new Color(0x101820));g.fillRect(x(clip.end)+1,TOP,Math.max(0,getWidth()-x(clip.end)-1),bottom-TOP);
            Shape old=g.getClip();g.clipRect(keyLeft()+KEY,TOP,Math.max(0,getWidth()-keyLeft()-KEY),Math.max(0,bottom-TOP));
            if(timeRange!=null&&timeRange.start()<clip.end&&timeRange.end()>clip.start){int left=x(Math.max(clip.start,timeRange.start())),right=x(Math.min(clip.end,timeRange.end()));g.setColor(new Color(0x2868d9c1,true));g.fillRect(left,TOP,Math.max(1,right-left),bottom-TOP);}
            long visibleFrom=Math.max(clip.start,tick(b.x-8)),visibleTo=Math.min(clip.end,tick(b.x+b.width+8)+1);
            for(var t:project.tracks)if(ghostTrack(t))for(var c:t.clips)if(c.start<visibleTo&&c.end>visibleFrom)for(var n:c.notesIn(visibleFrom,visibleTo)){
                Color gc=trackColor(t);g.setColor(new Color(gc.getRed(),gc.getGreen(),gc.getBlue(),105));
                int xx=x(Math.max(clip.start,n.start())),yy=py(n.pitch())+2;
                if(yy+NOTE_H<TOP||yy>bottom)continue;
                g.drawRoundRect(xx,yy,Math.max(4,x(Math.min(n.end(),clip.end))-xx),NOTE_H-4,4,4);
            }
            var visibleNotes=rollNotesIn(visibleFrom,visibleTo);
            var drawNotes=pressed!=null&&dragged&&!velocityDrag&&delta!=0
                ?rollNotesIn(Math.min(visibleFrom,visibleFrom-delta),resize?visibleTo:Math.max(visibleTo,visibleTo-delta)):visibleNotes;
            for(var r:drawNotes.stream().sorted(Comparator.comparing(r->selectedNotes.contains(r.note().id()))).toList()){var n=r.note();
                boolean selected=selectedNotes.contains(n.id());long s=n.start(),e=n.end();int pitch=n.pitch();
                if(selected&&pressed!=null&&dragged&&!velocityDrag){if(resize)e=Math.clamp(e+delta,s+1,r.owner().end);else{s+=delta;e+=delta;pitch+=pitchDelta;}}
                if(e<=clip.start||s>=clip.end)continue;int xx=x(Math.max(clip.start,s)),w=Math.max(4,x(Math.min(clip.end,e))-xx-1),yy=py(pitch)+2;
                if(yy< -NOTE_H||yy>bottom||xx+w<b.x||xx>b.x+b.width)continue;
                g.setColor(showRange&&!StudioIO.playable(r.track(),pitch)?new Color(0xe39864):trackColor(r.track()));g.fillRoundRect(xx,yy,w,NOTE_H-4,5,5);g.setColor(selected?GOLD:contrast(trackColor(r.track()))==Color.WHITE?DIM:new Color(0x172630));g.setStroke(new BasicStroke(selected?2f:1f));g.drawRoundRect(xx,yy,w,NOTE_H-4,5,5);
                if(w>12&&NOTE_H>=9){
                    g.setColor(contrast(trackColor(r.track())));Font oldFont=g.getFont();String label=keyLabel(r.track(),pitch);
                    float size=Math.max(5,Math.min(24,NOTE_H-6));g.setFont(oldFont.deriveFont(size));
                    while(size>5&&(g.getFontMetrics().stringWidth(label)>w-6||g.getFontMetrics().getHeight()>NOTE_H-4)){size-=.5f;g.setFont(oldFont.deriveFont(size));}
                    FontMetrics fm=g.getFontMetrics();if(fm.stringWidth(label)<=w-6&&fm.getHeight()<=NOTE_H-4)g.drawString(label,xx+3,yy+(NOTE_H-4-fm.getHeight())/2+fm.getAscent());g.setFont(oldFont);
                }
            }
            if(marquee!=null){g.setColor(new Color(0x5068d9c1,true));g.fill(marquee);g.setColor(ACCENT);g.setStroke(new BasicStroke(1));g.draw(marquee);}
            g.setClip(old);
            g.setColor(new Color(0x192530));g.fillRect(b.x,bottom,b.width,getHeight()-bottom);g.setColor(LINE);g.drawLine(b.x,bottom,b.x+b.width,bottom);
            g.setColor(DIM);g.drawString("VEL 127",5,bottom+13);g.drawString("0",5,getHeight()-5);int height=Math.max(1,getHeight()-bottom-12);
            if(displayLaneMode()==0)for(var r:visibleNotes.stream().sorted(Comparator.comparingInt((RollNote r)->r.note().velocity()).reversed()).toList()){var n=r.note();if(n.start()<clip.start)continue;
                int xx=x(n.start());if(xx+5<b.x||xx>b.x+b.width)continue;boolean sel=selectedNotes.contains(n.id());int v=n.velocity();if(sel&&pressed!=null&&dragged&&velocityDrag)v=Math.clamp(v+previewVelocity-pressed.velocity(),1,127);
                int h=Math.max(2,(int)Math.round(v*height/127.0));g.setColor(sel?GOLD:trackColor(r.track()));g.fillRoundRect(xx,getHeight()-5-h,5,h,3,3);
            }
            else{
                // Render reference curves first and the only editable curve last.
                var target=controllerTarget();
                for(var other:controllerOverlays())paintAutomation(g,b,other,false);
                if(target!=null)paintAutomation(g,b,target,true);

            }
            // Fixed keyboard and lane label remain visible during horizontal scrolling.
            int key=keyLeft();g.setColor(new Color(0x263746));g.fillRect(key,0,KEY,TOP);
            for(int p=topPitch;p>=0&&py(p)<bottom;p--){
                int y=py(p);boolean black=Set.of(1,3,6,8,10).contains(p%12);
                g.setColor(black?new Color(0x344251):new Color(0xc2d2dd));g.fillRect(key,y,KEY-2,Math.min(NOTE_H-1,bottom-y));
                g.setColor(black?TEXT:BG);drawKeyLabel(g,p,key,y);
            }
            g.setColor(new Color(0x192530));g.fillRect(key,bottom,KEY,getHeight()-bottom);g.setColor(DIM);g.drawString(displayLaneMode()==0?"VEL 127":automationCC()==StudioAutomation.BEND?"BEND 16383":automationCC()==StudioAutomation.PRESSURE?"PRESS 127":"CC"+automationCC()+" 127",key+5,bottom+13);g.drawString("0",key+5,getHeight()-5);
            if(displayLaneMode()>0&&controllerTarget()!=null){var target=controllerTarget();g.setColor(trackColor(target));g.drawString(limited(g,target.name,KEY-10),key+5,bottom+27);}
            g.setColor(ACCENT);if(playhead>=clip.start&&playhead<=clip.end&&x(playhead)>=key+KEY){g.setStroke(new BasicStroke(2));g.drawLine(x(playhead),0,x(playhead),getHeight());}
            g.dispose();
        }
    }
}
