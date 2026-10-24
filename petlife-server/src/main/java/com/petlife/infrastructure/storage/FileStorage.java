package com.petlife.infrastructure.storage;

public interface FileStorage {
  String store(byte[] bytes, String extension);

  byte[] read(String key);

  void delete(String key);
}
