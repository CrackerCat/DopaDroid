package dev.dopadroid.decoder.splitmerge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Collects {@code .apk} files from a directory, an explicit list, or a
 * {@code .apks}/{@code .xapk}/{@code .apkm} container.
 */
final class ApkInputCollector {

    private ApkInputCollector() {
    }

    static List<File> collect(File input, File extractDir) throws IOException {
        if (input == null || !input.exists()) {
            throw new SplitApkMergeException("Input does not exist: " + input);
        }
        if (input.isDirectory()) {
            return listDirectoryApks(input);
        }
        String name = input.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".apk")) {
            return Collections.singletonList(input);
        }
        if (name.endsWith(".apks") || name.endsWith(".xapk") || name.endsWith(".apkm")
                || name.endsWith(".zip")) {
            return extractApksFromContainer(input, extractDir);
        }
        throw new SplitApkMergeException(
                "Unsupported input (expect directory, .apk, .apks, .xapk, .apkm): " + input);
    }

    /**
     * APKs directly inside {@code dir}. If there are none and {@code dir} has a
     * {@code splits/} subdirectory (layout of an extracted bundletool {@code .apks}),
     * the APKs directly inside {@code splits/} are used instead. Never recursive otherwise.
     */
    static List<File> listDirectoryApks(File dir) throws SplitApkMergeException {
        List<File> top = new ArrayList<File>();
        collectApks(dir, false, top);
        if (top.isEmpty()) {
            File splits = new File(dir, "splits");
            if (splits.isDirectory()) {
                return listApks(splits, false);
            }
        }
        return listApks(dir, false);
    }

    static List<File> listApks(File dir, boolean recursive) throws SplitApkMergeException {
        List<File> out = new ArrayList<File>();
        collectApks(dir, recursive, out);
        if (out.isEmpty()) {
            throw new SplitApkMergeException("No *.apk files in directory: " + dir);
        }
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return out;
    }

    private static void collectApks(File dir, boolean recursive, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (recursive) {
                    collectApks(child, true, out);
                }
            } else if (child.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                out.add(child);
            }
        }
    }

    private static List<File> extractApksFromContainer(File container, File extractDir)
            throws IOException {
        if (!extractDir.exists() && !extractDir.mkdirs()) {
            throw new SplitApkMergeException("Cannot create extract dir: " + extractDir);
        }
        List<File> apks = new ArrayList<File>();
        ZipFile zip = new ZipFile(container);
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                String baseName = entryName;
                int slash = Math.max(entryName.lastIndexOf('/'), entryName.lastIndexOf('\\'));
                if (slash >= 0) {
                    baseName = entryName.substring(slash + 1);
                }
                if (!baseName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    continue;
                }
                File out = uniqueFile(extractDir, baseName);
                InputStream in = zip.getInputStream(entry);
                try {
                    FileOutputStream fos = new FileOutputStream(out);
                    try {
                        copy(in, fos);
                    } finally {
                        fos.close();
                    }
                } finally {
                    in.close();
                }
                apks.add(out);
            }
        } finally {
            zip.close();
        }
        if (apks.isEmpty()) {
            throw new SplitApkMergeException("No *.apk files found inside: " + container);
        }
        Collections.sort(apks, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return apks;
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) {
            return candidate;
        }
        int i = 1;
        String stem;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            stem = name.substring(0, dot);
            ext = name.substring(dot);
        } else {
            stem = name;
        }
        while (true) {
            candidate = new File(dir, stem + "_" + i + ext);
            if (!candidate.exists()) {
                return candidate;
            }
            i++;
        }
    }

    private static void copy(InputStream in, FileOutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
    }
}
