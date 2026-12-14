package ma.femme.dto;

import java.time.Instant;

import ma.femme.entity.GiftSelection;
import ma.femme.entity.InvitationType;

// Invitación que eligió un regalo (solo para el panel de admin). No incluye
// token ni datos de contacto.
public record GiftChooserDTO(
    Long invitationId,
    String referenceName,
    InvitationType type,
    Instant selectedAt) {

  public static GiftChooserDTO fromEntity(GiftSelection selection) {
    return new GiftChooserDTO(
        selection.getInvitation().getId(),
        selection.getInvitation().getReferenceName(),
        selection.getInvitation().getType(),
        selection.selectedAtInstant());
  }
}
