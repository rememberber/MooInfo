package com.luoboduner.moo.info.util;

import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.Init;
import com.luoboduner.moo.info.ui.UiConsts;
import com.luoboduner.moo.info.update.InfoRestartUpdate;
import com.luoboduner.moo.info.update.InfoUpdateFiles;
import com.luoboduner.moo.info.update.InfoUpdateTrust;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import java.awt.Desktop;
import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Single-flight signed updater shared by background checks and the manual dialog. */
@Slf4j
public final class UpdateDownloadManager {
    public enum Status { IDLE, DOWNLOADING, READY, INSTALLING, MANUAL, ERROR }
    private static final UpdateDownloadManager INSTANCE = new UpdateDownloadManager();
    private final CopyOnWriteArrayList<Consumer<UpdateDownloadManager>> listeners = new CopyOnWriteArrayList<>();
    @Getter private volatile Status status = Status.IDLE;
    @Getter private volatile String version, releaseNotesHtml;
    @Getter private volatile int percent;
    @Getter private volatile File downloadedFile;
    private volatile InfoUpdateTrust.Asset verifiedAsset;

    public static UpdateDownloadManager getInstance() { return INSTANCE; }
    private UpdateDownloadManager() {}
    public void addListener(Consumer<UpdateDownloadManager> listener) { listeners.add(listener); listener.accept(this); }
    public void removeListener(Consumer<UpdateDownloadManager> listener) { listeners.remove(listener); }

    public synchronized void startSilentDownload(String newVersion, String notes) {
        String normalized;
        try {
            normalized = InfoUpdateTrust.version(newVersion);
            if (InfoUpdateTrust.compare(normalized, UiConsts.APP_VERSION) <= 0) return;
        } catch (IllegalArgumentException ignored) { return; }
        if (status == Status.DOWNLOADING || status == Status.INSTALLING) return;
        if (normalized.equals(version) && status == Status.READY && downloadedFile != null && downloadedFile.isFile()) {
            if (notes != null) releaseNotesHtml = notes;
            fire();
            return;
        }
        version = normalized;
        releaseNotesHtml = notes;
        percent = 0;
        downloadedFile = null;
        verifiedAsset = null;
        status = Status.DOWNLOADING;
        fire();
        Thread.ofVirtual().name("mooinfo-update-download").start(() -> {
            try {
                if (!InfoRestartUpdate.supported()) { status = Status.MANUAL; return; }
                var asset = InfoUpdateTrust.fetch(normalized, UiConsts.APP_VERSION);
                Path archive = InfoUpdateTrust.download(asset, InfoUpdateFiles.cache(), p -> { percent = p; fire(); });
                verifiedAsset = asset;
                downloadedFile = archive.toFile();
                percent = 100;
                status = Status.READY;
            } catch (Exception e) {
                log.warn("Signed MooInfo update unavailable: {}", e.getClass().getSimpleName());
                status = Status.MANUAL;
            } finally { fire(); }
        });
    }

    public void openReleasePage() {
        try { Desktop.getDesktop().browse(InfoUpdateTrust.releasePage(version)); }
        catch (Exception e) { JOptionPane.showMessageDialog(App.mainFrame, UiConsts.GITHUB_RELEASES_URL); }
    }

    public synchronized void installAndExit() {
        if (status == Status.MANUAL || status == Status.ERROR) { openReleasePage(); return; }
        if (status != Status.READY || verifiedAsset == null || downloadedFile == null) return;
        if (!App.isUpdateReady()) {
            JOptionPane.showMessageDialog(App.mainFrame, "Please wait until MooInfo finishes starting.");
            return;
        }
        final Path archive = downloadedFile.toPath();
        final var asset = verifiedAsset;
        status = Status.INSTALLING;
        fire();
        if (JOptionPane.showConfirmDialog(App.mainFrame,
                "Restart MooInfo to install the verified update? Your settings will be backed up.",
                "Restart and update", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            status = Status.READY;
            fire();
            return;
        }
        Thread.ofVirtual().name("mooinfo-update-install").start(() -> {
            Path stage = null;
            try {
                stage = InfoRestartUpdate.prepare(asset, archive);
                InfoRestartUpdate.startHelper(stage);
                final Path prepared = stage;
                SwingUtilities.invokeLater(() -> {
                    try {
                        if (!InfoRestartUpdate.supported()) throw new IllegalStateException("Installation changed");
                        App.config.save();
                        Init.shutdown();
                    } catch (Exception e) {
                        InfoRestartUpdate.abandon(prepared);
                        status = Status.READY;
                        fire();
                        JOptionPane.showMessageDialog(App.mainFrame, "Update could not restart safely. Please retry.");
                    }
                });
            } catch (Exception e) {
                if (stage != null) InfoRestartUpdate.abandon(stage);
                log.warn("MooInfo update preparation failed", e);
                status = Status.MANUAL;
                fire();
            }
        });
    }

    public synchronized void cleanupIfIdle() {
        if (status != Status.DOWNLOADING && status != Status.INSTALLING && status != Status.READY)
            InfoRestartUpdate.cleanup();
    }

    private void fire() {
        Runnable action = () -> listeners.forEach(listener -> {
            try { listener.accept(this); }
            catch (Exception e) { log.debug("Update listener failed", e); }
        });
        if (SwingUtilities.isEventDispatchThread()) action.run(); else SwingUtilities.invokeLater(action);
    }
}
