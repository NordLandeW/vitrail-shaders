package dev.vitrail.settings;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;

/** Publishes a dropped pack only after the entire copy succeeds. */
public final class PackImport {

	private PackImport() {
	}

	public static void copyInto(Path directory, Path pack) throws IOException {
		Files.createDirectories(directory);
		Path name = pack.getFileName();
		if (name == null) {
			throw new IOException("A pack must have a file name");
		}
		Path target = directory.resolve(name.toString());
		if (Files.exists(target)) {
			throw new FileAlreadyExistsException(target.toString());
		}
		Path source = pack.toRealPath();
		if (directory.toRealPath().startsWith(source)) {
			throw new IOException("Cannot copy a pack into itself");
		}

		try (Staging staging = new Staging(Files.createTempDirectory(directory, ".vitrail-import-"))) {
			Path copy = staging.root().resolve("contents");
			Files.walkFileTree(source, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
					Files.createDirectory(copy.resolve(source.relativize(dir).toString()));
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					Path destination = copy.resolve(source.relativize(file).toString());
					Files.copy(file, destination, StandardCopyOption.COPY_ATTRIBUTES);
					return FileVisitResult.CONTINUE;
				}
			});
			Files.move(copy, target);
		}
	}

	private record Staging(Path root) implements AutoCloseable {
		@Override
		public void close() throws IOException {
			Files.walkFileTree(this.root, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					Files.delete(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
					if (failure != null) {
						throw failure;
					}
					Files.delete(dir);
					return FileVisitResult.CONTINUE;
				}
			});
		}
	}
}
