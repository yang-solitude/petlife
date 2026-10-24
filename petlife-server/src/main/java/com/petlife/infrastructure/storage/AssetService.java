package com.petlife.infrastructure.storage;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AssetService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final FileStorage storage;

  public AssetService(Database db, Transactions tx, Access access, FileStorage storage) {
    this.db = db;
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
                db.insert(
                    "file_asset",
                    args(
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
                        purpose));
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
        db.one(
            "SELECT * FROM file_asset WHERE id=:id AND owner_id=:owner AND purpose=:purpose FOR"
                + " UPDATE",
            args("id", assetId, "owner", actor.id(), "purpose", purpose));
    db.update(
        "UPDATE file_asset SET visibility=:visibility,bound_at=CURRENT_TIMESTAMP(3) WHERE id=:id",
        args("visibility", publicAsset ? "PUBLIC" : "PRIVATE", "id", id(asset, "id")));
  }

  public record Content(String type, byte[] bytes) {}

  public Content read(long id, Actor actor) {
    var p = args("id", id);
    String where =
        actor == null ? "visibility='PUBLIC' AND bound_at IS NOT NULL" : "owner_id=:owner";
    if (actor != null) p.put("owner", actor.id());
    var asset = db.one("SELECT * FROM file_asset WHERE id=:id AND " + where, p);
    return new Content(str(asset, "content_type"), storage.read(str(asset, "storage_key")));
  }

  public void cleanup() {
    for (var asset :
        db.list(
            "SELECT id,storage_key FROM file_asset WHERE bound_at IS NULL AND"
                + " created_at<CURRENT_TIMESTAMP(3)-INTERVAL 1 DAY LIMIT 100",
            Map.of())) {
      tx.run(
          () -> {
            var locked =
                db.optional(
                    "SELECT * FROM file_asset WHERE id=:id AND bound_at IS NULL FOR UPDATE",
                    Map.of("id", id(asset, "id")));
            if (locked.isPresent()) {
              storage.delete(str(asset, "storage_key"));
              db.update("DELETE FROM file_asset WHERE id=:id", Map.of("id", id(asset, "id")));
            }
            return null;
          });
    }
  }
}
