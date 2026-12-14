package ma.femme.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ma.femme.entity.Gift;

// Alta o edición manual de un regalo (panel de admin).
public record SaveGiftRequest(
    @NotBlank @Size(max = Gift.CATEGORY_MAX_LENGTH) String category,
    @NotBlank @Size(max = Gift.NAME_MAX_LENGTH) String name,
    @NotNull @Min(1) @Max(Gift.MAX_QUANTITY) Integer quantity) {
}
