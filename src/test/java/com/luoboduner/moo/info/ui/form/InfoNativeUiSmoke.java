package com.luoboduner.moo.info.ui.form;

import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.SamplingService;
import com.luoboduner.moo.info.util.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Explicit cross-platform native Swing smoke. Launched by scripts/native_ui_smoke.py;
 * never run in Surefire's normal headless unit-test suite. Uses disposable settings
 * and reports only check names (no real machine/process/environment values).
 */
public final class InfoNativeUiSmoke {
    private static final String MARKER = "MOOINFO_NATIVE_UI_FIXTURE";
    private static final List<String> PAGES = List.of(
            "overview", "dashboard", "detail", "cpu", "memory", "storage",
            "network", "processes", "usb", "power", "variables");
    private static final AtomicReference<String> UNCAUGHT = new AtomicReference<>();

    private InfoNativeUiSmoke() {}

    public static void main(String[] args) {
        int exit = 1;
        boolean validated = false;
        try {
            verifyFixture(args);
            validated = true;
            Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                    UNCAUGHT.compareAndSet(null, error.getClass().getSimpleName()));
            boolean dark = "dark".equals(args[1]);
            int seconds = Integer.parseInt(args[2]);
            run(dark, seconds);
            System.out.println("MOOINFO_UI_SMOKE_OK theme=" + args[1]
                    + ",pages=11,compact=720x480,sidebarIcons=true,sidebarContrast=true,pageIcons=true,readOnly=true,emptyBattery=true,pauseResume=true,minimizeRestore=true");
            exit = 0;
        } catch (Throwable error) {
            // Do not print raw exception messages or stack traces (host data may be embedded).
            Throwable cause = error;
            while (cause instanceof ExecutionException && cause.getCause() != null) cause = cause.getCause();
            String check = cause instanceof CheckFailure f ? f.check : cause.getClass().getSimpleName();
            System.out.println("MOOINFO_UI_SMOKE_FAIL " + check);
        } finally {
            // Do not initialize App (and thus real settings) if the early guard refused the profile.
            if (validated) {
                try { SamplingService.shutdown(); } catch (Throwable ignored) {}
                try {
                    if (App.mainFrame != null) edt(() -> { App.mainFrame.dispose(); return null; });
                } catch (Throwable ignored) {}
            }
            System.exit(exit);
        }
    }

    /** Guard runs before touching the App/config singleton. */
    private static void verifyFixture(String[] args) throws Exception {
        require(args.length == 3, "invalid_arguments");
        require("light".equals(args[1]) || "dark".equals(args[1]), "invalid_theme");
        require(Integer.parseInt(args[2]) >= 2 && Integer.parseInt(args[2]) <= 30, "invalid_soak");
        Path base = Path.of(args[0]).toRealPath();
        Path home = Path.of(System.getProperty("user.home")).toRealPath();
        require(base.getFileName().toString().startsWith("mooinfo-native-ui-"), "nonfixture_directory");
        require(home.equals(base.resolve("home")), "nonfixture_home");
        require(home.equals(Path.of(Objects.requireNonNull(System.getenv("HOME"))).toRealPath()), "nonfixture_environment");
        require(MARKER.equals(System.getenv("MOOINFO_NATIVE_UI_FIXTURE")), "nonfixture_environment_marker");
        require(MARKER.equals(Files.readString(home.resolve(".mooinfo-ui-fixture"))), "nonfixture_marker");
        require(Path.of(System.getProperty("java.io.tmpdir")).toRealPath().equals(base.resolve("tmp")), "nonfixture_tmp");
        require(!GraphicsEnvironment.isHeadless(), "native_display_required");
    }

    private static void run(boolean dark, int seconds) throws Exception {
        require(!App.config.isAutoCheckUpdate() && !App.config.isAutoDownloadUpdate(), "updates_must_be_disabled");
        App.main(new String[0]);
        waitFor("startup_ready", Duration.ofSeconds(45), App::isUpdateReady);
        MainWindow shell = edt(MainWindow::getInstance);
        JFrame frame = edt(() -> App.mainFrame);
        require(frame != null && edt(frame::isShowing), "main_frame_not_showing");
        require(edt(UIUtil::isDarkLaf) == dark, "theme_not_applied");
        require(edt(() -> UIManager.getLookAndFeel().getClass().getSimpleName())
                .equals(dark ? "FlatMacDarkLaf" : "FlatLightLaf"), "actual_look_and_feel");
        require(edt(() -> shell.getTabbedPane().getTabCount()) == PAGES.size(), "missing_pages");

        edt(() -> { frame.setExtendedState(JFrame.NORMAL); frame.setSize(720, 480); frame.validate(); return null; });
        waitFor("compact_window", Duration.ofSeconds(8), () -> edt(() ->
                Math.abs(frame.getWidth() - 720) <= 2 && Math.abs(frame.getHeight() - 480) <= 2));

        verifyCollapsedSidebar(shell);
        verifySidebarColors(shell);
        // Expand and collapse again: buttons retain labels, tooltips, and exact geometry.
        click(shell,"toggle-sidebar");
        edt(()->{frame.validate();AbstractButton b=(AbstractButton) named(shell.getMainPanel(),"nav-overview");
            require(b.getText()!=null&&!b.getText().isBlank(),"expanded_sidebar_label");return null;});
        click(shell,"toggle-sidebar");
        verifyCollapsedSidebar(shell);

        // Native sidebar controls, names and actual tab selection, not hand-built fake views.
        for (String id : PAGES) {
            select(shell, id);
            waitFor("visible_" + id, Duration.ofSeconds(6), () -> edt(() -> {
                Component selected = shell.getTabbedPane().getSelectedComponent();
                return selected != null && selected.isShowing() && selected.getWidth() > 80 && selected.getHeight() > 80;
            }));
            edt(() -> {
                Component selected = shell.getTabbedPane().getSelectedComponent();
                require(("page-" + id).equals(selected.getName()), "page_identity_" + id);
                require(noInitializationFailure(selected), "page_failed_" + id);
                verifyReadOnly(selected, id);
                if("overview".equals(id)||"detail".equals(id))verifyPageIcons(selected,id);
                return null;
            });
        }

        // Ensure the synthetic secret-like environment row is never rendered in plaintext.
        // If the implementation suppresses it entirely, that is also an acceptable safe default.
        select(shell, "variables");
        waitFor("variables_sample", Duration.ofSeconds(15), () -> SamplingService.status("variables").completed() > 0);
        edt(() -> {
            Component selected = shell.getTabbedPane().getSelectedComponent();
            verifyReadOnly(selected, "variables");
            for (Component component : descendants(selected)) {
                if (component instanceof JTable table) for (int row = 0; row < table.getRowCount(); row++) {
                    for (int col = 0; col < table.getColumnCount(); col++)
                        require(!String.valueOf(table.getValueAt(row,col)).contains("synthetic-token-not-real"),
                                "unmasked_fixture_environment");
                }
            }
            return null;
        });

        // Exercise the real renderer with a synthetic empty battery list; works even on a laptop.
        select(shell, "power");
        edt(() -> { SamplingService.setPaused(true); return null; });
        waitFor("power_idle", Duration.ofSeconds(15), () -> !SamplingService.status("power").running());
        edt(() -> {
            PowerSourceForm power = PowerSourceForm.getInstance();
            power.applyPowerInfo(List.of());
            require(power.getPowerInfoTextPane().getText().contains("No battery or UPS detected"), "empty_battery_state");
            require(!power.getPowerInfoTextPane().isEditable(), "editable_power_info");
            return null;
        });
        edt(() -> { SamplingService.setPaused(false); return null; });

        // Actual sampler gating and controls: selected memory page updates; other pages don't poll.
        select(shell, "memory");
        waitFor("memory_sample", Duration.ofSeconds(15), () -> SamplingService.status("memory").completed() > 0);
        select(shell, "cpu");
        waitFor("inactive_memory_idle", Duration.ofSeconds(10), () -> !SamplingService.status("memory").running());
        long inactive = SamplingService.status("memory").completed();
        Thread.sleep(1_700);
        require(SamplingService.status("memory").completed() == inactive, "inactive_page_polling");

        select(shell, "memory");
        waitFor("active_memory_resume", Duration.ofSeconds(15), () -> SamplingService.status("memory").completed() > inactive);
        click(shell, "pause-sampling");
        require(SamplingService.isPaused(), "pause_control");
        waitFor("paused_memory_idle", Duration.ofSeconds(12), () -> !SamplingService.status("memory").running());
        long paused = SamplingService.status("memory").completed();
        Thread.sleep(1_700);
        require(SamplingService.status("memory").completed() == paused, "paused_polling");
        click(shell, "refresh-page");
        waitFor("manual_refresh_paused", Duration.ofSeconds(15), () -> SamplingService.status("memory").completed() > paused);
        require(SamplingService.isPaused(), "manual_refresh_changed_pause");
        waitFor("manual_refresh_idle", Duration.ofSeconds(12), () -> !SamplingService.status("memory").running());
        long refreshed = SamplingService.status("memory").completed();
        Thread.sleep(1_200);
        require(SamplingService.status("memory").completed() == refreshed, "manual_refresh_repeated");
        click(shell, "pause-sampling");
        require(!SamplingService.isPaused(), "resume_control");
        waitFor("resumed_sampling", Duration.ofSeconds(15), () -> SamplingService.status("memory").completed() > refreshed);

        // Dispatch the actual native listener events deterministically: Xvfb need not have a window
        // manager capable of physically minimizing a window. No Robot clicks or user windows touched.
        edt(() -> {
            frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_ICONIFIED));
            frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.NORMAL, Frame.ICONIFIED));
            return null;
        });
        waitFor("minimize_listener", Duration.ofSeconds(6), () -> !SamplingService.isWindowVisible());
        waitFor("minimized_memory_idle", Duration.ofSeconds(12), () -> !SamplingService.status("memory").running());
        long hidden = SamplingService.status("memory").completed();
        Thread.sleep(1_700);
        require(SamplingService.status("memory").completed() == hidden, "minimized_polling");
        edt(() -> {
            frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_DEICONIFIED));
            frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.ICONIFIED, Frame.NORMAL));
            return null;
        });
        waitFor("restore_listener", Duration.ofSeconds(6), SamplingService::isWindowVisible);
        waitFor("restored_sampling", Duration.ofSeconds(15), () -> SamplingService.status("memory").completed() > hidden);

        // Modest bounded real Swing soak: switch pages and resize, enforce an EDT deadline.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        int round = 0;
        do {
            final int width = round % 2 == 0 ? 1040 : 720;
            final int height = round % 2 == 0 ? 700 : 480;
            edt(() -> { frame.setSize(width, height); frame.validate(); return null; });
            select(shell, PAGES.get(round++ % PAGES.size()));
            Thread.sleep(140);
            checkUncaught();
        } while (System.nanoTime() < deadline);
        edt(() -> { frame.validate(); require(frame.isDisplayable(), "frame_closed_during_soak"); return null; });
        checkUncaught();
        require(edt(() -> !App.config.isAutoCheckUpdate() && !App.config.isAutoDownloadUpdate()), "update_settings_changed");
    }

    private static void verifyPageIcons(Component root,String id)throws CheckFailure{
        int count=0;
        Color tint=SidebarIconPalette.tint(false);
        for(Component c:descendants(root)){
            if(c instanceof JLabel label && label.getIcon() instanceof com.formdev.flatlaf.extras.FlatSVGIcon icon){
                require(icon.getIconWidth()>=20 && icon.getIconHeight()>=20,"page_icon_geometry_"+id);
                require(paintedTint(icon,label,tint),"page_icon_color_"+id);
                count++;
            }
        }
        require(count==("overview".equals(id)?9:11),"page_icon_count_"+id);
    }

    private static boolean paintedTint(Icon icon,Component component,Color color){
        var image=new java.awt.image.BufferedImage(icon.getIconWidth(),icon.getIconHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics=image.createGraphics();icon.paintIcon(component,graphics,0,0);graphics.dispose();
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
            int argb=image.getRGB(x,y);
            if((argb>>>24)>=150){
                Color pixel=new Color(argb,true);
                if(Math.abs(pixel.getRed()-color.getRed())<=5&&Math.abs(pixel.getGreen()-color.getGreen())<=5&&Math.abs(pixel.getBlue()-color.getBlue())<=5)return true;
            }
        }
        return false;
    }

    private static void verifySidebarColors(MainWindow shell)throws Exception{
        edt(()->{
            for(String id:PAGES){
                AbstractButton b=(AbstractButton)named(shell.getMainPanel(),"nav-"+id);
                for(boolean selected:new boolean[]{false,true}){
                    Icon icon=selected?b.getSelectedIcon():b.getIcon();
                    require(icon!=null,"sidebar_missing_color_icon_"+id);
                    Color color=SidebarIconPalette.tint(selected),background=SidebarIconPalette.background(selected);
                    require(SidebarIconPalette.contrast(color,background)>=4.5,"sidebar_color_contrast_"+id);
                    require(paintedTint(icon,b,color),"sidebar_tint_not_painted_"+id);
                }
            }
            return null;
        });
    }

    private static void verifyCollapsedSidebar(MainWindow shell)throws Exception{
        waitFor("collapsed_sidebar_geometry",Duration.ofSeconds(6),()->edt(()->{
            App.mainFrame.validate();
            JScrollPane scroll=(JScrollPane)named(shell.getMainPanel(),"sidebar-scroll");
            if(scroll==null)return false;
            int viewport=scroll.getViewport().getExtentSize().width;
            for(String id:PAGES){
                var c=named(shell.getMainPanel(),"nav-"+id);
                if(!(c instanceof AbstractButton b)||b.getIcon()==null||b.getText()!=null&&!b.getText().isBlank())return false;
                Insets in=b.getInsets();
                Rectangle available=new Rectangle(in.left,in.top,b.getWidth()-in.left-in.right,b.getHeight()-in.top-in.bottom);
                Rectangle icon=new Rectangle(),label=new Rectangle();
                SwingUtilities.layoutCompoundLabel(b,b.getFontMetrics(b.getFont()),null,b.getIcon(),b.getVerticalAlignment(),b.getHorizontalAlignment(),b.getVerticalTextPosition(),b.getHorizontalTextPosition(),available,icon,label,b.getIconTextGap());
                if(b.getWidth()>viewport||icon.width!=b.getIcon().getIconWidth()||icon.height!=b.getIcon().getIconHeight()||
                   icon.x<0||icon.y<0||icon.x+icon.width>b.getWidth()||icon.y+icon.height>b.getHeight()||
                   Math.abs(icon.getCenterX()-b.getWidth()/2d)>2||Math.abs(icon.getCenterY()-b.getHeight()/2d)>2||
                   b.getToolTipText()==null)return false;
            }
            return true;
        }));
    }

    private static void select(MainWindow shell, String id) throws Exception {
        edt(() -> {
            Component found = named(shell.getMainPanel(), "nav-" + id);
            require(found instanceof AbstractButton, "missing_nav_" + id);
            AbstractButton button = (AbstractButton) found;
            String accessible = button.getAccessibleContext().getAccessibleName();
            require(accessible != null && !accessible.isBlank(), "nav_accessibility_" + id);
            button.doClick(0);
            require(id.equals(shell.getCurrentPageId()), "nav_selection_" + id);
            shell.getMainPanel().validate();
            return null;
        });
        checkUncaught();
    }

    private static void click(MainWindow shell, String name) throws Exception {
        edt(() -> {
            Component component = named(shell.getMainPanel(), name);
            require(component instanceof AbstractButton && component.isEnabled(), "missing_control_" + name);
            ((AbstractButton) component).doClick(0);
            return null;
        });
    }

    private static Component named(Component root, String name) {
        if (name.equals(root.getName())) return root;
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                Component found = named(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static List<Component> descendants(Component root) {
        List<Component> result = new ArrayList<>();
        result.add(root);
        if (root instanceof Container c) for (Component child : c.getComponents()) result.addAll(descendants(child));
        return result;
    }

    private static boolean noInitializationFailure(Component root) {
        for (Component child : descendants(root)) {
            if (child instanceof JLabel label && label.getText() != null
                    && label.getText().contains("Page initialization failed")) return false;
        }
        return true;
    }

    private static void verifyReadOnly(Component root, String id) throws CheckFailure {
        for (Component component : descendants(root)) {
            if (component instanceof JTextPane pane) require(!pane.isEditable(), "editable_text_" + id);
            if (component instanceof JTable table) {
                for (int row = 0; row < Math.min(5, table.getRowCount()); row++) {
                    for (int col = 0; col < table.getColumnCount(); col++)
                        require(!table.isCellEditable(row, col), "editable_table_" + id);
                }
            }
        }
    }

    private static void checkUncaught() throws CheckFailure { require(UNCAUGHT.get() == null, "uncaught_application_exception"); }

    private interface CheckedCondition { boolean test() throws Exception; }

    private static void waitFor(String check, Duration timeout, CheckedCondition condition) throws Exception {
        long until = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < until) {
            checkUncaught();
            if (condition.test()) return;
            Thread.sleep(90);
        }
        throw new CheckFailure(check);
    }

    private static <T> T edt(Callable<T> task) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return task.call();
        FutureTask<T> future = new FutureTask<>(task);
        SwingUtilities.invokeLater(future);
        return future.get(9, TimeUnit.SECONDS);
    }

    private static void require(boolean condition, String name) throws CheckFailure {
        if (!condition) throw new CheckFailure(name);
    }
    private static final class CheckFailure extends Exception {
        final String check;
        CheckFailure(String check) { this.check = check; }
    }
}
