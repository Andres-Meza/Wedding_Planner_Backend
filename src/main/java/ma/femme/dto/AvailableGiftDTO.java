package ma.femme.dto;

// Regalo que el invitado todavía puede elegir. "available" son las unidades
// que quedan; no se expone quién eligió las demás.
public record AvailableGiftDTO(Long id, String name, int available) {
}
