package com.petlife.catalog.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record CatalogCategoryRequest(
    @NotBlank @Size(max = 50) String name,
    @NotNull Integer sortOrder,
    @NotNull Boolean enabled) {}
