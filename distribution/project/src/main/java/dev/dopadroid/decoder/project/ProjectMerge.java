package dev.dopadroid.decoder.project;

import dev.dopadroid.decoder.util.PatchUtil;

import java.io.File;
import java.io.IOException;

public class ProjectMerge {
    public static void copyProject(File out) throws IOException {
        PatchUtil.copyDirFromJar("/project/",out.getAbsolutePath());
    }

}
