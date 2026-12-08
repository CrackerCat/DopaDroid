package dev.dopadroid.decoder.transforms;

import brut.androlib.meta.ApkInfo;
import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.apktool.Resources;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Transform;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import dev.dopadroid.decoder.util.FileUtils;
import dev.dopadroid.decoder.util.ManifestEditor;
import org.dom4j.DocumentException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ResourceProcesser extends Transform {
    @Override
    public boolean transform(TransformInvocation transformInvocation) {
        transformInvocation.callBack("Deocoding the apk file...");
        File out = androidProject.getMain();
        if(out.exists()){
            FileUtils.deleteDir(out);
        }
        out.mkdirs();
        Resources.decode(apk.getApkFile(), out, frameworkPath);
        project(androidProject);
        discard(androidProject);
        meta(androidProject);
        fixRes(androidProject);

        fixDynamicSystemColors(androidProject);//TODO  add
        return true;
    }

    private final String frameworkPath;

    public ResourceProcesser(Apk apk, AndroidProject androidProject) {
        this(apk, androidProject, null);
    }

    public ResourceProcesser(Apk apk, AndroidProject androidProject, String frameworkPath) {
        super(apk, androidProject);
        this.frameworkPath = frameworkPath;
    }

    private void meta(AndroidProject androidProject) {
        File manifest = androidProject.getAndroidManifest();
        AndroidProject.ManifestInfo manifestInfo = new AndroidProject.ManifestInfo();
        ApkInfo apkInfo = null;
        try {
            // apktool 3.x writes apktool.yml via ApkInfo; load from the decode out dir.
            apkInfo = ApkInfo.load(androidProject.getMain());
        } catch (Exception ex) {
            ex.printStackTrace();
        }

        ManifestEditor manifestEditor = null;
        try {
            manifestEditor = new ManifestEditor(manifest);
            String packageName = manifestEditor.getPackagenName();
            manifestInfo.setPakcageName(packageName);
            String applicationName = manifestEditor.getApplicationName();
            manifestInfo.setApplicationName(applicationName);
        } catch (DocumentException e) {
            e.printStackTrace();
        }
        String minSdkVersion = null;
        String targetSdkVersion = null;
        if(apkInfo!=null){
            // VersionInfo.versionCode is int in 3.x; ManifestInfo still stores String.
            if (apkInfo.getVersionInfo() != null) {
                manifestInfo.setVersionCode(String.valueOf(apkInfo.getVersionInfo().getVersionCode()));
                manifestInfo.setVersionName(apkInfo.getVersionInfo().getVersionName());
            }
            if (apkInfo.getSdkInfo() != null) {
                minSdkVersion = apkInfo.getSdkInfo().getMinSdkVersion();
                targetSdkVersion = apkInfo.getSdkInfo().getTargetSdkVersion();
            }
        }
        // apktool.yml may omit sdkInfo; fall back to <uses-sdk> in the manifest.
        if (manifestEditor != null) {
            if (minSdkVersion == null || minSdkVersion.isEmpty()) {
                minSdkVersion = manifestEditor.getMinSdkVersion();
            }
            if (targetSdkVersion == null || targetSdkVersion.isEmpty()) {
                targetSdkVersion = manifestEditor.getTargetSdkVersion();
            }
        }
        if (minSdkVersion != null && !minSdkVersion.isEmpty()) {
            manifestInfo.setMinSdkVersion(minSdkVersion);
        }
        if (targetSdkVersion != null && !targetSdkVersion.isEmpty()) {
            manifestInfo.setTargetSdkVersion(targetSdkVersion);
        }
        if (manifestEditor != null) {
            String compileSdkVersion = manifestEditor.getCompileSdkVersion();
            if (compileSdkVersion == null || compileSdkVersion.isEmpty()) {
                compileSdkVersion = manifestEditor.getPlatformBuildVersionCode();
            }
            if (compileSdkVersion != null && !compileSdkVersion.isEmpty()) {
                manifestInfo.setCompileSdkVersion(compileSdkVersion);
            }
        }
        if (apkInfo != null && apkInfo.getDoNotCompress() != null) {
            List<String> doNotCompress = new ArrayList<>();
            for (Object item : apkInfo.getDoNotCompress()) {
                if (item == null) {
                    continue;
                }
                String value = String.valueOf(item);
                if (!value.isEmpty()) {
                    doNotCompress.add(value);
                }
            }
            manifestInfo.setDoNotCompress(doNotCompress);
        }
        androidProject.addIntermediate(AndroidProject.INTERMEDIATE_MANIFESTINFO,manifestInfo);

        // Parse failure should not abort the rest of decode; skip leftover fields.
        if (manifestEditor != null) {
            String extractNativeLibs = manifestEditor.getAextractNativeLibs();
            manifestInfo.setUseLegacyPackaging("true".equals(extractNativeLibs));
        }
    }

    private void discard(AndroidProject androidProject) {
        File resources = androidProject.getMain();
        List<File> fs = Arrays.asList(resources.listFiles());
        List<String> dexnames = new ArrayList<>();
        for (File f:fs){
            String fn = f.getName();
            if(fn.startsWith("classes")&&fn.endsWith(".dex")) {
                dexnames.add(fn);
                f.delete();
            }
        }
        androidProject.addIntermediate(AndroidProject.INTERMEDIATE_DEX_NAMES,dexnames);
    }

    private void project(AndroidProject androidProject) {//TODO Rename
        File resources = androidProject.getMain();
        if(!resources.exists()){
            return;
        }
        File libResources = new File(resources,"lib");
        if(libResources.exists()){
            libResources.renameTo(androidProject.getjniLibs());
        }

        File unknownResources = new File(resources,"unknown");
        if(unknownResources.exists()){
            unknownResources.renameTo(androidProject.getResources());
        }

        File originalResources = new File(resources,"original");
        if(originalResources.exists()){
            File assets = androidProject.getAssets();
            if(!assets.exists()){
                assets.mkdirs();
            }
            originalResources.renameTo(new File(assets,"original"));
        }
        // apktool 3.x puts AGP-injected META-INF build metadata into unknown/
        // (renamed above to resources). AGP writes the same APK paths again.
        relocateAgpPackagingConflicts(androidProject);
    }

    /**
     * Move AGP self-injected packaging metadata out of src/main/resources into
     * src/main/assets/original/, keeping the same relative path so the files are
     * preserved but no longer collide with AGP's package-time META-INF writes.
     * Does not touch META-INF/services (SPI entries must keep their APK path).
     */
    private void relocateAgpPackagingConflicts(AndroidProject androidProject) {
        File resourcesDir = androidProject.getResources();
        if (resourcesDir == null || !resourcesDir.exists()) {
            return;
        }
        File assetsOriginal = new File(androidProject.getAssets(), "original");
        // Entire META-INF/com/android/build/gradle/ (app-metadata.properties,
        // and aar-metadata.properties if present).
        File agpGradleMeta = new File(resourcesDir,
                "META-INF" + File.separator + "com" + File.separator
                        + "android" + File.separator + "build" + File.separator + "gradle");
        if (agpGradleMeta.exists()) {
            movePreservingRelativePath(agpGradleMeta, resourcesDir, assetsOriginal);
        }
        File vcsInfo = new File(resourcesDir,
                "META-INF" + File.separator + "version-control-info.textproto");
        if (vcsInfo.isFile()) {
            movePreservingRelativePath(vcsInfo, resourcesDir, assetsOriginal);
        }
        pruneEmptyDirsUpTo(agpGradleMeta, resourcesDir);
        pruneEmptyDirsUpTo(new File(resourcesDir, "META-INF"), resourcesDir);
    }

    private static void movePreservingRelativePath(File source, File fromRoot, File toRoot) {
        Path relative = fromRoot.toPath().toAbsolutePath()
                .relativize(source.toPath().toAbsolutePath());
        File dest = toRoot.toPath().resolve(relative).toFile();
        File destParent = dest.getParentFile();
        if (destParent != null && !destParent.exists()) {
            destParent.mkdirs();
        }
        if (source.isDirectory()) {
            moveDirectoryMerge(source, dest);
            return;
        }
        if (dest.exists() && !dest.delete()) {
            System.err.println("Failed to replace existing file: " + dest.getAbsolutePath());
            return;
        }
        if (!source.renameTo(dest)) {
            try {
                Files.move(source.toPath(), dest.toPath());
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private static void moveDirectoryMerge(File sourceDir, File destDir) {
        if (!destDir.exists()) {
            if (sourceDir.renameTo(destDir)) {
                return;
            }
            if (!destDir.mkdirs()) {
                System.err.println("Failed to create dest dir: " + destDir.getAbsolutePath());
                return;
            }
        }
        File[] children = sourceDir.listFiles();
        if (children != null) {
            for (File child : children) {
                File target = new File(destDir, child.getName());
                if (child.isDirectory()) {
                    moveDirectoryMerge(child, target);
                } else {
                    if (target.exists() && !target.delete()) {
                        System.err.println("Failed to replace: " + target.getAbsolutePath());
                        continue;
                    }
                    if (!child.renameTo(target)) {
                        try {
                            Files.move(child.toPath(), target.toPath());
                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                    }
                }
            }
        }
        String[] leftover = sourceDir.list();
        if (leftover == null || leftover.length == 0) {
            sourceDir.delete();
        }
    }

    private static void pruneEmptyDirsUpTo(File start, File stopRoot) {
        if (start == null || stopRoot == null) {
            return;
        }
        Path stop = stopRoot.toPath().toAbsolutePath().normalize();
        File current = start.exists() ? start : start.getParentFile();
        while (current != null) {
            Path cur = current.toPath().toAbsolutePath().normalize();
            if (cur.equals(stop) || !cur.startsWith(stop)) {
                break;
            }
            String[] names = current.list();
            if (names != null && names.length > 0) {
                break;
            }
            if (!current.delete()) {
                break;
            }
            current = current.getParentFile();
        }
    }
    // Only leftover "$" in filenames. Do not rewrite APKTOOL_DUMMY_ / APKTOOL_RENAMED_.
    void fixRes(AndroidProject androidProject) {
        File res = androidProject.getRes();
        if (res == null || !res.exists()) {
            return;
        }
        try {
            List<File> files = new ArrayList<>();
            collectResFiles(res, files);
            files.sort((a, b) -> Integer.compare(b.getName().length(), a.getName().length()));
            for (File file : files) {
                String name = file.getName();
                if (!name.contains("$")
                        || name.startsWith("APKTOOL_DUMMY_")
                        || name.startsWith("APKTOOL_RENAMED_")) {
                    continue;
                }
                String newName = sanitizeDollarFileName(name);
                if (newName.equals(name)) {
                    continue;
                }
                File dest = uniqueResFile(file.getParentFile(), newName);
                String oldResName = resourceNameFromFileName(name);
                String newResName = resourceNameFromFileName(dest.getName());
                if (!oldResName.equals(newResName)) {
                    replaceResourceName(res, oldResName, newResName);
                }
                if (!file.renameTo(dest)) {
                    System.err.println("fixRes: failed to rename " + file + " -> " + dest);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void collectResFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectResFiles(child, out);
            } else if (child.isFile()) {
                out.add(child);
            }
        }
    }

    private static String fileNameSuffix(String fileName) {
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        String[] ninePatch = {".9.jpeg", ".9.jpg", ".9.webp", ".9.png"};
        for (String suffix : ninePatch) {
            if (lower.endsWith(suffix)) {
                return fileName.substring(fileName.length() - suffix.length());
            }
        }
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            return fileName.substring(dot);
        }
        return "";
    }

    private static String resourceNameFromFileName(String fileName) {
        String suffix = fileNameSuffix(fileName);
        return fileName.substring(0, fileName.length() - suffix.length());
    }

    private static String sanitizeDollarFileName(String fileName) {
        String suffix = fileNameSuffix(fileName);
        String base = fileName.substring(0, fileName.length() - suffix.length()).replace("$", "");
        if (base.isEmpty()) {
            base = "res";
        }
        if (Character.isDigit(base.charAt(0))) {
            base = "_" + base;
        }
        return base + suffix;
    }

    private static File uniqueResFile(File dir, String fileName) {
        File dest = new File(dir, fileName);
        if (!dest.exists()) {
            return dest;
        }
        String suffix = fileNameSuffix(fileName);
        String base = fileName.substring(0, fileName.length() - suffix.length());
        for (int i = 2; i < 1000; i++) {
            File candidate = new File(dir, base + "_" + i + suffix);
            if (!candidate.exists()) {
                return candidate;
            }
        }
        return dest;
    }

    private static void replaceResourceName(File resDir, String oldName, String newName) {
        List<File> files = new ArrayList<>();
        collectResFiles(resDir, files);
        Pattern ref = Pattern.compile(
                "([@?][+*]?(?:[\\w.]+:)?[\\w.]+/)" + Pattern.quote(oldName) + "(?![\\w.$])");
        Pattern attr = Pattern.compile(
                "(\\b(?:name|parent)\\s*=\\s*[\"'])" + Pattern.quote(oldName) + "([\"'])");
        String refReplacement = "$1" + Matcher.quoteReplacement(newName);
        String attrReplacement = "$1" + Matcher.quoteReplacement(newName) + "$2";
        for (File file : files) {
            if (!file.getName().endsWith(".xml")) {
                continue;
            }
            try {
                String original = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                String updated = ref.matcher(original).replaceAll(refReplacement);
                updated = attr.matcher(updated).replaceAll(attrReplacement);
                if (!updated.equals(original)) {
                    Files.write(file.toPath(), updated.getBytes(StandardCharsets.UTF_8));
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }



    //TODO  fix color ～～～
    private static final Pattern PALETTE_NAME = Pattern.compile(
            "^m3_ref_palette_dynamic_(neutral_variant|neutral|primary|secondary|tertiary)(\\d+)$");
    private static final Pattern SYS_DYNAMIC_NAME = Pattern.compile(
            "^m3_sys_color_dynamic_(?:(light|dark)_)?(.+)$");
    private static final Pattern COLOR_TAG = Pattern.compile(
            "(<color\\s+name=\")((?:m3_ref_palette_dynamic_|m3_sys_color_dynamic_)[^\"]+)(\">)(@\\*?android:color/)([^<\\s]+)(</color>)");
    private static final Pattern PALETTE_FILE = Pattern.compile(
            "m3_ref_palette_dynamic_(neutral_variant|neutral|primary|secondary|tertiary)\\d+\\.xml");
    private static final Pattern ITEM_COLOR = Pattern.compile(
            "(android:color=\")(@\\*?android:color/)([^\"]+)(\")");

    private void fixDynamicSystemColors(AndroidProject androidProject) {
        File res = androidProject.getRes();
        if (res == null || !res.exists()) {
            return;
        }
        File[] dirs = res.listFiles();
        if (dirs == null) {
            return;
        }
        for (File dir : dirs) {
            if (!dir.isDirectory()) {
                continue;
            }
            String dirName = dir.getName();
            if (!dirName.startsWith("values") && !dirName.startsWith("color")) {
                continue;
            }
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            for (File file : files) {
                if (file.isFile() && file.getName().endsWith(".xml")) {
                    rewriteDynamicSystemColors(file);
                    rewriteDynamicLStarColors(file);
                }
            }
        }
    }

    private void rewriteDynamicSystemColors(File file) {
        try {
            String original = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Matcher matcher = COLOR_TAG.matcher(original);
            StringBuffer sb = new StringBuffer();
            boolean changed = false;
            while (matcher.find()) {
                String name = matcher.group(2);
                String current = matcher.group(5);
                String mapped = mapSystemColor(name);
                if (mapped == null) {
                    mapped = mapSysDynamicColor(name);
                }
                if (mapped != null && !current.startsWith("system_")) {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(
                            matcher.group(1) + name + matcher.group(3) + mapped + matcher.group(6)));
                    changed = true;
                } else {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(sb);
            if (changed) {
                Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void rewriteDynamicLStarColors(File file) {
        String mapped = mapLStarBaseColor(file.getName());
        if (mapped == null) {
            return;
        }
        try {
            String original = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Matcher matcher = ITEM_COLOR.matcher(original);
            StringBuffer sb = new StringBuffer();
            boolean changed = false;
            while (matcher.find()) {
                if (!matcher.group(3).startsWith("system_")) {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(
                            matcher.group(1) + mapped + matcher.group(4)));
                    changed = true;
                } else {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(sb);
            if (changed) {
                Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static String mapLStarBaseColor(String fileName) {
        Matcher matcher = PALETTE_FILE.matcher(fileName);
        if (!matcher.matches()) {
            return null;
        }
        switch (matcher.group(1)) {
            case "neutral":
                return "@android:color/system_neutral1_600";
            case "neutral_variant":
                return "@android:color/system_neutral2_600";
            case "primary":
                return "@android:color/system_accent1_600";
            case "secondary":
                return "@android:color/system_accent2_600";
            case "tertiary":
                return "@android:color/system_accent3_600";
            default:
                return null;
        }
    }

    /**
     * Map Material {@code m3_sys_color_dynamic_*} names to public
     * {@code @android:color/system_*} roles (API 34+ naming), used when a wrong
     * framework decoded them to private names such as {@code car_*}.
     *
     * <p>Rules match Material Components values-v34 tokens:
     * light/dark roles become {@code system_<role>_<theme>}; inverse roles flip
     * the theme; theme-less fixed roles become {@code system_<role>}.
     */
    private static String mapSysDynamicColor(String colorName) {
        Matcher matcher = SYS_DYNAMIC_NAME.matcher(colorName);
        if (!matcher.matches()) {
            return null;
        }
        String theme = matcher.group(1);
        String role = matcher.group(2);
        if (theme != null && role.startsWith("inverse_")) {
            String base = role.substring("inverse_".length());
            String flipped = "light".equals(theme) ? "dark" : "light";
            return "@android:color/system_" + base + "_" + flipped;
        }
        if (theme != null) {
            return "@android:color/system_" + role + "_" + theme;
        }
        return "@android:color/system_" + role;
    }

    private static String mapSystemColor(String paletteName) {
        Matcher matcher = PALETTE_NAME.matcher(paletteName);
        if (!matcher.matches()) {
            return null;
        }
        Integer tone = mapTone(Integer.parseInt(matcher.group(2)));
        if (tone == null) {
            return null;
        }
        String prefix;
        switch (matcher.group(1)) {
            case "neutral":
                prefix = "system_neutral1_";
                break;
            case "neutral_variant":
                prefix = "system_neutral2_";
                break;
            case "primary":
                prefix = "system_accent1_";
                break;
            case "secondary":
                prefix = "system_accent2_";
                break;
            case "tertiary":
                prefix = "system_accent3_";
                break;
            default:
                return null;
        }
        return "@android:color/" + prefix + tone;
    }

    private static Integer mapTone(int tone) {
        switch (tone) {
            case 0: return 1000;
            case 10: return 900;
            case 20: return 800;
            case 30: return 700;
            case 40: return 600;
            case 50: return 500;
            case 60: return 400;
            case 70: return 300;
            case 80: return 200;
            case 90: return 100;
            case 95: return 50;
            case 99: return 10;
            case 100: return 0;
            default: return null;
        }
    }

}
