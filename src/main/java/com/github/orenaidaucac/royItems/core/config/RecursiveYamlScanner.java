package com.github.orenaidaucac.royItems.core.config;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Shared, deterministic, symlink-safe recursive YAML scanner used by
 * {@code crafting-station} and {@code custom-skills}.
 */
public final class RecursiveYamlScanner {

    public static final int DEFAULT_MAX_DEPTH = 10;

    public record ScannedFile(Path path, String relativePath, String baseName) {}

    public record ScanResult(List<ScannedFile> files, List<String> warnings) {}

    private RecursiveYamlScanner() {}

    public static ScanResult scan(Path rootDir, int maxDepth, Logger logger) {
        List<ScannedFile> found = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (rootDir == null) {
            return new ScanResult(found, warnings);
        }

        int effectiveDepth = Math.max(1, Math.min(64, maxDepth));

        try {
            if (!Files.exists(rootDir)) {
                Files.createDirectories(rootDir);
            }
            Path rootReal = rootDir.toRealPath();
            Set<Path> visitedRealDirs = new HashSet<>();
            Set<Object> visitedFileKeys = new HashSet<>();

            Files.walkFileTree(rootReal, EnumSet.noneOf(FileVisitOption.class), effectiveDepth, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String dirName = dir.getFileName() != null ? dir.getFileName().toString() : "";
                    if (!dir.equals(rootReal) && isIgnoredName(dirName)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (Files.isSymbolicLink(dir)) {
                        warn(warnings, logger, "Skipping symbolic link directory inside " + rootDir.getFileName() + ": " + rootReal.relativize(dir));
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    try {
                        Path realDir = dir.toRealPath();
                        if (!realDir.startsWith(rootReal)) {
                            warn(warnings, logger, "Blocked directory escaping root: " + dir);
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        Object key = attrs != null ? attrs.fileKey() : null;
                        if ((key != null && !visitedFileKeys.add(key)) || !visitedRealDirs.add(realDir)) {
                            warn(warnings, logger, "Detected directory loop, skipping: " + rootReal.relativize(dir));
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    } catch (IOException e) {
                        warn(warnings, logger, "Failed to resolve directory " + dir + ": " + e.getMessage());
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (Files.isSymbolicLink(file)) {
                        warn(warnings, logger, "Skipping symbolic link file: " + rootReal.relativize(file));
                        return FileVisitResult.CONTINUE;
                    }
                    String name = file.getFileName() != null ? file.getFileName().toString() : "";
                    if (!isValidYamlFileName(name)) {
                        return FileVisitResult.CONTINUE;
                    }
                    try {
                        Path realFile = file.toRealPath();
                        if (!realFile.startsWith(rootReal) || !Files.isRegularFile(realFile)) {
                            warn(warnings, logger, "Blocked file outside root directory: " + file);
                            return FileVisitResult.CONTINUE;
                        }
                        String rel = rootReal.relativize(realFile).toString().replace('\\', '/');
                        String baseName = name.substring(0, name.length() - 4);
                        found.add(new ScannedFile(realFile, rel, baseName));
                    } catch (IOException e) {
                        warn(warnings, logger, "Failed to resolve file " + file + ": " + e.getMessage());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    warn(warnings, logger, "Failed to access path " + file + ": " + exc.getMessage());
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            if (logger != null) {
                logger.log(Level.SEVERE, "Failed to scan directory " + rootDir + ": " + e.getMessage(), e);
            }
        }

        found.sort(Comparator.comparing(ScannedFile::relativePath, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(ScannedFile::relativePath));
        return new ScanResult(found, warnings);
    }

    public static boolean isIgnoredName(String name) {
        if (name == null || name.isEmpty()) return true;
        if (name.startsWith(".")) return true;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".tmp")
                || lower.endsWith(".bak")
                || lower.endsWith(".swp")
                || lower.endsWith(".swo")
                || lower.endsWith("~");
    }

    public static boolean isValidYamlFileName(String name) {
        if (isIgnoredName(name)) return false;
        return name.toLowerCase(Locale.ROOT).endsWith(".yml");
    }

    private static void warn(List<String> warnings, Logger logger, String msg) {
        warnings.add(msg);
        if (logger != null) {
            logger.warning(msg);
        }
    }
}
