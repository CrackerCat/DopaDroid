package dev.dopadroid.decoder.conversation;

import dev.dopadroid.decoder.api.AndroidProject;
import dev.dopadroid.decoder.api.Apk;
import dev.dopadroid.decoder.pipeline.Context;
import dev.dopadroid.decoder.pipeline.Conversation;
import dev.dopadroid.decoder.transforms.DexToJar;
import dev.dopadroid.decoder.transforms.DexToSmali;
import dev.dopadroid.decoder.transforms.Il2cppDumper;
import dev.dopadroid.decoder.transforms.ResourceProcesser;

public class SupportConversation extends Conversation {

    public SupportConversation(Context context) {
        super(context);
    }
    @Override
    public void converse() {
        Apk apk = context.getApks().iterator().next();
        AndroidProject androidProject = context.getAndroidProject();

        context.getTransformManager().addTransform(new ResourceProcesser(apk,androidProject));

        context.getTransformManager().addTransform(new DexToJar(apk,androidProject));

        context.getTransformManager().addTransform(new DexToSmali(apk,androidProject));

        context.getTransformManager().addTransform(new Il2cppDumper(apk,androidProject));
    }
}
