package ru.deul;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.stream.Stream;

public final class WorldCopier {
    private WorldCopier() {}

    /** Копирует папку мира. Безопасно вызывать из отдельного потока. */
    public static void copy(File src, File dst) throws IOException {
        final Path from = src.toPath();
        final Path to = dst.toPath();
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String n = file.getFileName().toString();
                if (n.equals("session.lock") || n.equals("LOCK")) return FileVisitResult.CONTINUE;
                Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Полностью удаляет папку (с повторными попытками, пока мир освобождается). */
    public static boolean delete(File dir) {
        if (!dir.exists()) return true;
        for (int attempt = 0; attempt < 5; attempt++) {
            try (Stream<Path> w = Files.walk(dir.toPath())) {
                w.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) { }
                });
            } catch (IOException ignored) { }
            if (!dir.exists()) return true;
            try { Thread.sleep(500); } catch (InterruptedException e) { break; }
        }
        return !dir.exists();
    }
}
