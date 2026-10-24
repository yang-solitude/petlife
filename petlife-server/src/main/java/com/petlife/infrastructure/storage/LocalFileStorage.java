package com.petlife.infrastructure.storage;

import java.io.*;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LocalFileStorage implements FileStorage {
  private final Path root;

  public LocalFileStorage(@Value("${petlife.storage-root}") String root) {
    this.root = Path.of(root).toAbsolutePath().normalize();
  }

  private Path resolve(String key) {
    if (!key.matches("[a-f0-9-]{36}\\.(png|jpg|webp)"))
      throw new IllegalArgumentException("Invalid storage key");
    var path = root.resolve(key).normalize();
    if (!path.startsWith(root)) throw new IllegalArgumentException("Invalid path");
    return path;
  }

  public String store(byte[] bytes, String ext) {
    try {
      Files.createDirectories(root);
      String key = UUID.randomUUID() + "." + ext;
      Files.write(resolve(key), bytes, StandardOpenOption.CREATE_NEW);
      return key;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  public byte[] read(String key) {
    try {
      return Files.readAllBytes(resolve(key));
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  public void delete(String key) {
    try {
      Files.deleteIfExists(resolve(key));
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }
}
