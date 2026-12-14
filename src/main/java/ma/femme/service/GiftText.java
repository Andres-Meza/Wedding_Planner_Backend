package ma.femme.service;

// Normaliza la categoría y el nombre de un regalo: texto plano de una sola
// línea, sin caracteres de control y con los espacios colapsados.
public final class GiftText {

  private GiftText() {
  }

  // Devuelve null si no queda contenido.
  public static String normalizeLabel(String raw) {
    String text = MessageText.normalize(raw);
    return text == null ? null : text.replaceAll("\s+", " ");
  }
}
