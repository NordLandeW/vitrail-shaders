package dev.vitrail.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackImportTest {

	@TempDir
	Path root;

	@Test
	void importsFoldersAndFilesWithoutOverwriting() throws IOException {
		Path folder = Files.createDirectories(this.root.resolve("source/shaders"));
		Files.writeString(folder.resolve("final.fsh"), "first");
		Path library = this.root.resolve("packs");
		PackImport.copyInto(library, folder.getParent());
		Files.writeString(folder.resolve("final.fsh"), "second");
		assertThrows(FileAlreadyExistsException.class, () -> PackImport.copyInto(library, folder.getParent()));
		assertEquals("first", Files.readString(library.resolve("source/shaders/final.fsh")));
		Path zip = Files.writeString(this.root.resolve("Example=Lite.zip"), "data");
		PackImport.copyInto(library, zip);
		assertEquals("data", Files.readString(library.resolve(zip.getFileName())));
		try (var entries = Files.list(library)) {
			assertEquals(2L, entries.count());
		}
	}

	@Test
	void removesPartialCopySoTheSamePackCanBeRetried() throws IOException {
		Path archive = this.root.resolve("source.zip");
		String entry = "pack/shaders/bad.fsh";
		try (var out = new ZipOutputStream(Files.newOutputStream(archive))) {
			out.putNextEntry(new ZipEntry(entry));
			out.write(42);
		}
		byte[] good = Files.readAllBytes(archive);
		byte[] broken = good.clone();
		// The local ZIP header precedes the file name and deflate data. Block type 3 is invalid.
		java.nio.ByteBuffer header = java.nio.ByteBuffer.wrap(broken).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		int data = 30 + Short.toUnsignedInt(header.getShort(26)) + Short.toUnsignedInt(header.getShort(28));
		broken[data] |= 6;
		Files.write(archive, broken);
		Path library = this.root.resolve("library");
		try (var source = FileSystems.newFileSystem(archive)) {
			assertThrows(IOException.class, () -> PackImport.copyInto(library, source.getPath("/pack")));
		}
		try (var entries = Files.list(library)) {
			assertEquals(0L, entries.count());
		}
		Files.write(archive, good);
		try (var source = FileSystems.newFileSystem(archive)) {
			PackImport.copyInto(library, source.getPath("/pack"));
		}
		assertEquals(42, Files.readAllBytes(library.resolve(entry))[0]);
	}

	@Test
	void refusesToImportAnAncestor() throws IOException {
		Path library = Files.createDirectory(this.root.resolve("packs"));
		assertThrows(IOException.class, () -> PackImport.copyInto(library, this.root));
		try (var entries = Files.list(library)) {
			assertEquals(0L, entries.count());
		}
	}

	@Test
	void readsLegacyNamesContainingEqualsAndStructuredSettings() throws IOException {
		Path file = this.root.resolve("pack.txt");
		Files.writeString(file, "Example=Lite.zip");
		assertEquals("Example=Lite.zip", PackFile.read(file).name());
		Files.writeString(file, "pack=Example=Lite.zip\nenabled=false");
		assertEquals("Example=Lite.zip", PackFile.read(file).name());
		assertFalse(PackFile.read(file).enabled());
	}
}
