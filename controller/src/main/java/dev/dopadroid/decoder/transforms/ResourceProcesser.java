package dev.dopadroid.decoder.transforms;

import brut.androlib.meta.MetaInfo;
import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.apktool.Resources;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Transform;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import dev.dopadroid.decoder.util.FileUtils;
import dev.dopadroid.decoder.util.ManifestEditor;
import org.dom4j.DocumentException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
        Resources.decode(apk.getApkFile(),out);
        project(androidProject);
        discard(androidProject);
        meta(androidProject);
        fixRes(androidProject);

        fixDynamicSystemColors(androidProject);//TODO  add
        return true;
    }

    public ResourceProcesser(Apk apk, AndroidProject androidProject) {
        super(apk, androidProject);
    }

    private void meta(AndroidProject androidProject) {
        File manifest = androidProject.getAndroidManifest();
        AndroidProject.ManifestInfo manifestInfo = new AndroidProject.ManifestInfo();
        MetaInfo metaInfo = null;
        try {
            metaInfo = MetaInfo.load(new FileInputStream(androidProject.getYmlFile()));
        } catch (FileNotFoundException ex) {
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
        if(metaInfo!=null){
            manifestInfo.setVersionCode(metaInfo.versionInfo.versionCode);
            manifestInfo.setVersionName(metaInfo.versionInfo.versionName);
            manifestInfo.setMinSdkVersion(metaInfo.sdkInfo.get("minSdkVersion"));
            manifestInfo.setTargetSdkVersion(metaInfo.sdkInfo.get("targetSdkVersion"));
        }
        androidProject.addIntermediate(AndroidProject.INTERMEDIATE_MANIFESTINFO,manifestInfo);

        String extractNativeLibs = manifestEditor.getAextractNativeLibs();
        manifestInfo.setUseLegacyPackaging("true".equals(extractNativeLibs));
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
    }
    void fixRes(AndroidProject androidProject) {
        try {
            File fileRes = androidProject.getRes();
            func(fileRes,fileRes);
        }catch (Exception e){
            e.printStackTrace();
        }
    }
    private void func(File res, File file){
        File[] fs = file.listFiles();
        for(File f:fs){
            if(f.isDirectory())	//
                func(res,f);
            if(f.isFile()){
                if(f.getName().startsWith("$")){
                    File fixName = new File(f.getParent(),f.getName().replace("$",""));
                    funcRe(res,getFileNameNoEx(f.getName()),getFileNameNoEx(fixName.getName()));
                    f.renameTo(fixName);
                }
            }
        }
    }
    public static String getFileNameNoEx(String filename) {
        if ((filename != null) && (filename.length() > 0)) {
            int dot = filename.lastIndexOf('.');
            if ((dot >-1) && (dot < (filename.length()))) {
                return filename.substring(0, dot);
            }
        }
        return filename;
    }
    private static void funcRe(File file, String oStr, String nStr){
        File[] fs = file.listFiles();
        for(File f:fs){
            if(f.isDirectory())	//
                funcRe(f,oStr,nStr);
            if(f.isFile()){
                try {
                    if(f.getName().endsWith(".xml")){
                        FileUtils.autoReplaceStr(f,oStr,nStr);
                    }
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }



    //TODO  fix color ～～～
    private static final Pattern PALETTE_NAME = Pattern.compile(
            "^m3_ref_palette_dynamic_(neutral_variant|neutral|primary|secondary|tertiary)(\\d+)$");
    private static final Pattern COLOR_TAG = Pattern.compile(
            "(<color\\s+name=\")(m3_ref_palette_dynamic_[^\"]+)(\">)(@\\*?android:color/)([^<\\s]+)(</color>)");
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
