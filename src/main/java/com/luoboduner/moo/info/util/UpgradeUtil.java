package com.luoboduner.moo.info.util;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.CharsetUtil;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.luoboduner.moo.info.update.InfoUpdateTrust;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.bean.VersionSummary;
import com.luoboduner.moo.info.ui.UiConsts;
import com.luoboduner.moo.info.ui.dialog.UpdateInfoDialog;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Upgrade tool class
 *
 * @author <a href="https://github.com/rememberber">RememBerBer</a>
 * @since 2021/11/08.
 */
@Slf4j
public class UpgradeUtil {
    private static final int CHECK_TIMEOUT_MS = 10_000;
    private static final AtomicBoolean MANUAL_CHECKING = new AtomicBoolean(false);

    private static int parseVersionIndex(Map<String, String> versionIndexMap, String version) {
        String index = versionIndexMap.get(version);
        if (StringUtils.isBlank(index)) {
            throw new IllegalStateException("Missing version index: " + version);
        }
        return Integer.parseInt(index);
    }

    static List<VersionSummary.Version> versionChangesAfter(VersionSummary versionSummary, String currentVersion) {
        Map<String, String> versionIndexMap = JSON.parseObject(versionSummary.getVersionIndex(), Map.class);
        int currentVersionIndex = parseVersionIndex(versionIndexMap, currentVersion);
        int latestVersionIndex = parseVersionIndex(versionIndexMap, versionSummary.getCurrentVersion());
        if (latestVersionIndex <= currentVersionIndex) {
            return List.of();
        }

        List<VersionSummary.Version> versionDetailList = versionSummary.getVersionDetailList();
        if (versionDetailList == null) {
            throw new IllegalStateException("Missing version detail list");
        }
        List<VersionSummary.Version> changes = new ArrayList<>();
        for (VersionSummary.Version version : versionDetailList) {
            int versionIndex = parseVersionIndex(versionIndexMap, version.getVersion());
            if (versionIndex > currentVersionIndex && versionIndex <= latestVersionIndex) {
                changes.add(version);
            }
        }
        if (changes.size() != latestVersionIndex - currentVersionIndex) {
            throw new IllegalStateException("Incomplete version notes: "
                    + currentVersion + " -> " + versionSummary.getCurrentVersion());
        }
        changes.sort(Comparator.comparingInt(version -> parseVersionIndex(versionIndexMap, version.getVersion())));
        return changes;
    }

    /**
     * Check for updates. Network I/O runs off the EDT; dialogs are shown on the EDT.
     *
     * @param initCheck true for automatic startup checks (silent when already latest);
     *                  false for manual checks (always show a result)
     */
    public static void checkUpdate(boolean initCheck) {
        if (!MANUAL_CHECKING.compareAndSet(false, true)) {
            return;
        }
        ThreadUtil.execute(() -> {
            try {
                doCheckUpdate(initCheck);
            } catch (Exception e) {
                log.error("Check for update failed", e);
                if (!initCheck) {
                    showMessage("Check for timeouts, follow GitHub Release!", "Network error");
                }
            } finally {
                MANUAL_CHECKING.set(false);
            }
        });
    }

