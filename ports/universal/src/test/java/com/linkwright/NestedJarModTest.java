package com.linkwright;

import com.linkwright.link.PairReport;
import com.linkwright.link.Problem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mods like Sodium on NeoForge ship a classless outer wrapper jar whose metadata declares the same
 * mod id and version as a nested jar-in-jar that holds the actual classes. Linkwright must see the
 * nested jar's classes instead of checking against the empty outer jar.
 */
class NestedJarModTest {
    @TempDir
    Path temp;

    @Test
    void refusesWhenDependencyClassesLiveInNestedJarAndMethodIsMissing() throws Exception {
        Path mods = Files.createDirectories(temp.resolve("mods"));
        Map<String, byte[]> sodium0814 = TestMods.compile(temp, Map.of(
                "net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter",
                "package net.caffeinemc.mods.sodium.api.vertex.buffer; public interface VertexBufferWriter { void sodium$push(long ptr, int count); }"
        ), Map.of());
        Map<String, byte[]> sodium0813 = TestMods.compile(temp, Map.of(
                "net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter",
                "package net.caffeinemc.mods.sodium.api.vertex.buffer; public interface VertexBufferWriter { void push(long ptr, int count); }"
        ), Map.of());
        Map<String, byte[]> dependentClasses = TestMods.compile(temp, Map.of(
                "com.moepus.createbetterfps.renderer.SodiumByteBuffer",
                "package com.moepus.createbetterfps.renderer; import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter; "
                        + "public class SodiumByteBuffer { public static void flush(VertexBufferWriter writer) { writer.sodium$push(0L, 1); } }"
        ), sodium0814);

        String sodiumToml = TestMods.toml("sodium", "0.8.13+mc1.21.1", "");
        byte[] nestedJar = jarBytes(sodium0813, sodiumToml);
        wrapperJar(mods.resolve("sodium-neoforge-0.8.13+mc1.21.1.jar"), Map.of(), sodiumToml,
                "META-INF/jarjar/net.caffeinemc.sodium-neoforge-0.8.13+mc1.21.1-mod.jar", nestedJar);
        TestMods.jar(mods.resolve("createbetterfps-1.21.1-1.1.6.jar"), dependentClasses,
                TestMods.toml("createbetterfps", "1.1.6", TestMods.requires("createbetterfps", "sodium", "[0.8.14-beta.1,)")),
                Map.of());

        Linkwright.Analysis analysis = Linkwright.analyze(new TestPlatform(mods), LinkwrightConfig.defaults());
        assertEquals(1, analysis.result.reports.size());
        PairReport report = analysis.result.reports.get(0);
        assertEquals(PairReport.Decision.REFUSED, report.decision);
        assertTrue(report.linksChecked > 0, "expected links into nested jar to be checked");
        assertTrue(analysis.result.overrides.isEmpty());
        assertTrue(report.problems.stream().anyMatch(p -> p.kind == Problem.Kind.MISSING_METHOD
                && p.subject.contains("sodium$push")), report.problems.toString());
    }

    @Test
    void approvesWhenDependencyClassesLiveInNestedJarAndLinksResolve() throws Exception {
        Path mods = Files.createDirectories(temp.resolve("mods"));
        Map<String, byte[]> sodium0813 = TestMods.compile(temp, Map.of(
                "net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter",
                "package net.caffeinemc.mods.sodium.api.vertex.buffer; public interface VertexBufferWriter { void push(long ptr, int count); }"
        ), Map.of());
        Map<String, byte[]> dependentClasses = TestMods.compile(temp, Map.of(
                "com.moepus.createbetterfps.renderer.SodiumByteBuffer",
                "package com.moepus.createbetterfps.renderer; import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter; "
                        + "public class SodiumByteBuffer { public static void flush(VertexBufferWriter writer) { writer.push(0L, 1); } }"
        ), sodium0813);

        String sodiumToml = TestMods.toml("sodium", "0.8.13+mc1.21.1", "");
        byte[] nestedJar = jarBytes(sodium0813, sodiumToml);
        wrapperJar(mods.resolve("sodium-neoforge-0.8.13+mc1.21.1.jar"), Map.of(), sodiumToml,
                "META-INF/jarjar/net.caffeinemc.sodium-neoforge-0.8.13+mc1.21.1-mod.jar", nestedJar);
        TestMods.jar(mods.resolve("createbetterfps-1.21.1-1.1.6.jar"), dependentClasses,
                TestMods.toml("createbetterfps", "1.1.6", TestMods.requires("createbetterfps", "sodium", "[0.8.14-beta.1,)")),
                Map.of());

        Linkwright.Analysis analysis = Linkwright.analyze(new TestPlatform(mods), LinkwrightConfig.defaults());
        assertEquals(1, analysis.result.reports.size());
        PairReport report = analysis.result.reports.get(0);
        assertEquals(PairReport.Decision.APPROVED, report.decision, report.problems.toString());
        assertTrue(report.linksChecked > 0, "expected links into nested jar to be checked");
        assertEquals(Map.of("createbetterfps", List.of("sodium")), analysis.result.overrides);
    }

