package ma.femme.exception;

public class GiftNotFoundException extends RuntimeException {

  public GiftNotFoundException(Long id) {
    super("No existe un regalo con id " + id);
  }
}
