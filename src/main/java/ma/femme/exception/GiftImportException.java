package ma.femme.exception;

import java.util.List;

// Archivo de regalos inválido. Reúne todos los errores (con su número de
// fila) para que el admin los corrija de una vez; no se importa nada.
public class GiftImportException extends RuntimeException {

  private final List<String> errors;

  public GiftImportException(List<String> errors) {
    super("El archivo tiene errores; no se importó ningún regalo.");
    this.errors = List.copyOf(errors);
  }

  public GiftImportException(String error) {
    this(List.of(error));
  }

  public List<String> getErrors() {
    return errors;
  }
}
