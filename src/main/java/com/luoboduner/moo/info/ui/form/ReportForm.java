package com.luoboduner.moo.info.ui.form;

import com.luoboduner.moo.info.util.DiagnosticReport;
import com.luoboduner.moo.info.util.I18n;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/**
 * Preview before copying or saving. Opening this dialog only collects the
 * narrow local snapshot; no network or export occurs until explicit action.
 */
public final class ReportForm {
    private final JDialog dialog;
    private final JComboBox<DiagnosticReport.Format> format =
            new JComboBox<>(DiagnosticReport.Format.values());
    private final JTextArea preview = new JTextArea(20, 64);
    private final JLabel status = new JLabel();
    private final JButton refresh = new JButton(t("Refresh report", "刷新报告"));
    private final JButton copy = new JButton(t("Copy preview", "复制预览"));
    private final JButton save = new JButton(t("Save locally…", "保存到本地…"));
    private DiagnosticReport.Snapshot snapshot;
    private SwingWorker<DiagnosticReport.Snapshot, Void> collector;
    private SwingWorker<Void, Void> writer;
    private boolean closed;

    private static String t(String english, String chinese) {
        return I18n.text(english, chinese);
    }

    /** Launch safely from either a Swing menu/button or a background callback. */
    public static void open(Component parent) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> open(parent));
            return;
        }
        new ReportForm(parent).show();
    }

    private ReportForm(Component parent) {
        Window owner = parent instanceof Window window ? window
                : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        dialog = new JDialog(owner, t("Privacy-safe diagnostic report", "隐私安全诊断报告"),
                Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                closed = true;
                if (collector != null) collector.cancel(true);
                // A user-initiated write is not interrupted mid-file.
            }
        });

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        dialog.setContentPane(root);

        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.add(new JLabel(t("Only approved diagnostic fields are included.",
                "仅包含预先允许的诊断字段。")));
        JTextArea privacy = new JTextArea(t(
                "No host name, serial number, IP/MAC address, account, file path, environment variable, "
                        + "process name or command line is included. Only the root filesystem capacity and aggregate link state are shown. "
                        + "Review the exact export below. Nothing is uploaded.",
                "不包含主机名、序列号、IP/MAC 地址、账号、文件路径、环境变量、进程名或命令行。"
                        + "磁盘仅展示根文件系统容量，网络仅展示汇总链路状态。请先核对下方实际导出内容；不会上传。"));
        privacy.setEditable(false);
        privacy.setLineWrap(true);
        privacy.setWrapStyleWord(true);
        privacy.setOpaque(false);
        privacy.setRows(3);
        privacy.setAlignmentX(Component.LEFT_ALIGNMENT);
        privacy.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        privacy.getAccessibleContext().setAccessibleName(t("Privacy explanation", "隐私说明"));
        head.add(privacy);
        JPanel chooser = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 4));
        chooser.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel formatLabel = new JLabel(t("Export format", "导出格式"));
        formatLabel.setLabelFor(format);
        chooser.add(formatLabel);
        chooser.add(format);
        chooser.add(refresh);
        head.add(chooser);
        root.add(head, BorderLayout.NORTH);

        preview.setEditable(false);
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, Math.max(12, preview.getFont().getSize())));
        preview.getAccessibleContext().setAccessibleName(t("Exact export preview", "实际导出预览"));
        root.add(new JScrollPane(preview), BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8, 8));
        footer.add(status, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        actions.add(copy);
        actions.add(save);
        JButton close = new JButton(t("Close", "关闭"));
        actions.add(close);
        footer.add(actions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        refresh.addActionListener(e -> collect());
        format.addActionListener(e -> render());
        copy.addActionListener(e -> copy());
        save.addActionListener(e -> save());
        close.addActionListener(e -> dialog.dispose());
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);

        dialog.pack();
        dialog.setMinimumSize(new Dimension(560, 370));
        dialog.setLocationRelativeTo(parent);
    }

    private void show() {
        collect();
        dialog.setVisible(true);
    }

    private void collect() {
        if (closed || collector != null || writer != null) return;
        snapshot = null;
        preview.setText("");
        status.setText(t("Collecting locally…", "正在本地采集…"));
        updateActions();
        SwingWorker<DiagnosticReport.Snapshot, Void> worker = new SwingWorker<>() {
            @Override
            protected DiagnosticReport.Snapshot doInBackground() {
                return DiagnosticReport.collect();
            }

            @Override
            protected void done() {
                if (collector != this) return;
                collector = null;
                if (closed) return;
                try {
                    snapshot = get();
                    status.setText(t("Ready — review before exporting.", "已就绪，请核对后再导出。"));
                    render();
                } catch (CancellationException ignored) {
                    status.setText(t("Collection canceled.", "已取消采集。"));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    status.setText(t("Collection interrupted.", "采集已中断。"));
                } catch (ExecutionException failure) {
                    // Raw exception details may include paths or identifiers.
                    status.setText(t("Unavailable. Try refreshing.", "暂不可用，请尝试刷新。"));
                }
                updateActions();
            }
        };
        collector = worker;
        updateActions();
        worker.execute();
    }

    private void render() {
        if (snapshot == null) return;
        var selected = (DiagnosticReport.Format) format.getSelectedItem();
        if (selected == null) selected = DiagnosticReport.Format.MARKDOWN;
        preview.setText(DiagnosticReport.render(snapshot, selected));
        preview.setCaretPosition(0);
    }

    private void copy() {
        if (snapshot == null || collector != null || writer != null) return;
        try {
            // Exactly what the user reviewed; never a broader raw system dump.
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new StringSelection(preview.getText()), null);
            status.setText(t("Preview copied.", "已复制预览。"));
        } catch (RuntimeException failure) {
            status.setText(t("Clipboard unavailable. Try again.", "剪贴板不可用，请重试。"));
        }
    }

    private void save() {
        if (snapshot == null || collector != null || writer != null) return;
        var selected = (DiagnosticReport.Format) format.getSelectedItem();
        if (selected == null) return;
        String suffix = selected.extension();
        // Display the chooser only after the user selected Save.
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(t("Save diagnostic report locally", "保存诊断报告到本地"));
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(selected.toString(), suffix.substring(1)));
        chooser.setSelectedFile(new File("MooInfo-diagnostic-report" + suffix));
        if (chooser.showSaveDialog(dialog) != JFileChooser.APPROVE_OPTION || closed) return;
        Path destination = chooser.getSelectedFile().toPath();
        String filename = destination.getFileName().toString();
        if (!filename.toLowerCase(Locale.ROOT).endsWith(suffix)) {
            destination = destination.resolveSibling(filename + suffix);
        }
        final Path path = destination;
        final String content = preview.getText();
        status.setText(t("Saving locally…", "正在保存到本地…"));
        SwingWorker<Void, Void> worker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                DiagnosticReport.saveNew(path, content);
                return null;
            }

            @Override
            protected void done() {
                if (writer != this) return;
                writer = null;
                if (closed) return;
                try {
                    get();
                    status.setText(t("Report saved locally.", "报告已保存到本地。"));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    status.setText(t("Save interrupted.", "保存已中断。"));
                } catch (ExecutionException failure) {
                    status.setText(failure.getCause() instanceof FileAlreadyExistsException
                            ? t("File exists — choose a different name.", "文件已存在，请选择不同名称。")
                            : t("Save failed. Choose another location.", "保存失败，请选择其他位置。"));
                } catch (CancellationException ignored) {
                    status.setText(t("Save canceled.", "已取消保存。"));
                }
                updateActions();
            }
        };
        writer = worker;
        updateActions();
        worker.execute();
    }

    private void updateActions() {
        boolean idle = collector == null && writer == null;
        refresh.setEnabled(idle);
        format.setEnabled(idle && snapshot != null);
        copy.setEnabled(idle && snapshot != null);
        save.setEnabled(idle && snapshot != null);
    }
}
