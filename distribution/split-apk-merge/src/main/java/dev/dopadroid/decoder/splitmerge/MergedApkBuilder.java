package dev.dopadroid.decoder.splitmerge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds a merged APK: dex rename-append, path-union for res/assets/lib,
 * resources.arsc merge, manifest component merge + split sanitize.
 */
final class MergedApkBuilder {

    private final Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
    private final List<byte[]> splitManifests = new ArrayList<byte[]>();
    private byte[] baseManifest;
    private byte[] resourcesTable;
    private int nextDexIndex;

    MergedApkBuilder(SplitApkSource base) throws SplitApkMergeException {
        // Seed with base entries (signatures already stripped by loader).
        for (Map.Entry<String, byte[]> e : base.getEntries().entrySet()) {
            entries.put(e.getKey(), e.getValue());
        }
        baseManifest = base.getEntry("AndroidManifest.xml");
        resourcesTable = base.getEntry("resources.arsc");
        nextDexIndex = highestDexNumber(entries) + 1;
        if (nextDexIndex == 1) {
            // base has only classes.dex (index 0) -> next is classes2.dex
            nextDexIndex = 2;
        }
    }

    void merge(SplitApkSource module) throws SplitApkMergeException {
        byte[] manifest = module.getEntry("AndroidManifest.xml");
        if (manifest != null) {
            splitManifests.add(manifest);
        }

        // Merge resources.arsc
        byte[] incomingTable = module.getEntry("resources.arsc");
        if (incomingTable != null && incomingTable.length > 0) {
            try {
                resourcesTable = ResourceTableMerger.merge(resourcesTable, incomingTable);
            } catch (SplitApkMergeException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new SplitApkMergeException(
                        "resources.arsc merge failed for " + module.getFile().getName()
                                + ": " + e.getMessage(), e);
            }
        }

        // Dex: append renamed
        List<String> dexNames = listDexNames(module.getEntries());
        for (String dexName : dexNames) {
            byte[] dex = module.getEntry(dexName);
            if (dex == null) {
                continue;
            }
            String target = dexNameForIndex(nextDexIndex);
            // Avoid collision with existing
            while (entries.containsKey(target)) {
                nextDexIndex++;
                target = dexNameForIndex(nextDexIndex);
            }
            entries.put(target, dex);
            nextDexIndex++;
            if (nextDexIndex == 1) {
                nextDexIndex = 2;
            }
        }

        // Files: res/, assets/, lib/, and other non-reserved paths. Keep existing.
        for (Map.Entry<String, byte[]> e : module.getEntries().entrySet()) {
            String path = e.getKey();
            if ("AndroidManifest.xml".equals(path) || "resources.arsc".equals(path)) {
                continue;
            }
            if (isDexName(path)) {
                continue;
            }
            if (entries.containsKey(path)) {
                continue;
            }
            entries.put(path, e.getValue());
        }
    }

    void finalizeManifestAndTable() throws SplitApkMergeException {
        // Locate the splits declaration XML through the manifest's com.android.vending.splits
        // reference and the resource table, before sanitize removes that meta-data.
        // Only the exact resolved paths are deleted; the resource id stays in resources.arsc.
        java.util.Set<String> splitsFiles =
                ManifestMerger.findSplitsResourcePaths(baseManifest, splitManifests, resourcesTable);
        for (String path : splitsFiles) {
            entries.remove(path);
        }

        byte[] mergedManifest = ManifestMerger.mergeAndSanitize(baseManifest, splitManifests);
        entries.put("AndroidManifest.xml", mergedManifest);
        if (resourcesTable != null) {
            entries.put("resources.arsc", resourcesTable);
        } else {
            entries.remove("resources.arsc");
        }
    }

    void write(File outputApk) throws IOException {
        File parent = outputApk.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new SplitApkMergeException("Cannot create output directory: " + parent);
        }
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outputApk));
        try {
            // resources.arsc and native libs stored uncompressed when possible
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                String name = e.getKey();
                byte[] data = e.getValue();
                ZipEntry ze = new ZipEntry(name);
                if (shouldStore(name)) {
                    ze.setMethod(ZipEntry.STORED);
                    ze.setSize(data.length);
                    ze.setCompressedSize(data.length);
                    CRC32 crc = new CRC32();
                    crc.update(data);
                    ze.setCrc(crc.getValue());
                } else {
                    ze.setMethod(ZipEntry.DEFLATED);
                }
                zos.putNextEntry(ze);
                zos.write(data);
                zos.closeEntry();
            }
        } finally {
            zos.close();
        }
    }

    private static boolean shouldStore(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if ("resources.arsc".equals(lower)) {
            return true;
        }
        if (lower.startsWith("lib/") && lower.endsWith(".so")) {
            return true;
        }
        if (lower.endsWith(".mp3") || lower.endsWith(".png") || lower.endsWith(".jpg")
                || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".wav")
                || lower.endsWith(".ogg")) {
            return true;
        }
        return false;
    }

    private static int highestDexNumber(Map<String, byte[]> entries) {
        int max = -1;
        for (String name : entries.keySet()) {
            if (!isDexName(name)) {
                continue;
            }
            max = Math.max(max, dexNumber(name));
        }
        return max;
    }

    private static List<String> listDexNames(Map<String, byte[]> entries) {
        List<String> names = new ArrayList<String>();
        for (String name : entries.keySet()) {
            if (isDexName(name)) {
                names.add(name);
            }
        }
        // natural order: classes.dex, classes2.dex, ...
        java.util.Collections.sort(names, new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return Integer.compare(dexNumber(a), dexNumber(b));
            }
        });
        return names;
    }

    static boolean isDexName(String name) {
        return name.equals("classes.dex") || name.matches("classes\\d+\\.dex");
    }

    static int dexNumber(String name) {
        if ("classes.dex".equals(name)) {
            return 0;
        }
        // classesN.dex
        String mid = name.substring("classes".length(), name.length() - ".dex".length());
        try {
            return Integer.parseInt(mid);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String dexNameForIndex(int index) {
        if (index <= 0) {
            return "classes.dex";
        }
        if (index == 1) {
            // Android uses classes.dex then classes2.dex (no classes1.dex)
            return "classes.dex";
        }
        return "classes" + index + ".dex";
    }
}
