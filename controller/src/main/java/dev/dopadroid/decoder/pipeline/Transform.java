package dev.dopadroid.decoder.pipeline;

import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.api.Apk;

public abstract class Transform {
    protected Apk apk;
    protected AndroidProject androidProject;
    public Transform(Apk apk, AndroidProject androidProject){
        this.apk = apk;
        this.androidProject = androidProject;
    }
    public abstract boolean transform(TransformInvocation transformInvocation) ;
}
