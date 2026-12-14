package ma.femme.dto;

// Resultado de importar la lista de regalos: cuántos se crearon y cuántos
// existentes (misma categoría y nombre) actualizaron su cantidad.
public record GiftImportResultDTO(int created, int updated) {
}
