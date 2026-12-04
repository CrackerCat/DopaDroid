package dev.dopadroid.decoder.transforms;

import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.runtime.base.RuntimeBase;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Transform;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import dev.dopadroid.decoder.util.FileUtils;
import dev.dopadroid.decoder.util.ManifestEditor;
import dev.dopadroid.decoder.util.TextUtil;

import java.io.File;
import java.io.IOException;

public class RuntimeBaseMerge extends Transform {

    public RuntimeBaseMerge(Apk apk, AndroidProject androidProject) {
        super(apk, androidProject);
    }

    @Override
    public boolean transform(TransformInvocation transformInvocation)  {
        transformInvocation.callBack("Rumtime base mereging...");
        try {
            RuntimeBase.mergeRuntimeLibsJava(androidProject.getLibs());
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
        RuntimeBase.mergeRuntimeLibsCpp(androidProject.getCppLibs());
        try {
            RuntimeBase.mergeRuntimeJavaCode(androidProject.getJava());
        } catch (IOException e) {
            return false;
        }
        try {
            RuntimeBase.mergeRuntimeCppCode(androidProject.getCpp());
        } catch (IOException e) {
            return false;
        }

        fixTmplCode(androidProject);
        return true;
    }

    private void fixTmplCode(AndroidProject androidProject) {
        AndroidProject.ManifestInfo manifestInfo = (AndroidProject.ManifestInfo) androidProject.getIntermediate(AndroidProject.INTERMEDIATE_MANIFESTINFO);
        File fakerActivityFile = new File(androidProject.getJava(),"com/android/boot/MainActivity.java");
        try {
            FileUtils.autoReplaceStr(fakerActivityFile,"{R}",manifestInfo.getPakcageName()+".R");
        } catch (IOException e) {
            e.printStackTrace();
        }
        File file  = new File(androidProject.getJava(),"com/android/boot/App.java");
        String applicationName = manifestInfo.getApplicationName();
        if(!TextUtil.isEmpty(applicationName)) {
            try {
                FileUtils.autoReplaceStr(file,"{APPLICATION_NAME}",applicationName);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }else {
            try {
                FileUtils.autoReplaceStr(file,"{APPLICATION_NAME}","Application");
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        File manifest = androidProject.getAndroidManifest();
        ManifestEditor manifestEditor = null;
        try {
            manifestEditor = new ManifestEditor(manifest);
            manifestEditor.modApplication("com.android.boot.App");//
            manifestEditor.extractNativeLibs();
            manifestEditor.save();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
