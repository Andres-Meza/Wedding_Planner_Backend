package ma.femme.dto;

import java.util.List;

// Vista completa de la mesa de regalos para el panel de admin. Los filtros
// por categoría y estado se aplican en el panel sobre esta lista.
public record AdminGiftOverviewDTO(
    List<AdminGiftDTO> gifts,
    List<InvitationSummaryDTO> invitationsWithoutGift,
    List<String> categories,
    int totalUnits,
    int selectedUnits,
    int availableUnits,
    int invitationsWithGift) {
}
