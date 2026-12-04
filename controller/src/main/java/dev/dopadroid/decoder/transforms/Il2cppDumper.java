package dev.dopadroid.decoder.transforms;

import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.il2cpp.Il2cppBinary;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Transform;
import dev.dopadroid.decoder.pipeline.TransformInvocation;

public class Il2cppDumper extends Transform  {
    public Il2cppDumper(Apk apk, AndroidProject androidProject) {
        super(apk, androidProject);
    }

    @Override
    public boolean transform(TransformInvocation transformInvocation) {
        transformInvocation.callBack("Checking or generating il2cppscafoding...");
        try {
            Il2cppBinary.dumpIl2cpp(apk.getApkFile(),androidProject.getCpp());
        } catch (Exception e) {
            transformInvocation.callBack("exception while excute il2cpp binary");
            e.printStackTrace();
        }
        return true;
    }
}
