package dev.dopadroid.decoder.transforms;

import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Transform;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import dev.dopadroid.decoder.project.ProjectMerge;
import dev.dopadroid.decoder.util.FileUtils;
import dev.dopadroid.decoder.util.TextUtil;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class Project extends Transform {
    public Project(Apk apk, AndroidProject androidProject) {
        super(apk, androidProject);
    }
    @Override
    public boolean transform(TransformInvocation transformInvocation) {
        transformInvocation.callBack("Android studio project fomarting....");
        try {
            ProjectMerge.copyProject(androidProject.getProject());
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
        fixProject(androidProject);
        transformInvocation.callBack("You have faked a android studio project from apk!");
        transformInvocation.callBack("Generated project path:"+androidProject.getProject().getAbsolutePath()+".");
        return true;
    }

    private void fixProject(AndroidProject androidProject){

        AndroidProject.ManifestInfo manifestInfo = (AndroidProject.ManifestInfo) androidProject.getIntermediate(AndroidProject.INTERMEDIATE_MANIFESTINFO);
        File appBuild = androidProject.getAppBuild();
        //pkg
        try {
            FileUtils.autoReplaceStr(appBuild,"{pkg}",manifestInfo.getPakcageName());
        } catch (IOException e) {
            e.printStackTrace();
        }
        //ABI: list real jniLibs dirs only; default ARM filters when there is no JNI at all.
        File targetjniLibs = androidProject.getjniLibs();
        File jniLibsARMV7A = new File(targetjniLibs,"armeabi-v7a");
        File armeabi = new File(targetjniLibs,"armeabi");
        if(armeabi.exists()&&!jniLibsARMV7A.exists()){
            armeabi.renameTo(jniLibsARMV7A);
        }
        String[] abiOrder = new String[]{"armeabi-v7a", "arm64-v8a", "x86", "x86_64", "armeabi"};
        List<String> abis = new ArrayList<>();
        File[] jniDirs = targetjniLibs.isDirectory() ? targetjniLibs.listFiles() : null;
        if (jniDirs != null) {
            List<String> found = new ArrayList<>();
            for (File dir : jniDirs) {
                if (dir.isDirectory()) {
                    found.add(dir.getName());
                }
            }
            for (String abi : abiOrder) {
                if (found.remove(abi)) {
                    abis.add(abi);
                }
            }
            abis.addAll(found);
        }
        String abiStr;
        if (abis.isEmpty()) {
            abiStr = "\"armeabi-v7a\", \"arm64-v8a\"";
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < abis.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append('"').append(abis.get(i)).append('"');
            }
            abiStr = sb.toString();
        }

        try {
            FileUtils.autoReplaceStr(appBuild,"{abi}",abiStr);
        } catch (IOException e) {
            e.printStackTrace();
        }
        //buildconfig

        try {
            FileUtils.autoReplaceStr(appBuild,"{versionCode}",manifestInfo.getVersionCode()!=null?manifestInfo.getVersionCode():"1");
        } catch (IOException e) {
            e.printStackTrace();
        }
        try {
            FileUtils.autoReplaceStr(appBuild,"{versionName}",manifestInfo.getVersionName()!=null?manifestInfo.getVersionName():"0.01");
        } catch (IOException e) {
            e.printStackTrace();
        }

        String minSdkVersion = manifestInfo.getMinSdkVersion();
        //FileUtil.autoReplaceStr(gameBuildGrandle,"{minSdkVersion}",minSdkVersion);
        String targetSdkVersion =manifestInfo.getTargetSdkVersion();

        if(TextUtil.isEmpty(targetSdkVersion)){
            try {
                FileUtils.autoReplaceStr(appBuild,"{targetSdkVersion}","26");
            } catch (IOException e) {
                e.printStackTrace();
            }
        }else {
            try {
                FileUtils.autoReplaceStr(appBuild,"{targetSdkVersion}",targetSdkVersion);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        //TODO 暂时强制true
        try {
//            FileUtils.autoReplaceStr(appBuild, "{useLegacyPackaging}",
//                    manifestInfo.isUseLegacyPackaging() ? "true" : "false");

            FileUtils.autoReplaceStr(appBuild, "{useLegacyPackaging}",
                    "true");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }


}
