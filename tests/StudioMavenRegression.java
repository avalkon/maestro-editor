package com.digero.maestro.noteedit;

/** The standalone tests share the same Maven test lifecycle without requiring the SoundFont. */
public class StudioMavenRegression {
    public static void main(String[] args)throws Exception {
        StudioRegression.main(new String[0]);
        StudioPlaybackRegression.main(new String[0]);
        StudioCompositionRegression.main(new String[0]);
        StudioPhaseRegression.main(new String[0]);
        StudioNavigationRegression.main(new String[0]);
        StudioWorkspaceRegression.main(new String[0]);
        StudioComposerRegression.main(new String[0]);
        StudioPhaseSixRegression.main(new String[0]);
        StudioPhaseSevenRegression.main(new String[0]);
        StudioPhaseEightRegression.main(new String[0]);
        StudioMidiSurfaceRegression.main(new String[0]);
        StudioMidiProfilesRegression.main(new String[0]);
        StudioSavedSurfacesRegression.main(new String[0]);
        StudioSurfaceTransportRegression.main(new String[0]);
        StudioSurfaceAutomationRegression.main(new String[0]);
        StudioCompactJogRegression.main(new String[0]);
        StudioMultiRollRegression.main(new String[0]);
        StudioPatternLibraryRegression.main(new String[0]);
        StudioClipPasteRegression.main(new String[0]);
        StudioPerformanceRegression.main(new String[0]);
        StudioPersistenceRegression.main(new String[0]);
        StudioAudioMemoryRegression.main(new String[0]);
        StudioDesktopRegression.main(new String[0]);
        StudioSoundfontInstallRegression.main(new String[0]);
        StudioExternalOpenRegression.main(new String[0]);
        StudioUiSmoke.main(args);
    }
}
