package dev.dopadroid.decoder.test;

import dev.dopadroid.decoder.api.Transfer;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import org.junit.Test;

import java.util.logging.Logger;

public class TestApi {

    @Test
    public  void testin() {
        new Transfer("testin/app-release.apk", "testout/", new TransformInvocation() {
            @Override
            public void callBack(String msg) {
                Logger.getLogger(Transfer.class.getName()).info(msg);
            }
        }).translate();
    }
}
