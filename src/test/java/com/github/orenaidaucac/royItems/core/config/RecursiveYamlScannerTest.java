package com.github.orenaidaucac.royItems.core.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecursiveYamlScannerTest {

    @Test
    void scansNestedSubdirectoriesDeterministicallyAndIgnoresTempAndHidden(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("blacksmith.yml"), "title: Root\n");
        Path subA = Files.createDirectories(tempDir.resolve("tier1/weapons"));
        Files.writeString(subA.resolve("forge.yml"), "title: Forge\n");
        Path subB = Files.createDirectories(tempDir.resolve("tier1/weapons/legendary"));
        Files.writeString(subB.resolve("arcane.yml"), "title: Arcane\n");

        // Ignored files & directories
        Files.writeString(tempDir.resolve(".hidden.yml"), "ignored: true\n");
        Files.writeString(tempDir.resolve("backup.yml.bak"), "ignored: true\n");
        Files.writeString(tempDir.resolve("temp.tmp"), "ignored: true\n");
        Files.writeString(tempDir.resolve("swap.swp"), "ignored: true\n");
        Files.writeString(tempDir.resolve("tilde.yml~"), "ignored: true\n");
        Files.writeString(tempDir.resolve("notes.txt"), "ignored: true\n");
        Path hiddenDir = Files.createDirectories(tempDir.resolve(".git"));
        Files.writeString(hiddenDir.resolve("config.yml"), "ignored: true\n");

        var result = RecursiveYamlScanner.scan(tempDir, 10, null);
        List<String> relPaths = result.files().stream().map(RecursiveYamlScanner.ScannedFile::relativePath).toList();

        assertEquals(List.of(
                "blacksmith.yml",
                "tier1/weapons/forge.yml",
                "tier1/weapons/legendary/arcane.yml"
        ), relPaths);
        assertEquals("arcane", result.files().get(2).baseName());
    }

    @Test
    void respectsMaxDepth(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("root.yml"), "a: 1\n");
        Path deep = Files.createDirectories(tempDir.resolve("a/b/c"));
        Files.writeString(deep.resolve("deep.yml"), "a: 2\n");

        var shallow = RecursiveYamlScanner.scan(tempDir, 2, null);
        assertEquals(1, shallow.files().size());
        assertEquals("root.yml", shallow.files().get(0).relativePath());
    }
}
