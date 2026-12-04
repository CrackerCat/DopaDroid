package dev.dopadroid.decoder.transforms;
import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.smali.DexToSmaliException;
import dev.dopadroid.decoder.smali.SmaliDecoder;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Transform;
import dev.dopadroid.decoder.pipeline.TransformInvocation;

import java.util.List;

public class DexToSmali extends Transform {

    public DexToSmali(Apk apk, AndroidProject androidProject) {
        super(apk, androidProject);
    }
    @Override
    public boolean transform(TransformInvocation transformInvocation) {
        transformInvocation.callBack("Translating dexes to smali files....");
        List<String> names = (List<String>) androidProject.getIntermediate(AndroidProject.INTERMEDIATE_DEX_NAMES);
        AndroidProject.ManifestInfo s = (AndroidProject.ManifestInfo) androidProject.getIntermediate(AndroidProject.INTERMEDIATE_MANIFESTINFO);
        for (String name:names) {
            try {
                SmaliDecoder.decode(apk.getApkFile(),androidProject.getSmali(),name,true,Integer.valueOf(s.getMinSdkVersion()));
            } catch (DexToSmaliException e) {
                e.printStackTrace();
            }
        }
        return true;
    }
}
