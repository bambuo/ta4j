/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * 针对演示版自包含重构器的回归覆盖情况。
 * <p>
 * 演示课程必须能够独立运行并复制；其中没有任何一个课程可以引用兄弟套件的演示的公开接口。学位选择则通过
 * {@link ElliottWaveDemoSupport} 进行共享。
 */
class ElliottWaveDemoSelfContainmentTest {

    private static final String FORBIDDEN_REFERENCE = "ElliottWaveIndicatorSuiteDemo";

    @Test
    void demoClassesDoNotReferenceElliottWaveIndicatorSuiteDemo() throws IOException {
        Path demoSourceDir = findDemoSourceDir();
        try (var stream = Files.walk(demoSourceDir)) {
            List<Path> offending = stream.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> {
                        try {
                            return Files.readString(path).contains(FORBIDDEN_REFERENCE);
                        } catch (IOException e) {
                            throw new UncheckedIOException("Failed to read " + path, e);
                        }
                    })
                    .toList();
            assertEquals(List.of(), offending,
                    "demo classes must not reference " + FORBIDDEN_REFERENCE + ", found: " + offending);
        }
    }

    private static Path findDemoSourceDir() {
        Path current = Path.of("").toAbsolutePath();
        Path candidate = current.resolve("src/main/java/ta4jexamples/analysis/elliottwave/demo");
        while (!Files.isDirectory(candidate) && current.getParent() != null) {
            current = current.getParent();
            candidate = current.resolve("src/main/java/ta4jexamples/analysis/elliottwave/demo");
        }
        if (!Files.isDirectory(candidate)) {
            throw new IllegalStateException("Cannot locate demo source directory from " + Path.of("").toAbsolutePath());
        }
        return candidate;
    }
}