    private static void doCheckUpdate(boolean initCheck) throws Exception {
        String currentVersion = UiConsts.APP_VERSION;

        // Discover published stable releases, not the version in a mutable development branch.
        JSONObject release = JSON.parseObject(readMetadata(
                URI.create("https://api.github.com/repos/rememberber/MooInfo/releases/latest"), 1024 * 1024));
        String newVersion = publishedStableVersion(release);
        if (InfoUpdateTrust.compare(newVersion, currentVersion) <= 0) {
            if (!initCheck) showMessage("It's the latest version!", "Congratulations");
            return;
        }
        String notes = "<h2>" + escapeHtml(newVersion) + "</h2><p>A new stable MooInfo release is available.</p>";
        try {
            VersionSummary summary = JSON.parseObject(readMetadata(URI.create(UiConsts.CHECK_VERSION_URL), 1024 * 1024), VersionSummary.class);
            // Branch notes are cosmetic only; never authorize an archive or a newer unpublished version.
            if (newVersion.equals(summary.getCurrentVersion())) {
                var changes = versionChangesAfter(summary, currentVersion);
                if (!changes.isEmpty()) notes = buildVersionChangesHtml(changes, null);
            }
        } catch (Exception e) { log.debug("Release notes unavailable; using stable release identity"); }
        final String html = notes;
        if (initCheck && App.config.isAutoDownloadUpdate()) {
            UpdateDownloadManager.getInstance().startSilentDownload(newVersion, html);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            UpdateInfoDialog dialog = new UpdateInfoDialog();
            dialog.setHtmlText("<h1>New version available</h1>" + html);
            dialog.setNewVersion(newVersion);
            dialog.pack();
            dialog.setVisible(true);
        });
    }

    static String publishedStableVersion(JSONObject release) throws IOException {
        if (release == null || !Boolean.FALSE.equals(release.getBoolean("draft"))
                || !Boolean.FALSE.equals(release.getBoolean("prerelease"))) throw new IOException("Not a stable public release");
        String tag = release.getString("tag_name");
        if (tag == null || !tag.startsWith("v")) throw new IOException("Missing official version tag");
        return InfoUpdateTrust.version(tag);
    }

    private static String readMetadata(URI uri, int limit) throws Exception {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(CHECK_TIMEOUT_MS))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var response = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(CHECK_TIMEOUT_MS))
                .header("User-Agent", "MooInfo-Updater").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (var stream = response.body()) {
            if (response.statusCode() != 200) throw new IOException("Update metadata unavailable: " + response.statusCode());
            // Also bound body reading time: InputStream handlers finish before the entire body has arrived.
            var timeout = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "mooinfo-metadata-timeout"); t.setDaemon(true); return t;
            });
            try {
                timeout.schedule(() -> { try { stream.close(); } catch (IOException ignored) {} }, CHECK_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                byte[] bytes = stream.readNBytes(limit + 1);
                if (bytes.length > limit) throw new IOException("Update metadata exceeds size limit");
                return new String(bytes, StandardCharsets.UTF_8);
            } finally { timeout.shutdownNow(); }
        }
    }

    private static String escapeHtml(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"","&quot;").replace("'","&#39;");
    }

    private static void showMessage(String message, String title) {
        SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(App.mainFrame, message, title, JOptionPane.INFORMATION_MESSAGE));
    }

    static String buildVersionChangesHtml(List<VersionSummary.Version> versionChanges, String title) {
        StringBuilder versionLogBuilder = new StringBuilder();
        if (StringUtils.isNotBlank(title)) {
            versionLogBuilder.append("<h1>").append(escapeHtml(title)).append("</h1>");
        }
        for (VersionSummary.Version version : versionChanges) {
            versionLogBuilder.append("<h2>").append(escapeHtml(version.getVersion())).append("</h2>");
            versionLogBuilder.append("<b>").append(escapeHtml(version.getTitle())).append("</b><br/>");
            versionLogBuilder.append("<p>").append(escapeHtml(version.getLog()).replaceAll("\\n", "</p><p>")).append("</p>");
        }
        return versionLogBuilder.toString();
    }

    /**
     * Smooth upgrade for local data/config migrations between installed versions.
     */
    public static void smoothUpgrade() {
        String currentVersion = UiConsts.APP_VERSION;
        String beforeVersion = App.config.getBeforeVersion();

        if (compareVersion(currentVersion, beforeVersion) <= 0) {
            return;
        }

        log.info("Smooth upgrade begins");

        String versionSummaryJsonContent = FileUtil.readString(
                UiConsts.class.getResource("/version_summary.json"), CharsetUtil.UTF_8);
        versionSummaryJsonContent = versionSummaryJsonContent.replace("\n", "");
        VersionSummary versionSummary = JSON.parseObject(versionSummaryJsonContent, VersionSummary.class);
        Map<String, String> versionIndexMap = JSON.parseObject(versionSummary.getVersionIndex(), Map.class);
        Integer currentVersionIndex = parseVersionIndexOrNull(versionIndexMap, currentVersion);
        Integer beforeVersionIndex = parseVersionIndexOrNull(versionIndexMap, beforeVersion);
        if (currentVersionIndex == null || beforeVersionIndex == null) {
            log.error("Smooth upgrade aborted: missing version index. before={}, current={}",
                    beforeVersion, currentVersion);
            App.config.setBeforeVersion(currentVersion);
            App.config.save();
            return;
        }
        log.info("Older version {}", beforeVersion);
        log.info("Current version {}", currentVersion);
        beforeVersionIndex++;
        for (int i = beforeVersionIndex; i <= currentVersionIndex; i++) {
            log.info("Update the version index {} begin", i);
            upgrade(i);
            log.info("Update the version index {} finished", i);
        }

        App.config.setBeforeVersion(currentVersion);
        App.config.save();
        log.info("Smooth upgrade ends");
    }

    /**
     * Compare semantic-like versions (e.g. 1.1.9 vs 1.1.10).
     *
     * @return negative if a &lt; b, zero if equal, positive if a &gt; b
     */
    static int compareVersion(String a, String b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return -1;
        }
        if (b == null) {
            return 1;
        }
        String[] aParts = a.split("\\.");
        String[] bParts = b.split("\\.");
        int len = Math.max(aParts.length, bParts.length);
        for (int i = 0; i < len; i++) {
            int aNum = i < aParts.length ? parseVersionPart(aParts[i]) : 0;
            int bNum = i < bParts.length ? parseVersionPart(bParts[i]) : 0;
            if (aNum != bNum) {
                return Integer.compare(aNum, bNum);
            }
        }
        return 0;
    }

    private static int parseVersionPart(String part) {
        if (StringUtils.isEmpty(part)) {
            return 0;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else {
                break;
            }
        }
        if (digits.length() == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Integer parseVersionIndexOrNull(Map<String, String> versionIndexMap, String version) {
        if (versionIndexMap == null || StringUtils.isEmpty(version)) {
            return null;
        }
        String index = versionIndexMap.get(version);
        if (StringUtils.isEmpty(index)) {
            return null;
        }
        try {
            return Integer.parseInt(index);
        } catch (NumberFormatException e) {
            log.error("Invalid version index for {}: {}", version, index);
            return null;
        }
    }

    private static void upgrade(int versionIndex) {
        log.info("Start with the upgrade script, version index:{}", versionIndex);
        switch (versionIndex) {
            case 21:
                break;
            default:
        }
        log.info("The upgrade script ends, the version index:{}", versionIndex);
    }
}