    @Test
    void checksClassesSplitAcrossOuterAndNestedJars() throws Exception {
        Path mods = Files.createDirectories(temp.resolve("mods"));
        Map<String, byte[]> outerClasses = TestMods.compile(temp, Map.of(
                "com.example.dep.OuterApi", "package com.example.dep; public class OuterApi { public static int outer() { return 1; } }"
        ), Map.of());
        Map<String, byte[]> innerExpected = TestMods.compile(temp, Map.of(
                "com.example.dep.InnerApi", "package com.example.dep; public class InnerApi { public static int inner() { return 2; } }"
        ), Map.of());
        Map<String, byte[]> innerInstalled = TestMods.compile(temp, Map.of(
                "com.example.dep.InnerApi", "package com.example.dep; public class InnerApi { }"
        ), Map.of());
        Map<String, byte[]> cp = new java.util.HashMap<>(outerClasses);
        cp.putAll(innerExpected);
        Map<String, byte[]> dependentClasses = TestMods.compile(temp, Map.of(
                "com.example.user.UseBoth",
                "package com.example.user; import com.example.dep.InnerApi; import com.example.dep.OuterApi; "
                        + "public class UseBoth { public static int run() { return OuterApi.outer() + InnerApi.inner(); } }"
        ), cp);

        String depToml = TestMods.toml("splitdep", "2.0.0", "");
        wrapperJar(mods.resolve("splitdep.jar"), outerClasses, depToml,
                "META-INF/jarjar/splitdep-impl.jar", jarBytes(innerInstalled, depToml));
        TestMods.jar(mods.resolve("user.jar"), dependentClasses,
                TestMods.toml("user", "1.0.0", TestMods.requires("user", "splitdep", "[3.0.0,)")), Map.of());

        Linkwright.Analysis analysis = Linkwright.analyze(new TestPlatform(mods), LinkwrightConfig.defaults());
        assertEquals(1, analysis.result.reports.size());
        PairReport report = analysis.result.reports.get(0);
        assertEquals(PairReport.Decision.REFUSED, report.decision);
        assertTrue(report.linksChecked >= 2, "expected calls to both outer and nested jars to be checked");
        assertTrue(report.problems.stream().anyMatch(p -> p.kind == Problem.Kind.MISSING_METHOD
                && p.subject.contains("InnerApi.inner")), report.problems.toString());
    }

    @Test
    void checksDependentWhoseClassesLiveInNestedJarWithoutDuplicatingRules() throws Exception {
        Path mods = Files.createDirectories(temp.resolve("mods"));
        Map<String, byte[]> depExpected = TestMods.compile(temp, Map.of(
                "com.example.lib.Api", "package com.example.lib; public class Api { public static void call() {} }"
        ), Map.of());
        Map<String, byte[]> depInstalled = TestMods.compile(temp, Map.of(
                "com.example.lib.Api", "package com.example.lib; public class Api { }"
        ), Map.of());
        Map<String, byte[]> dependentClasses = TestMods.compile(temp, Map.of(
                "com.example.client.Caller",
                "package com.example.client; import com.example.lib.Api; public class Caller { public static void go() { Api.call(); } }"
        ), depExpected);

        TestMods.jar(mods.resolve("lib.jar"), depInstalled, TestMods.toml("lib", "1.0.0", ""), Map.of());
        String clientToml = TestMods.toml("clientmod", "1.0.0", TestMods.requires("clientmod", "lib", "[2.0.0,)"));
        wrapperJar(mods.resolve("clientmod.jar"), Map.of(), clientToml,
                "META-INF/jarjar/clientmod-impl.jar", jarBytes(dependentClasses, clientToml));

        Linkwright.Analysis analysis = Linkwright.analyze(new TestPlatform(mods), LinkwrightConfig.defaults());
        assertEquals(1, analysis.result.reports.size());
        PairReport report = analysis.result.reports.get(0);
        assertEquals(PairReport.Decision.REFUSED, report.decision);
        assertTrue(report.linksChecked > 0, "expected dependent classes in nested jar to be scanned");
        assertTrue(report.problems.stream().anyMatch(p -> p.kind == Problem.Kind.MISSING_METHOD
                && p.subject.contains("Api.call")), report.problems.toString());
    }

    private static byte[] jarBytes(Map<String, byte[]> classes, String toml) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            zip.write(toml.getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, byte[]> e : classes.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey() + ".class"));
                zip.write(e.getValue());
            }
        }
        return out.toByteArray();
    }

    private static void wrapperJar(Path file, Map<String, byte[]> outerClasses, String outerToml,
                                   String nestedEntry, byte[] nestedJar) throws IOException {
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            zip.write(outerToml.getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, byte[]> e : outerClasses.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey() + ".class"));
                zip.write(e.getValue());
            }
            zip.putNextEntry(new ZipEntry(nestedEntry));
            zip.write(nestedJar);
        }
    }
}
