package dev.dopadroid.decoder.splitmerge;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * One loaded APK: entry bytes plus parsed manifest summary.
 */
final class SplitApkSource {

    private final File file;
    private final Map<String, byte[]> entries;
    private final ManifestInfo manifestInfo;

    private SplitApkSource(File file, Map<String, byte[]> entries, ManifestInfo manifestInfo) {
        this.file = file;
        this.entries = entries;
        this.manifestInfo = manifestInfo;
    }

    static SplitApkSource load(File apk) throws IOException {
        if (apk == null || !apk.isFile()) {
            throw new SplitApkMergeException("Not an APK file: " + apk);
        }
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        ZipFile zip = new ZipFile(apk);
        try {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = normalizePath(entry.getName());
                // Skip signatures; merged APK must be re-signed.
                if (isSignaturePath(name)) {
                    continue;
                }
                InputStream in = zip.getInputStream(entry);
                try {
                    entries.put(name, readAll(in));
                } finally {
                    in.close();
                }
            }
        } finally {
            zip.close();
        }
        byte[] manifestBytes = entries.get("AndroidManifest.xml");
        if (manifestBytes == null) {
            throw new SplitApkMergeException("Missing AndroidManifest.xml in " + apk.getName());
        }
        ManifestInfo info;
        try {
            info = ManifestInfo.parse(manifestBytes);
        } catch (RuntimeException e) {
            throw new SplitApkMergeException(
                    "Corrupt AndroidManifest.xml in " + apk.getName() + ": " + e.getMessage(), e);
        }
        return new SplitApkSource(apk, entries, info);
    }

    File getFile() {
        return file;
    }

    Map<String, byte[]> getEntries() {
        return Collections.unmodifiableMap(entries);
    }

    byte[] getEntry(String path) {
        return entries.get(path);
    }

    ManifestInfo getManifestInfo() {
        return manifestInfo;
    }

    String getPackageName() {
        return manifestInfo.getPackageName();
    }

    boolean hasResourcesTable() {
        byte[] arsc = entries.get("resources.arsc");
        return arsc != null && arsc.length > 0;
    }

    int getResourcesTableSize() {
        byte[] arsc = entries.get("resources.arsc");
        return arsc == null ? 0 : arsc.length;
    }

    boolean isBaseCandidate() {
        return !manifestInfo.isSplit() && manifestInfo.hasMainActivity();
    }

    private static boolean isSignaturePath(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("meta-inf/")) {
            return false;
        }
        return lower.endsWith(".sf")
                || lower.endsWith(".rsa")
                || lower.endsWith(".dsa")
                || lower.endsWith(".ec")
                || lower.endsWith(".mf")
                || lower.contains("sig-")
                || "meta-inf/androidx.jetified".equals(lower);
    }

    static String normalizePath(String name) {
        String n = name.replace('\\', '/');
        while (n.startsWith("./")) {
            n = n.substring(2);
        }
        if (n.startsWith("/")) {
            n = n.substring(1);
        }
        return n;
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
