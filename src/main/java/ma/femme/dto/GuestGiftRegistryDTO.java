package ma.femme.dto;

import java.util.List;

// Lo que ve un invitado en la mesa de regalos: su regalo (null si aún no
// eligió) y los regalos disponibles agrupados por categoría. El regalo propio
// no se repite en la lista.
public record GuestGiftRegistryDTO(SelectedGiftDTO selected, List<GiftCategoryDTO> categories) {
}
