package ma.femme.dto;

import ma.femme.entity.Invitation;
import ma.femme.entity.InvitationType;

// Datos mínimos de una invitación para listados (sin token ni contacto).
public record InvitationSummaryDTO(Long id, String referenceName, InvitationType type) {

  public static InvitationSummaryDTO fromEntity(Invitation invitation) {
    return new InvitationSummaryDTO(
        invitation.getId(), invitation.getReferenceName(), invitation.getType());
  }
}
