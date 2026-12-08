package dev.dopadroid.decoder.api;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import dev.dopadroid.decoder.pipeline.TransformManager;
import dev.dopadroid.decoder.transforms.*;

import java.io.File;
import java.util.Locale;

public class Transfer {
    private File in;
    private File out;
    private String frameworkPath;
    TransformInvocation transformInvocation;

    public Transfer(String inPath,String outPath,TransformInvocation transformInvocation){
        this(inPath, outPath, transformInvocation, null);
    }

    public Transfer(String inPath, String outPath, TransformInvocation transformInvocation, String frameworkPath){
        in = new File(inPath);
        out = new File(outPath);
        this.transformInvocation = transformInvocation;
        this.frameworkPath = frameworkPath;
    }

    public boolean translate(){
        if(!in.exists()){
            transformInvocation.callBack("In file not exist..");
            return false;
        }
        if(!in.isFile() || !in.getName().toLowerCase(Locale.ROOT).endsWith(".apk")){
            transformInvocation.callBack("not a apk file..");
            return false;
        }
        TransformManager transformManager = new TransformManager(transformInvocation);
        Apk apk = new Apk(in);
        AndroidProject androidProject = new AndroidProject(out);
        System.out.println(apk.getApkFile().getAbsolutePath());
        //Decoder
        transformManager.addTransform(new ResourceProcesser(apk,androidProject, frameworkPath));
        transformManager.addTransform(new DexToSmali(apk,androidProject));


        //transformManager.addTransform(new DexToJar(apk,androidProject));


        transformManager.addTransform(new Il2cppDumper(apk,androidProject));

        //Merge
        transformManager.addTransform(new RuntimeBaseMerge(apk,androidProject));
        transformManager.addTransform(new RuntimeIl2cppMerge(apk,androidProject));

        //fix
        transformManager.addTransform(new Project(apk,androidProject));
        return transformManager.action();
    }
}
