package dev.dopadroid.decoder;
import dev.dopadroid.decoder.dex2jar.Dex2jar;
import dev.dopadroid.decoder.runtime.base.RuntimeBase;
import dev.dopadroid.decoder.smali.DexToSmaliException;
import dev.dopadroid.decoder.smali.SmaliDecoder;
import dev.dopadroid.decoder.util.TestUtils;
import dev.dopadroid.decoder.apktool.Resources;
import dev.dopadroid.decoder.exception.BinaryException;
import dev.dopadroid.decoder.exception.DopaDroidException;
import dev.dopadroid.decoder.il2cpp.Il2cppBinary;
import org.junit.Test;
import java.io.File;
import java.io.IOException;
import java.util.logging.Logger;

public class TestDistribution {
    Logger logger = Logger.getLogger("TestDistribution");
    static File in = TestUtils.getFileFromSampleDir("niuzai.apk");

    @Test
    public void resources() throws IOException {
        File out = TestUtils.getFileOutSampleDir("resources","niuzai");
        Resources.decode(in,out);
    }

    @Test
    public void testDex2Jar() throws IOException {
        File out = TestUtils.getFileOutSampleDir("testDex2Jar","niuzai");
        Dex2jar.toJar(in,out);
    }

    @Test
    public void testDex2Smali() throws IOException, DexToSmaliException {
        File out = TestUtils.getFileOutSampleDir("testDex2Smali","niuzai");
        SmaliDecoder.decode(in,out,"classes.dex",true,23);
    }

    @Test
    public void testIl2CppDumper() throws Exception{
        File out = TestUtils.getFileOutSampleDir("testIl2CppDumper","niuzai");
        Il2cppBinary.dumpIl2cpp(in,out);
    }

    @Test
    public void testMergeJavaLib() throws IOException, BinaryException, DopaDroidException {
        File out = TestUtils.getFileOutSampleDir("testMergeJavaLib","niuzai");
        RuntimeBase.mergeRuntimeLibsJava(out);
    }

    @Test
    public void testMergeCppLib() throws IOException, BinaryException, DopaDroidException {
        File out = TestUtils.getFileOutSampleDir("testMergeCppLib","niuzai");
        RuntimeBase.mergeRuntimeLibsCpp(out);
    }

    @Test
    public void testMergeCppCode() throws IOException, BinaryException, DopaDroidException {
        File out = TestUtils.getFileOutSampleDir("testMergeCppCode","niuzai");
        RuntimeBase.mergeRuntimeCppCode(out);
    }

    @Test
    public void testMergeJavaCode() throws IOException, BinaryException, DopaDroidException {
        File out = TestUtils.getFileOutSampleDir("testMergeJavaCode","niuzai");
        RuntimeBase.mergeRuntimeJavaCode(out);
    }
}
