package ma.femme.dto;

import java.util.List;

import ma.femme.entity.Gift;

// Un regalo con su estado completo (panel de admin).
public record AdminGiftDTO(
    Long id,
    String category,
    String name,
    int totalQuantity,
    int selectedCount,
    int available,
    List<GiftChooserDTO> chosenBy) {

  public static AdminGiftDTO of(Gift gift, List<GiftChooserDTO> chosenBy) {
    return new AdminGiftDTO(
        gift.getId(),
        gift.getCategory(),
        gift.getName(),
        gift.getTotalQuantity(),
        chosenBy.size(),
        Math.max(0, gift.getTotalQuantity() - chosenBy.size()),
        chosenBy);
  }
}
