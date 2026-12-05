package dev.dopadroid.decoder.dex2jar;

import com.googlecode.d2j.Method;
import com.googlecode.d2j.dex.DexExceptionHandler;
import com.googlecode.d2j.node.DexMethodNode;
import org.objectweb.asm.MethodVisitor;

import java.io.File;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Converts every dex in an APK into a single {@code classes.all.dex.jar}.
 * Uses the official 2.4.39 API; {@code Dex2jar.from(File)} already opens multi-dex APKs
 * via {@code MultiDexFileReader}. Failures are logged and do not propagate, matching
 * the previous decoder behavior.
 */
public class Dex2jar {

    private static final Logger logger = Logger.getLogger("Dex2jar");

    public static void toJar(File apk, File out) {
        File outPath = new File(out, "classes.all.dex.jar");
        if (outPath.exists()) {
            outPath.delete();
        }
        try {
            com.googlecode.d2j.dex.Dex2jar.from(apk)
                    .withExceptionHandler(new LoggingDexExceptionHandler())
                    .reUseReg(false)
                    .topoLogicalSort()
                    .skipDebug(false)
                    .optimizeSynchronized(false)
                    .printIR(false)
                    .noCode(false)
                    .skipExceptions(false)
                    .to(outPath.toPath());
        } catch (IOException e) {
            logger.log(Level.INFO, "dex2jar fail :" + apk, e);
        }
    }

    /**
     * Official Dex2jar dereferences the handler when a class or method fails, so a
     * no-op would NPE. This stays inside dex-translator; BaksmaliBaseDexExceptionHandler
     * lives in dex-tools, which this module no longer depends on.
     */
    private static final class LoggingDexExceptionHandler implements DexExceptionHandler {
        @Override
        public void handleFileException(Exception e) {
            logger.log(Level.WARNING, "dex2jar file exception", e);
        }

        @Override
        public void handleMethodTranslateException(Method method, DexMethodNode methodNode,
                                                   MethodVisitor mv, Exception e) {
            logger.log(Level.WARNING, "dex2jar method exception: " + method, e);
        }
    }
}
