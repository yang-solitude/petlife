package com.petlife.infrastructure.storage;

import com.petlife.identity.Actor;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** Business contract; implementation lives in impl/AssetServiceImpl. */
public interface AssetService {
  Map<String, Object> upload(Actor actor, String purpose, MultipartFile file)
      throws IOException;

  void bind(Actor actor, Long assetId, String purpose, boolean publicAsset);

  Content read(long id, Actor actor);

  void cleanup();

  record Content(String type, byte[] bytes) {}
}
