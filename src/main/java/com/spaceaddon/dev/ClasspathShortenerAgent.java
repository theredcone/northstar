package com.spaceaddon.dev;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.util.jar.JarFile;

public class ClasspathShortenerAgent {
    public static void premain(String agentArgs, Instrumentation inst) throws Exception {
        String dirPath = System.getProperty("spaceaddon.classpathDir");
        if (dirPath == null) return;
        File dir = new File(dirPath);
        File[] files = dir.listFiles((d, name) -> name.endsWith(".jar"));
        if (files != null) {
            for (File file : files) {
                inst.appendToSystemClassLoaderSearch(new JarFile(file));
            }
        }
    }
}
