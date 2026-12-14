package ma.femme.dto;

import java.time.Instant;

import ma.femme.entity.GiftSelection;

// El regalo que eligió la propia invitación.
public record SelectedGiftDTO(Long id, String category, String name, Instant selectedAt) {

  public static SelectedGiftDTO fromEntity(GiftSelection selection) {
    return new SelectedGiftDTO(
        selection.getGift().getId(),
        selection.getGift().getCategory(),
        selection.getGift().getName(),
        selection.selectedAtInstant());
  }
}
