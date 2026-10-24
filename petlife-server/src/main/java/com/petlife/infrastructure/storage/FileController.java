package com.petlife.infrastructure.storage;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class FileController {
  private final AssetService assets;
  private final Access access;

  public FileController(AssetService assets, Access access) {
    this.assets = assets;
    this.access = access;
  }

  @PostMapping(value = "/files/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ApiResponse<?> upload(@RequestParam String purpose, @RequestPart MultipartFile file)
      throws java.io.IOException {
    return ApiResponse.ok(assets.upload(access.current(), purpose, file));
  }

  @GetMapping("/public/files/{id}")
  public ResponseEntity<byte[]> publicFile(@PathVariable long id) {
    return response(assets.read(id, null));
  }

  @GetMapping("/files/{id}")
  public ResponseEntity<byte[]> privateFile(@PathVariable long id) {
    return response(assets.read(id, access.current()));
  }

  private ResponseEntity<byte[]> response(AssetService.Content c) {
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(c.type()))
        .header("X-Content-Type-Options", "nosniff")
        .body(c.bytes());
  }
}
