package com.petlife.infrastructure.storage.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.storage.*;
import com.petlife.mapper.AssetMapper;
import java.io.*;
import java.util.*;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AssetServiceImpl implements AssetService {
  private final AssetMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final FileStorage storage;

  public AssetServiceImpl(AssetMapper mapper, Transactions tx, Access access, FileStorage storage) {
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.storage = storage;
  }

  public Map<String, Object> upload(Actor actor, String purpose, MultipartFile file)
      throws IOException {
    if (!Set.of("AVATAR", "SHOP", "SERVICE").contains(purpose)
        || (!actor.merchant() && !purpose.equals("AVATAR")))
      throw new BusinessException(403, "FORBIDDEN", "不可用于该图片用途");
    if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024)
      throw new BusinessException(400, "VALIDATION_ERROR", "图片大小不合法");
    byte[] bytes = file.getBytes();
    String ext;
    int width, height;
    try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) throw new BusinessException(400, "VALIDATION_ERROR", "图片格式不可解码");
      var reader = readers.next();
      try {
        reader.setInput(input);
        ext = reader.getFormatName().toLowerCase(Locale.ROOT);
        if (ext.equals("jpeg")) ext = "jpg";
        if (!Set.of("jpg", "png", "webp").contains(ext))
          throw new BusinessException(400, "VALIDATION_ERROR", "仅支持 JPEG/PNG/WebP");
        width = reader.getWidth(0);
        height = reader.getHeight(0);
        if (width > 4096 || height > 4096 || width < 1 || height < 1)
          throw new BusinessException(400, "VALIDATION_ERROR", "图片尺寸超过限制");
        if (reader.read(0) == null) throw new BusinessException(400, "VALIDATION_ERROR", "图片无法解码");
      } finally {
        reader.dispose();
      }
    }
    final String extension = ext;
    final int w = width, h = height;
    String key = storage.store(bytes, ext);
    try {
      return tx.run(
          () -> {
            access.lock(actor);
            long id =
                MapperResults.insert(args(
                        "owner_id",
                        actor.id(),
                        "storage_key",
                        key,
                        "content_type",
                        "image/" + (extension.equals("jpg") ? "jpeg" : extension),
                        "byte_size",
                        bytes.length,
                        "width",
                        w,
                        "height",
                        h,
                        "purpose",
                        purpose), mapper::insertFileAsset);
            return args("assetId", id);
          });
    } catch (RuntimeException ex) {
      storage.delete(key);
      throw ex;
    }
  }

  public void bind(Actor actor, Long assetId, String purpose, boolean publicAsset) {
    if (assetId == null) return;
    var asset =
        MapperResults.required(mapper.lockOwnedAsset(args("id", assetId, "owner", actor.id(), "purpose", purpose)));
    mapper.bindAsset(args("visibility", publicAsset ? "PUBLIC" : "PRIVATE", "id", id(asset, "id")));
  }

  public Content read(long id, Actor actor) {
    var asset = MapperResults.required(mapper.findAccessibleAsset(args("id", id, "owner", actor == null ? null : actor.id())));
    return new Content(str(asset, "content_type"), storage.read(str(asset, "storage_key")));
  }

  public void cleanup() {
    for (var asset :
        mapper.findUnboundAssets(Map.of())) {
      tx.run(
          () -> {
            var locked =
                Optional.ofNullable(mapper.lockUnboundAsset(Map.of("id", id(asset, "id"))));
            if (locked.isPresent()) {
              storage.delete(str(asset, "storage_key"));
              mapper.deleteAsset(Map.of("id", id(asset, "id")));
            }
            return null;
          });
    }
  }
}
