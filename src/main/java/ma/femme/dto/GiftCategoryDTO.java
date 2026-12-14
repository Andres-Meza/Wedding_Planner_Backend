package ma.femme.dto;

import java.util.List;

public record GiftCategoryDTO(String category, List<AvailableGiftDTO> gifts) {
}
