package dev.dopadroid.decoder;

import dev.dopadroid.decoder.api.Transfer;
import dev.dopadroid.decoder.pipeline.TransformInvocation;

import java.util.logging.Logger;

public class Test {
    public static void main(String[] args) {
        new Transfer("/Users/uu/A ndroidStudioProjects/MyApplication3/app/build/outputs/apk/release/app-release.apk", "/Users/uu/Desktop/test", new TransformInvocation() {
            @Override
            public void callBack(String msg) {
                Logger.getLogger(Transfer.class.getName()).info(msg);
            }
        }).translate();
    }
}
