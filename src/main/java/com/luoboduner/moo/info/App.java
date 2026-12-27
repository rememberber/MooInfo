package com.luoboduner.moo.info;

import cn.hutool.core.thread.ThreadUtil;
import com.formdev.flatlaf.extras.FlatDesktop;
import com.formdev.flatlaf.extras.FlatInspector;
import com.formdev.flatlaf.extras.FlatUIDefaultsInspector;
import com.formdev.flatlaf.util.SystemInfo;
import com.luoboduner.moo.info.ui.Init;
import com.luoboduner.moo.info.ui.dialog.AboutDialog;
import com.luoboduner.moo.info.ui.dialog.SettingDialog;
import com.luoboduner.moo.info.ui.form.LoadingForm;
import com.luoboduner.moo.info.ui.form.MainWindow;
import com.luoboduner.moo.info.ui.frame.MainFrame;
import com.luoboduner.moo.info.util.ConfigUtil;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.UpgradeUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.exception.ExceptionUtils;

import javax.swing.*;
import java.awt.*;

/**
 * Main Enter!
 *
 * @author <a href="https://github.com/rememberber">RememBerBer</a>
 * @since 2021/11/07.
 */
@Slf4j
public class App {

    public static ConfigUtil config = ConfigUtil.getInstance();

    public static MainFrame mainFrame;

    public static oshi.SystemInfo si;
    private static volatile boolean updateReady;
    public static boolean isUpdateReady() { return updateReady; }

    public static void main(String[] args) {

        if (SystemInfo.isMacOS) {
//            java -Xdock:name="MooInfo" -Xdock:icon=MooInfo.jpg ... (whatever else you normally specify here)
//            java -Xms64m -Xmx256m -Dapple.awt.application.name="MooInfo" -Dcom.apple.mrj.application.apple.menu.about.name="MooInfo" -cp "./lib/*" com.luoboduner.moo.info.App
            System.setProperty("apple.laf.useScreenMenuBar", "true");
            System.setProperty("apple.awt.application.name", "MooInfo");
            System.setProperty("com.apple.mrj.application.apple.menu.about.name", "MooInfo");
            System.setProperty("apple.awt.application.appearance", "system");
            System.setProperty("flatlaf.useRoundedPopupBorder", "true");

            FlatDesktop.setAboutHandler(() -> EdtUtil.run(() -> {
                try {
                    AboutDialog dialog = new AboutDialog();

                    dialog.pack();
                    dialog.setVisible(true);
                } catch (Exception e2) {
                    log.error(ExceptionUtils.getStackTrace(e2));
                }
            }));
            FlatDesktop.setPreferencesHandler(() -> EdtUtil.run(() -> {
                try {
                    SettingDialog dialog = new SettingDialog();

                    dialog.pack();
                    dialog.setVisible(true);
                } catch (Exception e2) {
                    log.error(ExceptionUtils.getStackTrace(e2));
                }
            }));
            FlatDesktop.setQuitHandler(FlatDesktop.QuitResponse::performQuit);

        }

        com.luoboduner.moo.info.util.I18n.initialize(config.getProps("uiLanguage"));
        Init.initTheme();

        // install inspectors
        FlatInspector.install("ctrl shift alt X");
        FlatUIDefaultsInspector.install("ctrl shift alt Y");

        EdtUtil.run(() -> {
            mainFrame = new MainFrame();
            mainFrame.init();
            JPanel loadingPanel = new LoadingForm().getLoadingPanel();
            mainFrame.add(loadingPanel);
            mainFrame.pack();
            mainFrame.setVisible(true);

            if (config.isDefaultMaxWindow()) {
                mainFrame.setExtendedState(JFrame.MAXIMIZED_BOTH);
            }

            mainFrame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);

            // Heavy work off the EDT; switch content pane when ready
            ThreadUtil.execute(() -> {
                UpgradeUtil.smoothUpgrade();
                si = new oshi.SystemInfo();

                EdtUtil.run(() -> {
                    Init.initGlobalFont();
                    mainFrame.setContentPane(MainWindow.getInstance().getMainPanel());
                    MainWindow.getInstance().init();
                    Init.initAllTab();
                    Init.initOthers();
                    mainFrame.remove(loadingPanel);
                    mainFrame.revalidate();
                    mainFrame.repaint();
                    final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(35);
                    Timer readyTimer = new Timer(120, null);
                    readyTimer.addActionListener(event -> {
                        var page = MainWindow.getInstance().getCurrentPageId();
                        var sample = com.luoboduner.moo.info.util.SamplingService.status(page);
                        boolean ready = com.luoboduner.moo.info.ui.form.OverviewForm.isOverviewReady()
                                || (sample.completed() > 0 && sample.error() == null && mainFrame.isShowing());
                        if (ready) {
                            readyTimer.stop(); updateReady = true;
                            SwingUtilities.invokeLater(() -> {
                                try { com.luoboduner.moo.info.update.InfoRestartUpdate.markReady(); }
                                catch (Exception e) {
                                    log.error("MooInfo update readiness could not be verified", e);
                                    if (System.getenv("MOOINFO_OTA_UPDATE_STAGE") != null) System.exit(1);
                                }
                                Thread.ofVirtual().name("mooinfo-update-cleanup").start(
                                        com.luoboduner.moo.info.util.UpdateDownloadManager.getInstance()::cleanupIfIdle);
                            });
                        } else if (System.nanoTime() > deadline && System.getenv("MOOINFO_OTA_UPDATE_STAGE") != null) {
                            readyTimer.stop(); System.exit(1);
                        }
                    });
                    readyTimer.start();
                });
            });
        });
    }
}
