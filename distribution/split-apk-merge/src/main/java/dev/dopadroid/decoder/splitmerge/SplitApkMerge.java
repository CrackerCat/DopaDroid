package dev.dopadroid.decoder.splitmerge;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Merges Android App Bundle / split APK inputs into one ordinary APK.
 * <p>
 * Supported inputs:
 * <ul>
 *   <li>a directory containing {@code base.apk} and {@code split_*.apk}</li>
 *   <li>{@code .apks} / {@code .xapk} / {@code .apkm} containers</li>
 *   <li>an explicit list of {@code .apk} files</li>
 * </ul>
 * A single non-split {@code .apk} should not go through this module.
 * <p>
 * The produced APK is unsigned; original signatures are discarded.
 */
public final class SplitApkMerge {

    private static final Logger LOG = Logger.getLogger("SplitApkMerge");

    private SplitApkMerge() {
    }

    /**
     * Merge from a directory or a container file ({@code .apks}/{@code .xapk}/{@code .apkm}).
     */
    public static void merge(File input, File outputApk) throws IOException {
        if (input == null) {
            throw new SplitApkMergeException("input is null");
        }
        if (outputApk == null) {
            throw new SplitApkMergeException("output is null");
        }
        File work = Files.createTempDirectory("split-apk-merge-").toFile();
        try {
            List<File> apkFiles = ApkInputCollector.collect(input, work);
            mergeApks(apkFiles, outputApk);
        } finally {
            deleteRecursively(work);
        }
    }

    /**
     * Lists the {@code .apk} files that {@link #merge(File, File)} would merge for this input.
     * <ul>
     *   <li>directory: {@code .apk} files directly inside it; if there are none, the
     *       {@code .apk} files directly inside its {@code splits/} subdirectory</li>
     *   <li>{@code .apks} / {@code .xapk} / {@code .apkm}: the {@code .apk} entries, extracted
     *       into {@code extractDir}</li>
     *   <li>a single {@code .apk} file: that file</li>
     * </ul>
     *
     * @param extractDir directory that receives APKs extracted from a container
     */
    public static List<File> listApks(File input, File extractDir) throws IOException {
        return ApkInputCollector.collect(input, extractDir);
    }

    /**
     * Merge an explicit list of split / base APK files.
     */
    public static void merge(List<File> apkFiles, File outputApk) throws IOException {
        if (apkFiles == null || apkFiles.isEmpty()) {
            throw new SplitApkMergeException("No APK files to merge");
        }
        mergeApks(apkFiles, outputApk);
    }

    public static void merge(File[] apkFiles, File outputApk) throws IOException {
        if (apkFiles == null || apkFiles.length == 0) {
            throw new SplitApkMergeException("No APK files to merge");
        }
        List<File> list = new ArrayList<File>();
        for (File f : apkFiles) {
            list.add(f);
        }
        merge(list, outputApk);
    }

    private static void mergeApks(List<File> apkFiles, File outputApk) throws IOException {
        List<SplitApkSource> modules = new ArrayList<SplitApkSource>();
        for (File apk : apkFiles) {
            modules.add(SplitApkSource.load(apk));
        }
        if (modules.isEmpty()) {
            throw new SplitApkMergeException("No APK files found");
        }

        validateSamePackage(modules);

        SplitApkSource base = BaseModuleSelector.select(modules);
        LOG.info("Base module: " + base.getFile().getName());

        MergedApkBuilder builder = new MergedApkBuilder(base);
        for (SplitApkSource module : modules) {
            if (module == base) {
                continue;
            }
            LOG.info("Merging: " + module.getFile().getName());
            builder.merge(module);
        }
        builder.finalizeManifestAndTable();
        builder.write(outputApk);
        LOG.info("Merged APK written: " + outputApk.getAbsolutePath());
    }

    private static void validateSamePackage(List<SplitApkSource> modules) throws SplitApkMergeException {
        String expected = null;
        for (SplitApkSource module : modules) {
            String pkg = module.getPackageName();
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            if (expected == null) {
                expected = pkg;
            } else if (!expected.equals(pkg)) {
                throw new SplitApkMergeException(
                        "Package name mismatch: " + expected + " vs " + pkg
                                + " (" + module.getFile().getName() + ")");
            }
        }
        if (expected == null) {
            throw new SplitApkMergeException("Could not read package name from any APK manifest");
        }
    }

    static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
