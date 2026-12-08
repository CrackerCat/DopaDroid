/*
 *  Copyright (C) 2010 Ryszard Wiśniewski <brut.alll@gmail.com>
 *  Copyright (C) 2010 Connor Tumbleson <connor.tumbleson@gmail.com>
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package dev.dopadroid.decoder;

import brut.androlib.ApkBuilder;
import brut.androlib.ApkDecoder;
import brut.androlib.Config;
import brut.androlib.exceptions.AndrolibException;
import brut.androlib.exceptions.FrameworkNotFoundException;
import brut.androlib.exceptions.InFileNotFoundException;
import brut.androlib.exceptions.OutDirExistsException;
import brut.androlib.res.AaptManager;
import brut.androlib.res.Framework;
import brut.common.BrutException;
import dev.dopadroid.decoder.api.Transfer;
import com.luhuiguo.chinese.ChineseUtils;
import com.luhuiguo.chinese.pinyin.PinyinFormat;
import dev.dopadroid.decoder.pipeline.TransformInvocation;
import org.apache.commons.cli.*;

import java.io.File;
import java.io.IOException;
import java.util.Properties;
import java.util.logging.*;

public class Main {
    public static void main(String[] args) throws IOException, InterruptedException, BrutException {

        // headless
        System.setProperty("java.awt.headless", "true");

        // set verbosity default
        Verbosity verbosity = Verbosity.NORMAL;

        // cli parser
        CommandLineParser parser = new DefaultParser();
        CommandLine commandLine;

        // load options
        _Options();

        try {
            commandLine = parser.parse(allOptions, args, false);
        } catch (ParseException ex) {
            System.err.println(ex.getMessage());
            usage();
            System.exit(1);
            return;
        }

        // check for verbose / quiet
        if (commandLine.hasOption("-v") || commandLine.hasOption("--verbose")) {
            verbosity = Verbosity.VERBOSE;
        } else if (commandLine.hasOption("-q") || commandLine.hasOption("--quiet")) {
            verbosity = Verbosity.QUIET;
        }
        setupLogging(verbosity);

        // check for advance mode
        if (commandLine.hasOption("advance") || commandLine.hasOption("advanced")) {
            setAdvanceMode(true);
        }

        boolean cmdFound = false;
        for (String opt : commandLine.getArgs()) {
            if (opt.equalsIgnoreCase("decode")) {
                System.err.println("'decode' is no longer supported. Use dd (generate project) or d (apktool unpack).");
                System.exit(1);
                return;
            } else if (opt.equalsIgnoreCase("dd")) {
                cmdFakeProject(commandLine);
                cmdFound = true;
            } else if (opt.equalsIgnoreCase("d")) {
                cmdDecode(commandLine);
                cmdFound = true;
            } else if (opt.equalsIgnoreCase("b") || opt.equalsIgnoreCase("build")) {
                cmdBuild(commandLine);
                cmdFound = true;
            } else if (opt.equalsIgnoreCase("if") || opt.equalsIgnoreCase("install-framework")) {
                cmdInstallFramework(commandLine);
                cmdFound = true;
            } else if (opt.equalsIgnoreCase("empty-framework-dir")) {
                cmdEmptyFrameworkDirectory(commandLine);
                cmdFound = true;
            } else if (opt.equalsIgnoreCase("publicize-resources")) {
                cmdPublicizeResources(commandLine);
                cmdFound = true;
            }
        }

        // if no commands ran, run the version / usage check.
        if (!cmdFound) {
            if (commandLine.hasOption("version")) {
                _version();
                System.exit(0);
            } else {
                usage();
            }
        }
    }

    private static void cmdFakeProject(CommandLine cli) {
        boolean json = cli.hasOption("json");
        String apkName = null;
        java.util.List<String> args = cli.getArgList();
        for (int i = 0; i < args.size(); i++) {
            if ("dd".equalsIgnoreCase(args.get(i))) {
                if (i + 1 < args.size()) {
                    apkName = args.get(i + 1);
                }
                break;
            }
        }
        if (apkName == null || apkName.isEmpty()) {
            System.err.println("Missing APK path. Usage: java -jar <jar> dd <apk> [-o|--output <dir>] [--json]");
            if (json) {
                printDdJson(false, null, null, false, "missing APK path");
            }
            System.exit(1);
            return;
        }
        String outDir = null;
        if(cli.hasOption("o") || cli.hasOption("output")){
            outDir =  cli.getOptionValue("o");
        }
        if(outDir==null){
            File originalFile = new File(apkName);
            File parent = originalFile.getParentFile();
            File projectFile = new File(parent != null ? parent : new File("."), ChineseUtils.toPinyin(originalFile.getName().replace(".apk",""), PinyinFormat.TONELESS_PINYIN_FORMAT).replace(" ","-"));
            outDir = projectFile.getAbsolutePath();
        }
        String frameworkPath = null;
        if (cli.hasOption("p") || cli.hasOption("frame-path")) {
            frameworkPath = cli.getOptionValue("p");
        }
        final File projectDir = new File(outDir).getAbsoluteFile();
        final java.util.List<String> failures = new java.util.ArrayList<>();
        boolean ok;
        try {
            ok = new Transfer(apkName, outDir, new TransformInvocation() {
                @Override
                public void callBack(String msg) {
                    if (msg != null) {
                        failures.add(msg);
                    }
                    Logger.getLogger(Transfer.class.getName()).info(msg);
                }
            }, frameworkPath).translate();
        } catch (RuntimeException | Error e) {
            e.printStackTrace();
            ok = false;
            failures.add(e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : ""));
        }

        String reason = null;
        if (!ok) {
            reason = failures.isEmpty() ? "generation failed; see the log above" : failures.get(failures.size() - 1).trim();
        } else {
            // A project is only usable if the Gradle root and the decoded manifest exist.
            File settings = new File(projectDir, "settings.gradle.kts");
            File manifest = new File(projectDir, "app/src/main/AndroidManifest.xml");
            if (!settings.isFile()) {
                reason = "missing " + settings.getAbsolutePath();
            } else if (!manifest.isFile()) {
                reason = "missing " + manifest.getAbsolutePath();
            }
        }
        boolean success = ok && reason == null;
        String projectPath = absolutePath(projectDir);
        String apkPath = absolutePath(new File(apkName));

        if (success) {
            System.out.println("Generated project: " + projectPath);
            System.out.println("Open this directory in Android Studio. Keep the dev.dopadroid.application plugin; see AGENTS.md in the project.");
        } else {
            System.err.println("DopaDroid: failed to generate project: " + reason);
        }
        if (json) {
            printDdJson(success, apkPath, projectPath, success && hasIl2cppScaffolding(projectDir), reason);
        }
        if (!success) {
            System.exit(1);
        }
    }

    private static String absolutePath(File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException e) {
            return file.getAbsolutePath();
        }
    }

    private static boolean hasIl2cppScaffolding(File projectDir) {
        File cpp = new File(projectDir, "app/src/main/cpp");
        String[] names = new String[]{"Il2cpp-Scaffolding", "Il2cpp-Scaffolding-ARM", "Il2cpp-Scaffolding-ARM64",
                "Il2cpp-Scaffolding-x86", "Il2cpp-Scaffolding-x64"};
        for (String name : names) {
            if (new File(cpp, name).isDirectory()) {
                return true;
            }
        }
        return false;
    }

    /** Prints one JSON line summarizing a dd run (for agents and scripts). */
    private static void printDdJson(boolean ok, String apk, String output, boolean il2cpp, String error) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"ok\":").append(ok);
        sb.append(",\"command\":\"dd\"");
        sb.append(",\"version\":").append(jsonString(dopaDroidVersion()));
        if (apk != null) {
            sb.append(",\"apk\":").append(jsonString(apk));
        }
        if (output != null) {
            sb.append(",\"output\":").append(jsonString(output));
        }
        if (ok) {
            sb.append(",\"il2cppScaffolding\":").append(il2cpp);
        } else {
            sb.append(",\"error\":").append(jsonString(error != null ? error : "unknown error"));
        }
        sb.append('}');
        System.out.println(sb);
        System.out.flush();
    }

    private static String jsonString(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static final String APKTOOL_VERSION = "3.0.3";

    private static Config newConfig() {
        return new Config(APKTOOL_VERSION);
    }

    private static void cmdDecode(CommandLine cli) throws AndrolibException {
        Config config = newConfig();

        int paraCount = cli.getArgList().size();
        String apkName = cli.getArgList().get(paraCount - 1);
        File outDir;

        // check for options
        if (cli.hasOption("s") || cli.hasOption("no-src")) {
            config.setDecodeSources(Config.DecodeSources.NONE);
        }
        if (cli.hasOption("only-main-classes")) {
            config.setDecodeSources(Config.DecodeSources.ONLY_MAIN_CLASSES);
        }
        if (cli.hasOption("d") || cli.hasOption("debug")) {
            System.err.println("SmaliDebugging has been removed in 2.1.0 onward. Please see: https://github.com/iBotPeaches/Apktool/issues/1061");
            System.exit(1);
        }
        if (cli.hasOption("b") || cli.hasOption("no-debug-info")) {
            config.setBaksmaliDebugMode(false);
        }
        if (cli.hasOption("t") || cli.hasOption("frame-tag")) {
            config.setFrameworkTag(cli.getOptionValue("t"));
        }
        if (cli.hasOption("f") || cli.hasOption("force")) {
            config.setForced(true);
        }
        if (cli.hasOption("r") || cli.hasOption("no-res")) {
            config.setDecodeResources(Config.DecodeResources.NONE);
        }
        if (cli.hasOption("force-manifest")) {
            // 3.x: decode only the compiled manifest when resources are skipped.
            config.setDecodeResources(Config.DecodeResources.ONLY_MANIFEST);
        }
        if (cli.hasOption("no-assets")) {
            config.setDecodeAssets(Config.DecodeAssets.NONE);
        }
        if (cli.hasOption("k") || cli.hasOption("keep-broken-res")) {
            config.setKeepBrokenResources(true);
        }
        if (cli.hasOption("p") || cli.hasOption("frame-path")) {
            config.setFrameworkDirectory(cli.getOptionValue("p"));
        }
        if (cli.hasOption("m") || cli.hasOption("match-original")) {
            config.setAnalysisMode(true);
        }
        // api-level was removed from ApkDecoder in apktool 3.x; ignore if present.
        if (cli.hasOption("o") || cli.hasOption("output")) {
            outDir = new File(cli.getOptionValue("o"));
        } else {
            // make out folder manually using name of apk
            String outName = apkName;
            outName = outName.endsWith(".apk") ? outName.substring(0,
                    outName.length() - 4).trim() : outName + ".out";

            // make file from path
            outName = new File(outName).getName();
            outDir = new File(outName);
        }

        try {
            new ApkDecoder(new File(apkName), config).decode(outDir);
        } catch (OutDirExistsException ex) {
            System.err
                    .println("Destination directory ("
                            + outDir.getAbsolutePath()
                            + ") "
                            + "already exists. Use -f switch if you want to overwrite it.");
            System.exit(1);
        } catch (InFileNotFoundException ex) {
            System.err.println("Input file (" + apkName + ") " + "was not found or was not readable.");
            System.exit(1);
        } catch (FrameworkNotFoundException ex) {
            System.err
                    .println("Can't find framework resources for package. "
                            + "You must install proper "
                            + "framework files, see project website for more info.");
            System.exit(1);
        } catch (AndrolibException ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        }
    }

    private static void cmdBuild(CommandLine cli) throws BrutException {
        String[] args = cli.getArgs();
        String appDirName = args.length < 2 ? "." : args[1];
        File outFile;
        Config config = newConfig();

        // check for build options
        if (cli.hasOption("f") || cli.hasOption("force-all")) {
            config.setForced(true);
        }
        if (cli.hasOption("d") || cli.hasOption("debug")) {
            System.out.println("SmaliDebugging has been removed in 2.1.0 onward. Please see: https://github.com/iBotPeaches/Apktool/issues/1061");
            config.setDebuggable(true);
        }
        if (cli.hasOption("v") || cli.hasOption("verbose")) {
            config.setVerbose(true);
        }
        if (cli.hasOption("a") || cli.hasOption("aapt")) {
            config.setAaptBinary(cli.getOptionValue("a"));
        }
        if (cli.hasOption("c") || cli.hasOption("copy-original")) {
            config.setCopyOriginal(true);
        }
        if (cli.hasOption("p") || cli.hasOption("frame-path")) {
            config.setFrameworkDirectory(cli.getOptionValue("p"));
        }
        if (cli.hasOption("nc") || cli.hasOption("no-crunch")) {
            config.setNoCrunch(true);
        }

        // Temporary flag to enable the use of aapt2. This will transform in time to a use-aapt1 flag.
        // apktool 3.x defaults to aapt2; keep the flag as a no-op acknowledgement.
        if (cli.hasOption("use-aapt2")) {
            // no-op on 3.x
        }
        if (cli.hasOption("o") || cli.hasOption("output")) {
            outFile = new File(cli.getOptionValue("o"));
        } else {
            outFile = null;
        }

        // try and build apk
        try {
            if (cli.hasOption("a") || cli.hasOption("aapt")) {
                AaptManager.getBinaryVersion(new File(cli.getOptionValue("a")));
            }
            new ApkBuilder(new File(appDirName), config).build(outFile);
        } catch (BrutException ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        }
    }

    private static void cmdInstallFramework(CommandLine cli) throws AndrolibException {
        int paraCount = cli.getArgList().size();
        String apkName = cli.getArgList().get(paraCount - 1);

        Config config = newConfig();
        if (cli.hasOption("p") || cli.hasOption("frame-path")) {
            config.setFrameworkDirectory(cli.getOptionValue("p"));
        }
        if (cli.hasOption("t") || cli.hasOption("tag")) {
            config.setFrameworkTag(cli.getOptionValue("t"));
        }
        new Framework(config).install(new File(apkName));
    }

    private static void cmdPublicizeResources(CommandLine cli) throws AndrolibException {
        int paraCount = cli.getArgList().size();
        String apkName = cli.getArgList().get(paraCount - 1);

        new Framework(newConfig()).publicizeResources(new File(apkName));
    }

    private static void cmdEmptyFrameworkDirectory(CommandLine cli) throws AndrolibException {
        Config config = newConfig();

        if (cli.hasOption("f") || cli.hasOption("force")) {
            config.setForced(true);
        }
        if (cli.hasOption("p") || cli.hasOption("frame-path")) {
            config.setFrameworkDirectory(cli.getOptionValue("p"));
        }

        new Framework(config).cleanDirectory();
    }

    private static void _version() {
        System.out.println("DopaDroid " + dopaDroidVersion());
    }

    /** Product version from the CLI module Gradle `version`, baked into the jar at build time. */
    private static String dopaDroidVersion() {
        try (java.io.InputStream in = Main.class.getResourceAsStream("/dopadroid-version.properties")) {
            if (in != null) {
                Properties properties = new Properties();
                properties.load(in);
                String version = properties.getProperty("version");
                if (version != null && !version.isEmpty()) {
                    return version;
                }
            }
        } catch (IOException ignored) {
        }
        Package pkg = Main.class.getPackage();
        if (pkg != null && pkg.getImplementationVersion() != null) {
            return pkg.getImplementationVersion();
        }
        return "unknown";
    }

    @SuppressWarnings("static-access")
    private static void _Options() {

        // create options
        Option versionOption = Option.builder("version")
                .longOpt("version")
                .desc("prints the version then exits")
                .build();

        Option advanceOption = Option.builder("advance")
                .longOpt("advanced")
                .desc("prints advance information.")
                .build();

        Option noSrcOption = Option.builder("s")
                .longOpt("no-src")
                .desc("Do not decode sources.")
                .build();

        Option onlyMainClassesOption = Option.builder()
                .longOpt("only-main-classes")
                .desc("Only disassemble the main dex classes (classes[0-9]*.dex) in the root.")
                .build();

        Option noResOption = Option.builder("r")
                .longOpt("no-res")
                .desc("Do not decode resources.")
                .build();

        Option forceManOption = Option.builder()
                .longOpt("force-manifest")
                .desc("Decode the APK's compiled manifest, even if decoding of resources is set to \"false\".")
                .build();

        Option noAssetOption = Option.builder()
                .longOpt("no-assets")
                .desc("Do not decode assets.")
                .build();

        Option debugDecOption = Option.builder("d")
                .longOpt("debug")
                .desc("REMOVED (DOES NOT WORK): Decode in debug mode.")
                .build();

        Option analysisOption = Option.builder("m")
                .longOpt("match-original")
                .desc("Keeps files to closest to original as possible. Prevents rebuild.")
                .build();

        Option apiLevelOption = Option.builder("api")
                .longOpt("api-level")
                .desc("The numeric api-level of the file to generate, e.g. 14 for ICS.")
                .hasArg(true)
                .argName("API")
                .build();

        Option debugBuiOption = Option.builder("d")
                .longOpt("debug")
                .desc("Sets android:debuggable to \"true\" in the APK's compiled manifest")
                .build();

        Option noDbgOption = Option.builder("b")
                .longOpt("no-debug-info")
                .desc("don't write out debug info (.local, .param, .line, etc.)")
                .build();

        Option forceDecOption = Option.builder("f")
                .longOpt("force")
                .desc("Force delete destination directory.")
                .build();

        Option frameTagOption = Option.builder("t")
                .longOpt("frame-tag")
                .desc("Uses framework files tagged by <tag>.")
                .hasArg(true)
                .argName("tag")
                .build();

        Option frameDirOption = Option.builder("p")
                .longOpt("frame-path")
                .desc("Uses framework files located in <dir>.")
                .hasArg(true)
                .argName("dir")
                .build();

        Option frameIfDirOption = Option.builder("p")
                .longOpt("frame-path")
                .desc("Stores framework files into <dir>.")
                .hasArg(true)
                .argName("dir")
                .build();

        Option keepResOption = Option.builder("k")
                .longOpt("keep-broken-res")
                .desc("Use if there was an error and some resources were dropped, e.g.\n"
                        + "            \"Invalid config flags detected. Dropping resources\", but you\n"
                        + "            want to decode them anyway, even with errors. You will have to\n"
                        + "            fix them manually before building.")
                .build();

        Option forceBuiOption = Option.builder("f")
                .longOpt("force-all")
                .desc("Skip changes detection and build all files.")
                .build();

        Option aaptOption = Option.builder("a")
                .longOpt("aapt")
                .hasArg(true)
                .argName("loc")
                .desc("Loads aapt from specified location.")
                .build();

        Option aapt2Option = Option.builder()
                .longOpt("use-aapt2")
                .desc("Upgrades apktool to use experimental aapt2 binary.")
                .build();

        Option originalOption = Option.builder("c")
                .longOpt("copy-original")
                .desc("Copies original AndroidManifest.xml and META-INF. See project page for more info.")
                .build();

        Option noCrunchOption = Option.builder("nc")
                .longOpt("no-crunch")
                .desc("Disable crunching of resource files during the build step.")
                .build();

        Option tagOption = Option.builder("t")
                .longOpt("tag")
                .desc("Tag frameworks using <tag>.")
                .hasArg(true)
                .argName("tag")
                .build();

        Option outputBuiOption = Option.builder("o")
                .longOpt("output")
                .desc("The name of apk that gets written. Default is dist/name.apk")
                .hasArg(true)
                .argName("dir")
                .build();

        Option outputDecOption = Option.builder("o")
                .longOpt("output")
                .desc("The name of folder that gets written. Default is apk.out")
                .hasArg(true)
                .argName("dir")
                .build();

        Option quietOption = Option.builder("q")
                .longOpt("quiet")
                .build();

        Option verboseOption = Option.builder("v")
                .longOpt("verbose")
                .build();

        Option jsonOption = Option.builder()
                .longOpt("json")
                .desc("dd: print a one-line JSON summary (ok, output project path) as the last stdout line")
                .build();

        // check for advance mode
        if (isAdvanceMode()) {
            DecodeOptions.addOption(noDbgOption);
            DecodeOptions.addOption(keepResOption);
            DecodeOptions.addOption(analysisOption);
            DecodeOptions.addOption(onlyMainClassesOption);
            DecodeOptions.addOption(apiLevelOption);
            DecodeOptions.addOption(noAssetOption);
            DecodeOptions.addOption(forceManOption);

            BuildOptions.addOption(apiLevelOption);
            BuildOptions.addOption(debugBuiOption);
            BuildOptions.addOption(aaptOption);
            BuildOptions.addOption(originalOption);
            BuildOptions.addOption(aapt2Option);
            BuildOptions.addOption(noCrunchOption);
        }

        // add global options
        normalOptions.addOption(versionOption);
        normalOptions.addOption(advanceOption);
        normalOptions.addOption(jsonOption);

        // add basic decode options
        DecodeOptions.addOption(frameTagOption);
        DecodeOptions.addOption(outputDecOption);
        DecodeOptions.addOption(frameDirOption);
        DecodeOptions.addOption(forceDecOption);
        DecodeOptions.addOption(noSrcOption);
        DecodeOptions.addOption(noResOption);

        // add basic build options
        BuildOptions.addOption(outputBuiOption);
        BuildOptions.addOption(frameDirOption);
        BuildOptions.addOption(forceBuiOption);

        // add basic framework options
        frameOptions.addOption(tagOption);
        frameOptions.addOption(frameIfDirOption);

        // add empty framework options
        emptyFrameworkOptions.addOption(forceDecOption);
        emptyFrameworkOptions.addOption(frameIfDirOption);

        // add all, loop existing cats then manually add advance
        for (Object op : normalOptions.getOptions()) {
            allOptions.addOption((Option)op);
        }
        for (Object op : DecodeOptions.getOptions()) {
            allOptions.addOption((Option)op);
        }
        for (Object op : BuildOptions.getOptions()) {
            allOptions.addOption((Option)op);
        }
        for (Object op : frameOptions.getOptions()) {
            allOptions.addOption((Option)op);
        }
        allOptions.addOption(apiLevelOption);
        allOptions.addOption(analysisOption);
        allOptions.addOption(debugDecOption);
        allOptions.addOption(noDbgOption);
        allOptions.addOption(forceManOption);
        allOptions.addOption(noAssetOption);
        allOptions.addOption(keepResOption);
        allOptions.addOption(debugBuiOption);
        allOptions.addOption(aaptOption);
        allOptions.addOption(originalOption);
        allOptions.addOption(verboseOption);
        allOptions.addOption(quietOption);
        allOptions.addOption(jsonOption);
        allOptions.addOption(aapt2Option);
        allOptions.addOption(noCrunchOption);
        allOptions.addOption(onlyMainClassesOption);
    }

    private static String verbosityHelp() {
        if (isAdvanceMode()) {
            return "[-q|--quiet OR -v|--verbose] ";
        } else {
            return "";
        }
    }

    private static void printUsageCommand(String command, String description) {
        final int width = 56;
        if (command.length() >= width) {
            System.out.println("  " + command + "  " + description);
        } else {
            StringBuilder padded = new StringBuilder(command);
            while (padded.length() < width) {
                padded.append(' ');
            }
            System.out.println("  " + padded + description);
        }
    }

    private static void usage() {
        _Options();
        HelpFormatter formatter = new HelpFormatter();
        formatter.setWidth(120);

        System.out.println("DopaDroid - generate an Android Studio project from an APK");
        System.out.println("");
        System.out.println("Usage:");
        printUsageCommand("java -jar <jar> " + verbosityHelp() + "dd <apk> [-o|--output <dir>] [--json]", "Generate an Android Studio project from an APK");
        printUsageCommand("java -jar <jar> --version", "Print the DopaDroid version");
        printUsageCommand("java -jar <jar> --advanced", "Show all leftover apktool options");
        System.out.println("");
        System.out.println("Generating IL2CPP scaffolding requires a local .NET install: https://dotnet.microsoft.com/download");
        System.out.println("macOS and Linux users need to install this themselves.");
        System.out.println("");
        formatter.printHelp("java -jar <jar> " + verbosityHelp(), normalOptions);
        System.out.println("");
        System.out.println("Legacy apktool commands:");
        if (isAdvanceMode()) {
            formatter.printHelp("java -jar <jar> " + verbosityHelp() + "d [options] <file_apk>", DecodeOptions);
            formatter.printHelp("java -jar <jar> " + verbosityHelp() + "b|build [options] <app_path>", BuildOptions);
            formatter.printHelp("java -jar <jar> " + verbosityHelp() + "if|install-framework [options] <framework.apk>", frameOptions);
            formatter.printHelp("java -jar <jar> " + verbosityHelp() + "publicize-resources <file_path>", emptyOptions);
            formatter.printHelp("java -jar <jar> " + verbosityHelp() + "empty-framework-dir [options]", emptyFrameworkOptions);
            System.out.println("");
        } else {
            printUsageCommand("d [options] <file_apk>", "apktool unpack only, does not generate a project");
            printUsageCommand("b|build [options] <app_path>", "apktool rebuild");
            printUsageCommand("if|install-framework [options] <framework.apk>", "Install an apktool framework");
            System.out.println("  Use --advanced to list all legacy apktool options.");
            System.out.println("");
        }
    }

    private static void setupLogging(final Verbosity verbosity) {
        Logger logger = Logger.getLogger("");
        for (Handler handler : logger.getHandlers()) {
            logger.removeHandler(handler);
        }
        LogManager.getLogManager().reset();

        if (verbosity == Verbosity.QUIET) {
            return;
        }

        Handler handler = new Handler(){
            @Override
            public void publish(LogRecord record) {
                if (getFormatter() == null) {
                    setFormatter(new SimpleFormatter());
                }

                try {
                    String message = getFormatter().format(record);
                    if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                        System.err.write(message.getBytes());
                    } else {
                        if (record.getLevel().intValue() >= Level.INFO.intValue()) {
                            System.out.write(message.getBytes());
                        } else {
                            if (verbosity == Verbosity.VERBOSE) {
                                System.out.write(message.getBytes());
                            }
                        }
                    }
                } catch (Exception exception) {
                    reportError(null, exception, ErrorManager.FORMAT_FAILURE);
                }
            }
            @Override
            public void close() throws SecurityException {}
            @Override
            public void flush(){}
        };

        logger.addHandler(handler);

        if (verbosity == Verbosity.VERBOSE) {
            handler.setLevel(Level.ALL);
            logger.setLevel(Level.ALL);
        } else {
            handler.setFormatter(new Formatter() {
                @Override
                public String format(LogRecord record) {
                    return record.getLevel().toString().charAt(0) + ": "
                            + record.getMessage()
                            + System.getProperty("line.separator");
                }
            });
        }
    }

    private static boolean isAdvanceMode() {
        return advanceMode;
    }

    private static void setAdvanceMode(boolean advanceMode) {
        Main.advanceMode = advanceMode;
    }

    private enum Verbosity {
        NORMAL, VERBOSE, QUIET
    }

    private static boolean advanceMode = false;

    private final static Options normalOptions;
    private final static Options DecodeOptions;
    private final static Options BuildOptions;
    private final static Options frameOptions;
    private final static Options allOptions;
    private final static Options emptyOptions;
    private final static Options emptyFrameworkOptions;

    static {
        //normal and advance usage output
        normalOptions = new Options();
        BuildOptions = new Options();
        DecodeOptions = new Options();
        frameOptions = new Options();
        allOptions = new Options();
        emptyOptions = new Options();
        emptyFrameworkOptions = new Options();
    }
}
