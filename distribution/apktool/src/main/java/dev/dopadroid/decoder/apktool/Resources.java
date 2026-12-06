package dev.dopadroid.decoder.apktool;

import brut.androlib.ApkDecoder;
import brut.androlib.Config;

import java.io.File;

/**
 * Thin wrapper around apktool-lib for resource/project-asset decode.
 * Sources are left as raw dex (DECODE_SOURCES_NONE); smali is handled by
 * {@code distribution/smali}.
 */
public class Resources {
    private static final String APKTOOL_VERSION = "3.0.3";

    public static void decode(File in, File out) {
        Config config = new Config(APKTOOL_VERSION);
        config.setDecodeSources(Config.DecodeSources.NONE);
        config.setForced(true);
        try {
            new ApkDecoder(in, config).decode(out);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
